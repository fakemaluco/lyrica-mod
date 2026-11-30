use crate::{MusicCapabilities, MusicCommand, PlaybackSnapshot};
use anyhow::Result;
use base64::{Engine as _, engine::general_purpose::STANDARD};
use chrono::Utc;
use std::os::windows::ffi::OsStrExt;
use std::sync::atomic::Ordering;
use std::thread;
use std::time::{Duration, Instant};
use windows::Win32::System::Performance::{QueryPerformanceCounter, QueryPerformanceFrequency};

use super::IntensityCapture;
use crate::session_selection::{SessionCandidate, select_session};

use windows::Media::Control::{
    GlobalSystemMediaTransportControlsSession, GlobalSystemMediaTransportControlsSessionManager,
    GlobalSystemMediaTransportControlsSessionMediaProperties,
    GlobalSystemMediaTransportControlsSessionPlaybackStatus,
};
use windows::Storage::Streams::DataReader;
use windows::Win32::Media::Audio::{
    eConsole, eRender, AUDCLNT_BUFFERFLAGS_SILENT, AUDCLNT_BUFFERFLAGS_TIMESTAMP_ERROR, AUDCLNT_SHAREMODE_SHARED,
    AUDCLNT_STREAMFLAGS_LOOPBACK, IAudioCaptureClient, IAudioClient, IAudioSessionControl, IMMDeviceEnumerator,
    MMDeviceEnumerator,
};

use windows::Win32::System::Com::{
    CLSCTX_ALL, COINIT_MULTITHREADED, CoCreateInstance, CoInitializeEx, CoTaskMemFree,
};
use windows::Win32::Media::Audio::{
    ActivateAudioInterfaceAsync, AUDIOCLIENT_ACTIVATION_PARAMS, AUDIOCLIENT_ACTIVATION_PARAMS_0,
    AUDIOCLIENT_ACTIVATION_TYPE_PROCESS_LOOPBACK, AUDIOCLIENT_PROCESS_LOOPBACK_PARAMS,
    AudioSessionStateActive, DEVICE_STATE_ACTIVE, IActivateAudioInterfaceAsyncOperation,
    IActivateAudioInterfaceCompletionHandler, IActivateAudioInterfaceCompletionHandler_Impl,
    IAudioSessionControl2, IAudioSessionManager2, PROCESS_LOOPBACK_MODE_INCLUDE_TARGET_PROCESS_TREE,
    WAVEFORMATEX, WAVEFORMATEXTENSIBLE,
};
use windows::Win32::System::Com::{BLOB, CoUninitialize, StructuredStorage::PROPVARIANT};
use windows::Win32::System::Variant::VT_BLOB;
use windows::core::{AgileReference, HRESULT, Interface, Ref, implement};

use windows::core::{PCWSTR, w};
use windows_future::{AsyncStatus, IAsyncOperation};

// Direct COM interface pointers obtained on an MTA are safe to call from the
// dedicated capture thread; the wrapper only restores `Send`.
struct CaptureStream {
    capture: IAudioCaptureClient,
    _session: Option<IAudioSessionControl>,
    _client: IAudioClient,
}
unsafe impl Send for CaptureStream {}

const FFT_SIZE: usize = 512;
const BAND_COUNT: usize = 16;
const RHYTHM_POLL_MS: u64 = 50;
const SYSTEM_POLL_MS: u64 = 12;
const SYSTEM_STEREO_POINTS: usize = 192;

pub fn qpc_100ns() -> Option<u64> {
    static FREQUENCY: std::sync::OnceLock<Option<u64>> = std::sync::OnceLock::new();
    let frequency = (*FREQUENCY.get_or_init(|| {
        let mut value = 0;
        unsafe { QueryPerformanceFrequency(&mut value) }.ok()?;
        u64::try_from(value).ok().filter(|value| *value != 0)
    }))?;
    let mut value = 0;
    unsafe { QueryPerformanceCounter(&mut value) }.ok()?;
    Some((u128::try_from(value).ok()? * 10_000_000 / u128::from(frequency)) as u64)
}

pub fn spotify_audio_pid() -> Option<u32> {
    unsafe {
        let enumerator: IMMDeviceEnumerator =
            CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL).ok()?;
        let devices = enumerator.EnumAudioEndpoints(eRender, DEVICE_STATE_ACTIVE).ok()?;
        for index in 0..devices.GetCount().ok()? {
            let Ok(manager) = devices.Item(index)
                .and_then(|device| device.Activate::<IAudioSessionManager2>(CLSCTX_ALL, None))
            else { continue };
            let Ok(sessions) = manager.GetSessionEnumerator() else { continue };
            for index in 0..sessions.GetCount().unwrap_or(0) {
                let Ok(control) = sessions.GetSession(index)
                    .and_then(|session| session.cast::<IAudioSessionControl2>())
                else { continue };
                if control.GetState().ok() != Some(AudioSessionStateActive) { continue; }
                let Ok(pid) = control.GetProcessId() else { continue };
                if crate::ducking::process_name(pid).as_deref() == Some("spotify") {
                    return Some(pid);
                }
            }
        }
        None
    }
}

#[implement(IActivateAudioInterfaceCompletionHandler)]
struct ProcessActivation(std::sync::mpsc::Sender<windows::core::Result<AgileReference<IAudioClient>>>);

impl IActivateAudioInterfaceCompletionHandler_Impl for ProcessActivation_Impl {
    fn ActivateCompleted(&self, operation: Ref<'_, IActivateAudioInterfaceAsyncOperation>) -> windows::core::Result<()> {
        let result = (|| {
            let mut status = HRESULT(0);
            let mut interface = None;
            unsafe { operation.ok()?.GetActivateResult(&mut status, &mut interface)?; }
            status.ok()?;
            AgileReference::new(&interface.ok_or_else(windows::core::Error::empty)?.cast::<IAudioClient>()?)
        })();
        let _ = self.0.send(result);
        Ok(())
    }
}

pub fn start_process_capture(pid: u32) -> IntensityCapture {
    let shared = IntensityCapture::zeroed();
    let output = shared.clone();
    thread::spawn(move || {
        if unsafe { CoInitializeEx(None, COINIT_MULTITHREADED) }.is_ok() {
            if let Ok(stream) = open_process_capture(pid) {
                capture_loop(stream, output.clone(), 2, 4, 44_100, false, false);
            }
            unsafe { CoUninitialize(); }
        }
        output.stop();
    });
    shared
}

fn open_process_capture(pid: u32) -> Result<CaptureStream> {
    let mut params = AUDIOCLIENT_ACTIVATION_PARAMS {
        ActivationType: AUDIOCLIENT_ACTIVATION_TYPE_PROCESS_LOOPBACK,
        Anonymous: AUDIOCLIENT_ACTIVATION_PARAMS_0 {
            ProcessLoopbackParams: AUDIOCLIENT_PROCESS_LOOPBACK_PARAMS {
                TargetProcessId: pid,
                ProcessLoopbackMode: PROCESS_LOOPBACK_MODE_INCLUDE_TARGET_PROCESS_TREE,
            },
        },
    };
    // The process-loopback virtual endpoint uses the fixed PCM format from the WASAPI sample.
    let format = WAVEFORMATEX {
        wFormatTag: 1, nChannels: 2, nSamplesPerSec: 44_100, nAvgBytesPerSec: 176_400,
        nBlockAlign: 4, wBitsPerSample: 16, cbSize: 0,
    };
    let (sender, receiver) = std::sync::mpsc::channel();
    let handler: IActivateAudioInterfaceCompletionHandler = ProcessActivation(sender).into();
    unsafe {
        let mut value = PROPVARIANT::default();
        let variant = &mut *value.Anonymous.Anonymous;
        variant.vt = VT_BLOB;
        variant.Anonymous.blob = BLOB {
            cbSize: std::mem::size_of_val(&params) as u32,
            pBlobData: (&mut params as *mut AUDIOCLIENT_ACTIVATION_PARAMS).cast(),
        };
        let _operation = ActivateAudioInterfaceAsync(w!("VAD\\Process_Loopback"), &IAudioClient::IID, Some(&value), &handler)?;
        let client = receiver.recv_timeout(Duration::from_secs(2))??.resolve()?;
        client.Initialize(AUDCLNT_SHAREMODE_SHARED, AUDCLNT_STREAMFLAGS_LOOPBACK, 0, 0, &format, None)?;
        let capture = client.GetService()?;
        client.Start()?;
        Ok(CaptureStream { capture, _session: None, _client: client })
    }
}

#[cfg(test)]
#[test]
#[ignore = "requires Windows process loopback (build 20348 or later)"]
fn activates_process_loopback_on_windows() -> Result<()> {
    unsafe { CoInitializeEx(None, COINIT_MULTITHREADED).ok()?; }
    let result = open_process_capture(std::process::id()).map(drop);
    unsafe { CoUninitialize(); }
    result
}

/// Spawns a WASAPI loopback capture thread that continuously measures the
/// loudness of everything playing on the default render endpoint (0..1).
/// Returns `None` when loopback capture cannot start.
pub fn start_intensity_capture() -> Option<IntensityCapture> {
    let shared = IntensityCapture::zeroed();
    spawn_loopback_capture(shared.clone())?;
    Some(shared)
}

fn spawn_loopback_capture(shared: IntensityCapture) -> Option<()> {
    unsafe {
        if CoInitializeEx(None, COINIT_MULTITHREADED).is_err() {
            return None;
        }
        let enumerator: IMMDeviceEnumerator =
            CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL).ok()?;
        let device = enumerator.GetDefaultAudioEndpoint(eRender, eConsole).ok()?;
        let client: IAudioClient = device.Activate(CLSCTX_ALL, None).ok()?;
        let format = client.GetMixFormat().ok()?;
        let tag = (*format).wFormatTag;
        let subtype = if tag == 0xfffe && (*format).cbSize >= 22 {
            let guid = (*format.cast::<WAVEFORMATEXTENSIBLE>()).SubFormat;
            guid
        } else {
            windows::core::GUID::from_u128((u128::from(tag) << 96) | 0x00000000_0000_0010_8000_00aa00389b71)
        };
        let float_samples = subtype == windows::core::GUID::from_u128(0x00000003_0000_0010_8000_00aa00389b71);
        let channels = (*format).nChannels.max(1) as usize;
        let sample_rate = (*format).nSamplesPerSec;
        let block_align = (*format).nBlockAlign.max(1) as usize;
        client
            .Initialize(
                AUDCLNT_SHAREMODE_SHARED,
                AUDCLNT_STREAMFLAGS_LOOPBACK,
                200_000,
                0,
                format,
                None,
            )
            .ok()?;
        CoTaskMemFree(Some(format as *const core::ffi::c_void));
        let capture: IAudioCaptureClient = client.GetService().ok()?;
        let session = client.GetService::<IAudioSessionControl>().ok();
        if let Some(session) = &session {
            let _ = session.SetDisplayName(w!("Lyrica Song Identifier"), std::ptr::null());
            if let Ok(exe) = std::env::current_exe() {
                let icon: Vec<u16> = exe.as_os_str().encode_wide()
                    .chain(",0".encode_utf16()).chain(std::iter::once(0)).collect();
                let _ = session.SetIconPath(PCWSTR(icon.as_ptr()), std::ptr::null());
            }
        }
        client.Start().ok()?;
        let stream = CaptureStream { capture, _session: session, _client: client };
        thread::spawn(move || capture_loop(stream, shared, channels, block_align, sample_rate, float_samples, true));
    }
    Some(())
}

/// In-place radix-2 iterative FFT (decimation in time).
fn fft(re: &mut [f32], im: &mut [f32]) {
    let n = re.len();
    let mut j = 0usize;
    for i in 1..n {
        let mut bit = n >> 1;
        while j & bit != 0 {
            j ^= bit;
            bit >>= 1;
        }
        j ^= bit;
        if i < j {
            re.swap(i, j);
            im.swap(i, j);
        }
    }
    let mut len = 2usize;
    while len <= n {
        let ang = -core::f32::consts::TAU / len as f32;
        let wlen_re = ang.cos();
        let wlen_im = ang.sin();
        let half = len >> 1;
        let mut i = 0usize;
        while i < n {
            let mut w_re = 1.0f32;
            let mut w_im = 0.0f32;
            for k in 0..half {
                let u_re = re[i + k];
                let u_im = im[i + k];
                let v_re = re[i + k + half] * w_re - im[i + k + half] * w_im;
                let v_im = re[i + k + half] * w_im + im[i + k + half] * w_re;
                re[i + k] = u_re + v_re;
                im[i + k] = u_im + v_im;
                re[i + k + half] = u_re - v_re;
                im[i + k + half] = u_im - v_im;
                let nw_re = w_re * wlen_re - w_im * wlen_im;
                let nw_im = w_re * wlen_im + w_im * wlen_re;
                w_re = nw_re;
                w_im = nw_im;
            }
            i += len;
        }
        len <<= 1;
    }
}

fn decode_sample(bytes: &[u8], float_samples: bool) -> f64 {
    let value = match (bytes, float_samples) {
        ([a, b, c, d], true) => f32::from_le_bytes([*a, *b, *c, *d]) as f64,
        ([a, b, c, d], false) => i32::from_le_bytes([*a, *b, *c, *d]) as f64 / 2147483648.0,
        ([a, b, c], false) => i32::from_le_bytes([0, *a, *b, *c]) as f64 / 2147483648.0,
        ([a, b], false) => i16::from_le_bytes([*a, *b]) as f64 / 32768.0,
        ([a], false) => (*a as f64 - 128.0) / 128.0,
        _ => 0.0,
    };
    if value.is_finite() { value.clamp(-1.0, 1.0) } else { 0.0 }
}

#[test]
fn decodes_loopback_pcm_without_treating_integer_samples_as_float() {
    assert_eq!(decode_sample(&0.25f32.to_le_bytes(), true), 0.25);
    assert_eq!(decode_sample(&(-536_870_912i32).to_le_bytes(), false), -0.25);
    assert_eq!(decode_sample(&[0, 0, 0x20], false), 0.25);
    assert_eq!(decode_sample(&8192i16.to_le_bytes(), false), 0.25);
    assert_eq!(decode_sample(&f32::NAN.to_le_bytes(), true), 0.0);
}

fn quantize_pair(pair: [f64; 2]) -> [i16; 2] {
    pair.map(|value| (value.clamp(-1.0, 1.0) * 32767.0).round() as i16)
}

struct WaveformBin {
    min: [i16; 4],
    max: [i16; 4],
    energy: [f64; 3],
    count: u32,
}

impl WaveformBin {
    fn new() -> Self {
        Self { min: [i16::MAX; 4], max: [i16::MIN; 4], energy: [0.; 3], count: 0 }
    }

    fn accept(&mut self, pair: [f64; 2], low: [f64; 2], middle: [f64; 2], limit: u32, out: &mut Vec<u8>) {
        let [l, r] = pair;
        let values = [l, r, (l + r) * 0.5, (r - l) * 0.5];
        for (ch, value) in values.into_iter().enumerate() {
            let value = (value * 32767.0).round() as i16;
            self.min[ch] = self.min[ch].min(value);
            self.max[ch] = self.max[ch].max(value);
        }
        for ch in 0..2 {
            self.energy[0] += low[ch] * low[ch];
            self.energy[1] += (middle[ch] - low[ch]).powi(2);
            self.energy[2] += (pair[ch] - middle[ch]).powi(2);
        }
        self.count += 1;
        if self.count < limit { return; }
        for ch in 0..4 {
            out.extend_from_slice(&self.min[ch].to_le_bytes());
            out.extend_from_slice(&self.max[ch].to_le_bytes());
        }
        for energy in self.energy {
            out.push(((energy / f64::from(self.count * 2)).sqrt().clamp(0., 1.) * 255.).round() as u8);
        }
        *self = Self::new();
    }
}

#[test]
fn waveform_bin_keeps_signed_peaks_and_stereo_channels() {
    let mut bin = WaveformBin::new();
    let mut bytes = Vec::new();
    bin.accept([0.5, -0.5], [0.; 2], [0.; 2], 2, &mut bytes);
    bin.accept([-1., 1.], [0.; 2], [0.; 2], 2, &mut bytes);
    assert_eq!(bytes.len(), super::WAVEFORM_BIN_BYTES);
    assert_eq!(i16::from_le_bytes([bytes[0], bytes[1]]), -32767);
    assert_eq!(i16::from_le_bytes([bytes[6], bytes[7]]), 32767);
    assert_eq!(i16::from_le_bytes([bytes[8], bytes[9]]), 0);
    assert_eq!(i16::from_le_bytes([bytes[12], bytes[13]]), -16384);
}

fn capture_loop(
    stream: CaptureStream,
    shared: IntensityCapture,
    channels: usize,
    block_align: usize,
    sample_rate: u32,
    float_samples: bool,
    meter_bands: bool,
) {
    let capture = &stream.capture;
    let silent_flag = AUDCLNT_BUFFERFLAGS_SILENT.0 as u32;
    let mut envelope = 0.0f64;
    let mut ring = vec![0.0f32; FFT_SIZE];
    let mut ring_head = 0usize;
    let poll_ms = if meter_bands { SYSTEM_POLL_MS } else { RHYTHM_POLL_MS };
    let poll = Duration::from_millis(poll_ms);
    let smoothing_scale = poll_ms as f64 / RHYTHM_POLL_MS as f64;
    let history_limit = (24 * RHYTHM_POLL_MS / poll_ms) as usize;
    let mut energy_history = std::collections::VecDeque::with_capacity(history_limit);
    let mut last_packet = None;
    let mut latest_phase_update = Instant::now();
    let envelope_release = 0.82_f64.powf(smoothing_scale);
    let spectrum_mix = 1.0 - 0.75_f64.powf(smoothing_scale);
    let centroid_mix = 1.0 - 0.70_f64.powf(smoothing_scale);
    let mut onset_intervals: Vec<f64> = Vec::with_capacity(8);
    let mut last_onset = Instant::now() - Duration::from_millis(600);
    let mut prev_onset: Option<Instant> = None;
    let mut bpm_estimate = 120.0f64;
    let mut beat_phase = 1.0f64;
    let mut bands_smooth = [0.0f64; BAND_COUNT];
    let mut centroid_smooth = 0.5f64;
    let mut low_pass = [0.0; 2];
    let mut mid_pass = [0.0; 2];
    let coefficient = |hz: f64| 1.0 - (-core::f64::consts::TAU * hz / f64::from(sample_rate.max(1))).exp();
    let low_amount = coefficient(250.0);
    let mid_amount = coefficient(2500.0);
    let point_rate = if meter_bands { 13_600 } else { 6_800 };
    let point_limit = if meter_bands { SYSTEM_STEREO_POINTS } else { 96 };
    let point_stride = (sample_rate as usize / point_rate).max(1);
    let wave_group = (sample_rate / 8000).max(1);
    let mut wave_bin = WaveformBin::new();
    let mut waveform = Vec::with_capacity(4096);
    while shared.is_active() {
        let iteration = Instant::now();
        waveform.clear();
        let mut sum = 0.0f64;
        let mut samples = 0usize;
        let mut capture_end = 0;
        let mut stereo = super::StereoMeter::default();
        let mut left_power = 0.0;
        let mut right_power = 0.0;
        let mut cross_power = 0.0;
        unsafe {
            loop {
                let Ok(packet) = capture.GetNextPacketSize() else { break };
                if packet == 0 {
                    break;
                }
                let mut data: *mut u8 = core::ptr::null_mut();
                let mut frames: u32 = 0;
                let mut flags: u32 = 0;
                let mut qpc = 0;
                if capture
                    .GetBuffer(&mut data, &mut frames, &mut flags, None, Some(&mut qpc))
                    .is_err()
                {
                    break;
                }
                if flags & silent_flag == 0 && !data.is_null() && frames > 0 {
                    if qpc != 0 && flags & AUDCLNT_BUFFERFLAGS_TIMESTAMP_ERROR.0 as u32 == 0 {
                        let end = qpc + u64::from(frames.saturating_sub(1)) * 10_000_000 / u64::from(sample_rate);
                        capture_end = end.saturating_sub((FFT_SIZE as u64 / 2) * 10_000_000 / u64::from(sample_rate));
                    }
                    let bytes_per_sample = block_align / channels;
                    for frame in 0..frames as usize {
                        let mut mono = 0.0f64;
                        let mut pair = [0.0; 2];
                        for channel in 0..channels {
                            let offset = frame * block_align + channel * bytes_per_sample;
                            let bytes = core::slice::from_raw_parts(data.add(offset), bytes_per_sample);
                            let sample = decode_sample(bytes, float_samples);
                            mono += sample;
                            if channel < 2 { pair[channel] = sample; }
                        }
                        if channels == 1 { pair[1] = pair[0]; }
                        let [left, right] = pair;
                        stereo.left_peak = stereo.left_peak.max(left.abs());
                        stereo.right_peak = stereo.right_peak.max(right.abs());
                        left_power += left * left;
                        right_power += right * right;
                        cross_power += left * right;
                        if meter_bands {
                            for channel in 0..2 {
                                low_pass[channel] += low_amount * (pair[channel] - low_pass[channel]);
                                mid_pass[channel] += mid_amount * (pair[channel] - mid_pass[channel]);
                            }
                            wave_bin.accept(pair, low_pass, mid_pass, wave_group, &mut waveform);
                        }
                        if samples % point_stride == 0 && stereo.points.len() < point_limit {
                            stereo.points.push(quantize_pair(pair));
                            if meter_bands {
                                stereo.band_points[0].push(quantize_pair(low_pass));
                                stereo.band_points[1].push(quantize_pair(std::array::from_fn(|ch| mid_pass[ch] - low_pass[ch])));
                                stereo.band_points[2].push(quantize_pair(std::array::from_fn(|ch| pair[ch] - mid_pass[ch])));
                            }
                        }
                        mono /= channels as f64;
                        sum += mono * mono;
                        samples += 1;
                        ring[ring_head] = mono as f32;
                        ring_head = (ring_head + 1) % FFT_SIZE;
                    }
                }
                if capture.ReleaseBuffer(frames).is_err() {
                    break;
                }
            }
        }
        if samples > 0 {
            last_packet = Some(iteration);
        } else if meter_bands && last_packet.is_some_and(|time| iteration.duration_since(time) < Duration::from_millis(32)) {
            // A 12 ms poll can land between WASAPI packets. Keep the latest plot briefly.
            thread::sleep(poll.saturating_sub(iteration.elapsed()));
            continue;
        }
        if !waveform.is_empty() {
            if let Ok(mut queue) = shared.waveform.lock() { queue.append(&waveform, sample_rate / wave_group); }
        }
        let denominator = (left_power * right_power).sqrt();
        if denominator > 1e-9 { stereo.correlation = (cross_power / denominator).clamp(-1.0, 1.0); }
        if let Ok(mut snapshot) = shared.stereo.lock() { *snapshot = stereo; }
        let rms = if samples > 0 { (sum / samples as f64).sqrt() } else { 0.0 };
        // Envelope follower: instant attack, exponential release, so the value
        // jumps on each beat and decays between them.
        if rms > envelope {
            envelope = rms;
        } else {
            envelope *= envelope_release;
            if envelope < rms {
                envelope = rms;
            }
        }
        // Map the envelope (0..1 amplitude) to intensity, reserving the low
        // region for silence so quiet passages read near 0.
        let intensity = if envelope > 0.012 {
            ((envelope - 0.012) / 0.38).clamp(0.0, 1.0)
        } else {
            0.0
        };
        shared
            .intensity
            .store((intensity * 10_000.0) as u32, Ordering::Relaxed);

        // Beat onset detection on the short-term energy of this poll window.
        let energy = if samples > 0 { sum / samples as f64 } else { 0.0 };
        if energy_history.len() == history_limit { energy_history.pop_front(); }
        energy_history.push_back(energy);
        let avg_energy =
            energy_history.iter().sum::<f64>() / energy_history.len() as f64;
        let now = Instant::now();
        if energy > avg_energy * 1.4
            && energy > 4e-5
            && now.duration_since(last_onset).as_millis() > 200
        {
            last_onset = now;
            beat_phase = 0.0;
            if let Some(prev) = prev_onset.take() {
                let interval = now.duration_since(prev).as_secs_f64();
                if (0.28..1.5).contains(&interval) {
                    onset_intervals.push(60.0 / interval);
                    if onset_intervals.len() > 8 {
                        onset_intervals.remove(0);
                    }
                    let bpm =
                        onset_intervals.iter().sum::<f64>() / onset_intervals.len() as f64;
                    bpm_estimate = bpm.clamp(60.0, 200.0);
                }
            }
            prev_onset = Some(now);
        }
        // Beat phase ramps 0..1 between onsets, using the current BPM period.
        beat_phase += now.duration_since(latest_phase_update).as_secs_f64() * bpm_estimate / 60.0;
        latest_phase_update = now;
        if beat_phase > 1.0 {
            beat_phase = 1.0;
        }
        shared
            .beat_phase
            .store((beat_phase * 10_000.0) as u32, Ordering::Relaxed);
        shared
            .bpm
            .store(bpm_estimate.round() as u32, Ordering::Relaxed);

        // Spectral analysis on the last FFT_SIZE mono samples.
        if samples > 0 {
            let mut re: [f32; FFT_SIZE] = std::array::from_fn(|i| ring[(ring_head + i) % FFT_SIZE]);
            let mut im = [0.0f32; FFT_SIZE];
            fft(&mut re, &mut im);
            let half = FFT_SIZE / 2;
            let mut mags = [0.0f32; FFT_SIZE / 2];
            for k in 0..half {
                mags[k] = (re[k] * re[k] + im[k] * im[k]).sqrt();
            }
            let island = crate::island_meter::levels(&mags, FFT_SIZE, sample_rate);
            for (band, value) in shared.island_bands.iter().zip(island) { band.store(value, Ordering::Relaxed); }
            shared.capture_end_100ns.store(capture_end, Ordering::Release);
            // 16 log-spaced bands over bins 1..half. Map bin magnitudes through
            // a -70..-10 dB scale so they read as 0..1.
            let mut sum_mag = 0.0f64;
            let mut sum_freq = 0.0f64;
            for band in 0..BAND_COUNT {
                let low = (((half as f64).powf(band as f64 / BAND_COUNT as f64))
                    .floor() as usize)
                    .clamp(1, half - 1);
                let high = (((half as f64).powf((band + 1) as f64 / BAND_COUNT as f64))
                    .ceil() as usize)
                    .clamp(low + 1, half);
                let mut mag_total = 0.0f64;
                for k in low..high {
                    let m = mags[k] as f64;
                    mag_total += m;
                    sum_mag += m;
                    sum_freq += k as f64 * m;
                }
                let db = 20.0 * (mag_total / (high - low) as f64).log10().max(-90.0);
                let band_01 = ((db + 70.0) / 60.0).clamp(0.0, 1.0);
                bands_smooth[band] += (band_01 - bands_smooth[band]) * spectrum_mix;
                shared.bands[band].store(
                    (bands_smooth[band] * 10_000.0) as u32,
                    Ordering::Relaxed,
                );
            }
            let centroid_raw = if sum_mag > 1e-6 {
                (sum_freq / sum_mag) / half as f64
            } else {
                0.5
            };
            centroid_smooth += (centroid_raw - centroid_smooth) * centroid_mix;
            shared
                .centroid
                .store((centroid_smooth * 10_000.0) as u32, Ordering::Relaxed);
        } else {
            for band in shared.island_bands.iter() { band.store(0, Ordering::Relaxed); }
            shared.capture_end_100ns.store(0, Ordering::Release);
            for band in 0..BAND_COUNT {
                shared.bands[band].store(0, Ordering::Relaxed);
            }
        }
        thread::sleep(poll.saturating_sub(iteration.elapsed()));
    }
}

const MAX_ARTWORK_BYTES: u64 = 8 * 1024 * 1024;
const MEDIA_RETRY_DELAY: Duration = Duration::from_secs(5);
const MEDIA_REQUEST_TIMEOUT: Duration = Duration::from_secs(15);

pub struct SystemMedia {
    manager: Option<GlobalSystemMediaTransportControlsSessionManager>,
    manager_request: Option<IAsyncOperation<GlobalSystemMediaTransportControlsSessionManager>>,
    request_started: Instant,
    retry_at: Instant,
    selected: Option<GlobalSystemMediaTransportControlsSession>,
    selected_source: String,
    artwork_key: String,
    timeline: crate::timeline::WindowsTimeline,
    spotify_timeline: crate::timeline::SpotifySessionClock,
    artwork: Option<String>,
}

impl SystemMedia {
    pub fn new() -> Result<Self> {
        let now = Instant::now();
        Ok(Self {
            manager: None,
            manager_request: None,
            request_started: now,
            retry_at: now,
            selected: None,
            selected_source: String::new(),
            artwork_key: String::new(),
            timeline: crate::timeline::WindowsTimeline::default(),
            spotify_timeline: crate::timeline::SpotifySessionClock::default(),
            artwork: None,
        })
    }

    fn poll_manager(&mut self) -> Result<()> {
        if self.manager.is_some() {
            return Ok(());
        }
        let now = Instant::now();
        if let Some(request) = self.manager_request.take() {
            match request.Status() {
                Ok(status) if status == AsyncStatus::Started => {
                    if now.duration_since(self.request_started) < MEDIA_REQUEST_TIMEOUT {
                        self.manager_request = Some(request);
                        return Ok(());
                    }
                    let _ = request.Cancel();
                    self.retry_at = now + MEDIA_RETRY_DELAY;
                    anyhow::bail!("Windows media session request timed out");
                }
                status => {
                    self.retry_at = now + MEDIA_RETRY_DELAY;
                    status?;
                    self.manager = Some(request.GetResults()?);
                }
            }
        } else if now >= self.retry_at {
            self.request_started = now;
            self.retry_at = now + MEDIA_RETRY_DELAY;
            self.manager_request = Some(GlobalSystemMediaTransportControlsSessionManager::RequestAsync()?);
        }
        Ok(())
    }

    fn session_for(&mut self, source: &str) -> Result<GlobalSystemMediaTransportControlsSession> {
        if let Err(error) = self.poll_manager() {
            eprintln!("Windows media session unavailable, retrying: {error}");
            return Err(error);
        }
        let manager = self.manager.as_ref().ok_or_else(|| anyhow::anyhow!("Waiting for Windows media session manager"))?;
        let current = manager.GetCurrentSession().ok();
        let mut available = Vec::new();
        let mut candidates = Vec::new();
        let sessions = match manager.GetSessions() {
            Ok(sessions) => sessions,
            Err(error) => {
                self.manager = None;
                self.selected = None;
                self.retry_at = Instant::now() + MEDIA_RETRY_DELAY;
                eprintln!("Windows media sessions unavailable, retrying: {error}");
                return Err(error.into());
            }
        };
        for index in 0..sessions.Size()? {
            let Ok(session) = sessions.GetAt(index) else { continue };
            let Ok(id) = session.SourceAppUserModelId() else { continue };
            let id = id.to_string().to_lowercase();
            if source == "YOUTUBE_MUSIC" && !(id.contains("youtube") || id.contains("music.youtube")
                || id.contains("cinhimbnkkaeohfgghhklpknlkffjgod")) {
                continue;
            }
            let Ok(properties) = session.TryGetMediaPropertiesAsync().and_then(|value| value.get()) else { continue };
            let title = properties.Title().map(|value| value.to_string()).unwrap_or_default();
            let artist = properties.Artist().map(|value| value.to_string()).unwrap_or_default();
            let playing = session.GetPlaybackInfo().and_then(|value| value.PlaybackStatus())
                .is_ok_and(|status| status == GlobalSystemMediaTransportControlsSessionPlaybackStatus::Playing);
            candidates.push(SessionCandidate {
                playing,
                meaningful: !title.trim().is_empty(),
                music_metadata: !artist.trim().is_empty(),
                previous: self.selected.as_ref() == Some(&session),
                current: current.as_ref() == Some(&session),
            });
            available.push(session);
        }
        let index = select_session(&candidates).ok_or_else(|| anyhow::anyhow!("No active media session"))?;
        let session = available.swap_remove(index);
        self.selected = Some(session.clone());
        self.selected_source = source.to_owned();
        Ok(session)
    }

    fn artwork_data(
        media: &GlobalSystemMediaTransportControlsSessionMediaProperties,
    ) -> Option<String> {
        let thumbnail = media.Thumbnail().ok()?;
        let stream = thumbnail.OpenReadAsync().ok()?.get().ok()?;
        let size = stream.Size().ok()?;
        if size == 0 || size > MAX_ARTWORK_BYTES || size > u32::MAX as u64 {
            return None;
        }
        let input = stream.GetInputStreamAt(0).ok()?;
        let reader = DataReader::CreateDataReader(&input).ok()?;
        let loaded = reader.LoadAsync(size as u32).ok()?.get().ok()?;
        if loaded == 0 || loaded as u64 > MAX_ARTWORK_BYTES {
            let _ = reader.Close();
            return None;
        }
        let mut bytes = vec![0; loaded as usize];
        if reader.ReadBytes(&mut bytes).is_err() {
            let _ = reader.Close();
            return None;
        }
        let _ = reader.Close();
        let content_type = stream.ContentType().ok()?.to_string().to_lowercase();
        let mime = match content_type.as_str() {
            "image/png" => "image/png",
            "image/webp" => "image/webp",
            "image/gif" => "image/gif",
            _ => "image/jpeg",
        };
        Some(format!("data:{mime};base64,{}", STANDARD.encode(bytes)))
    }

    pub fn snapshot(&mut self) -> Result<PlaybackSnapshot> {
        self.snapshot_for("WINDOWS_MEDIA")
    }

    pub fn snapshot_for(&mut self, source: &str) -> Result<PlaybackSnapshot> {
        let session = self.session_for(source)?;
        let media = session.TryGetMediaPropertiesAsync()?.get()?;
        let timeline = session.GetTimelineProperties()?;
        let playback = session.GetPlaybackInfo()?;
        let controls = playback.Controls()?;
        let title = media.Title()?.to_string();
        let artist = media.Artist()?.to_string();
        let album = media.AlbumTitle()?.to_string();
        let app = session.SourceAppUserModelId()?.to_string();
        let status = playback.PlaybackStatus()?;
        let playing = status == GlobalSystemMediaTransportControlsSessionPlaybackStatus::Playing;
        let now = Utc::now();
        let updated_at_ms = timeline.LastUpdatedTime().ok()
            .map(|updated| updated.UniversalTime / 10_000 - 11_644_473_600_000)
            .filter(|updated| *updated > 0);
        let rate = playback.PlaybackRate().ok().and_then(|value| value.Value().ok()).unwrap_or(1.0);
        let reported_duration = timeline.EndTime()?.Duration / 10_000;
        let raw = timeline.Position()?.Duration / 10_000;
        let artwork_key = format!("{app}\n{title}\n{artist}\n{album}");
        let (position_millis, duration_millis, playing) = if super::is_spotify_app(&app) {
            let report = crate::timeline::SessionPosition {
                position: raw, updated_at_ms, rate, playing,
                changing: status == GlobalSystemMediaTransportControlsSessionPlaybackStatus::Changing,
            };
            let (position, playing) = self.spotify_timeline.update(
                &artwork_key, report, reported_duration, now.timestamp_millis(), Instant::now(),
            );
            (position, self.spotify_timeline.duration(reported_duration), playing)
        } else {
            self.spotify_timeline = crate::timeline::SpotifySessionClock::default();
            (self.timeline.position(
                &artwork_key, raw, updated_at_ms, now.timestamp_millis(), reported_duration, playing, rate,
            ), reported_duration, playing)
        };
        if self.artwork_key != artwork_key || self.artwork.is_none() {
            self.artwork = Self::artwork_data(&media);
            self.artwork_key = artwork_key;
        }
        Ok(PlaybackSnapshot {
            title,
            artist,
            album,
            artwork_url: self.artwork.clone(),
            spotify_uri: None,
            device_name: Some(app),
            position_millis,
            duration_millis,
            playing,
            volume: 0.0,
            shuffled: false,
            repeat_mode: "off".into(),
            liked: false,
            intensity: 0.0,
            beat_phase: 0.0,
            bpm: 0.0,
            spectral_centroid: 0.5,
            intensity_bands: Vec::new(),
            observed_at: now,
            capabilities: MusicCapabilities {
                play_pause: controls.IsPlayEnabled()? || controls.IsPauseEnabled()?,
                previous: controls.IsPreviousEnabled()?,
                next: controls.IsNextEnabled()?,
                seek: controls.IsPlaybackPositionEnabled()?,
                volume: false,
                shuffle: false,
                repeat: false,
                spotify_uri: false,
                device_name: true,
            },
        })
    }

    pub fn command(&mut self, command: &MusicCommand) -> Result<()> {
        self.command_for(command, "WINDOWS_MEDIA")
    }

    pub fn command_for(&mut self, command: &MusicCommand, source: &str) -> Result<()> {
        // A command controls the player whose snapshot the user last saw,
        // even if Windows moves its global transport focus in the meantime.
        let session = match &self.selected {
            Some(session) if self.selected_source == source => session.clone(),
            _ => self.session_for(source)?,
        };
        match command.action.as_str() {
            "PLAY_PAUSE" => {
                session.TryTogglePlayPauseAsync()?.get()?;
            }
            "PREVIOUS" => {
                session.TrySkipPreviousAsync()?.get()?;
            }
            "NEXT" => {
                session.TrySkipNextAsync()?.get()?;
            }
            "SEEK" => {
                session
                    .TryChangePlaybackPositionAsync(
                        (command.value.unwrap_or(0.0) * 10_000.0) as i64,
                    )?
                    .get()?;
            }
            _ => {}
        }
        Ok(())
    }
}
