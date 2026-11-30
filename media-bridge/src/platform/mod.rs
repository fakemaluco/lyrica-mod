use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, Ordering};
use std::sync::{Arc, Mutex};

#[derive(Clone, Default, serde::Serialize)]
#[serde(rename_all = "camelCase")]
pub struct StereoMeter {
    pub points: Vec<[i16; 2]>,
    pub band_points: [Vec<[i16; 2]>; 3],
    pub left_peak: f64,
    pub right_peak: f64,
    pub correlation: f64,
}

#[cfg(target_os = "linux")]
mod linux;
#[cfg(target_os = "macos")]
mod macos;
#[cfg(target_os = "windows")]
mod windows;

#[cfg(target_os = "linux")]
pub use linux::SystemMedia;
#[cfg(target_os = "macos")]
pub use macos::SystemMedia;
#[cfg(target_os = "windows")]
pub use windows::SystemMedia;

pub const BAND_COUNT: usize = 16;
pub const WAVEFORM_BIN_BYTES: usize = 19;

#[derive(Default)]
pub struct WaveformQueue {
    pub bytes: Vec<u8>,
    pub rate: u32,
}

impl WaveformQueue {
    pub fn append(&mut self, bytes: &[u8], rate: u32) {
        if self.rate != rate {
            self.bytes.clear();
            self.rate = rate;
        }
        self.bytes.extend_from_slice(bytes);
        // At most 125 ms of display bins; a stalled reader never grows the queue.
        let limit = (rate as usize / 8) * WAVEFORM_BIN_BYTES;
        let excess = self.bytes.len().saturating_sub(limit);
        if excess > 0 { self.bytes.drain(..excess); }
    }
}

/// Shared reactive-audio state produced by the platform capture thread.
/// All values are stored as atomics so the media bridge can read them from
/// its own thread without locks:
/// - intensity / beat_phase / centroid: scaled by 10_000 (0..1)
/// - bpm: stored as-is (60..200)
/// - bands: 16 log-spaced spectrum bands, each scaled by 10_000 (0..1)
#[derive(Clone)]
pub struct IntensityCapture {
    active: Arc<AtomicBool>,
    pub intensity: Arc<AtomicU32>,
    pub beat_phase: Arc<AtomicU32>,
    pub bpm: Arc<AtomicU32>,
    pub centroid: Arc<AtomicU32>,
    pub bands: Arc<[AtomicU32; BAND_COUNT]>,
    pub island_bands: Arc<[AtomicU32; 5]>,
    pub waveform: Arc<Mutex<WaveformQueue>>,
    pub stereo: Arc<Mutex<StereoMeter>>,
    pub capture_end_100ns: Arc<AtomicU64>,
}

impl IntensityCapture {
    /// Creates a capture state that is always zero (used when the platform
    /// has no audio capture, or before the capture thread reports anything).
    pub fn zeroed() -> Self {
        Self {
            active: Arc::new(AtomicBool::new(true)),
            intensity: Arc::new(AtomicU32::new(0)),
            beat_phase: Arc::new(AtomicU32::new(0)),
            bpm: Arc::new(AtomicU32::new(120)),
            centroid: Arc::new(AtomicU32::new(5000)),
            bands: Arc::new([const { AtomicU32::new(0) }; BAND_COUNT]),
            island_bands: Arc::new([const { AtomicU32::new(0) }; 5]),
            waveform: Arc::new(Mutex::new(WaveformQueue::default())),
            stereo: Arc::new(Mutex::new(StereoMeter::default())),
            capture_end_100ns: Arc::new(AtomicU64::new(0)),
        }
    }

    /// Stops the producer behind this snapshot. A replacement capture can then
    /// attach to the newly selected default render endpoint without leaving the
    /// old WASAPI loop running in the background.
    pub fn stop(&self) {
        self.active.store(false, Ordering::Release);
    }

    pub fn is_active(&self) -> bool {
        self.active.load(Ordering::Acquire)
    }

    pub fn intensity(&self) -> f64 {
        self.intensity.load(Ordering::Relaxed) as f64 / 10_000.0
    }

    pub fn beat_phase(&self) -> f64 {
        self.beat_phase.load(Ordering::Relaxed) as f64 / 10_000.0
    }

    pub fn bpm(&self) -> f64 {
        self.bpm.load(Ordering::Relaxed) as f64
    }

    pub fn centroid(&self) -> f64 {
        self.centroid.load(Ordering::Relaxed) as f64 / 10_000.0
    }

    pub fn bands(&self) -> Vec<f64> {
        self.bands
            .iter()
            .map(|band| band.load(Ordering::Relaxed) as f64 / 10_000.0)
            .collect()
    }
}

pub fn capture_age_nanos(capture: &IntensityCapture) -> Option<u64> {
    #[cfg(target_os = "windows")]
    {
        let end = capture.capture_end_100ns.load(Ordering::Acquire);
        let now = windows::qpc_100ns()?;
        if end > 0 { return Some(now.saturating_sub(end).saturating_mul(100)); }
    }
    #[cfg(not(target_os = "windows"))]
    let _ = capture;
    None
}

/// Starts a background reactive-audio capture (intensity, beat, spectrum).
/// Windows uses WASAPI loopback on the default render endpoint; other platforms
/// currently have no capture and keep every value at zero.
pub fn start_intensity_capture() -> IntensityCapture {
    #[cfg(target_os = "windows")]
    {
        if let Some(capture) = windows::start_intensity_capture() {
            return capture;
        }
    }
    IntensityCapture::zeroed()
}

#[derive(Default)]
pub struct RhythmCapture {
    #[cfg(target_os = "windows")]
    source: Option<(u32, IntensityCapture)>,
    #[cfg(target_os = "windows")]
    retry_after: Option<std::time::Instant>,
}

pub fn is_spotify_app(id: &str) -> bool {
    let id = id.rsplit(['\\', '/']).next().unwrap_or(id).trim().to_ascii_lowercase();
    matches!(id.as_str(), "spotify.exe" | "spotify" | "spotify music") || id.starts_with("spotifyab.spotify")
}

impl RhythmCapture {
    pub fn update(&mut self, app: Option<&str>, stream: &crate::reactive_audio::ReactiveAudioStream) {
        #[cfg(target_os = "windows")]
        {
            let spotify = app.is_some_and(is_spotify_app);
            let pid = if spotify { windows::spotify_audio_pid() } else { None };
            if let Some((current, capture)) = &self.source {
                if Some(*current) == pid && capture.is_active() { return; }
                capture.stop();
                self.source = None;
                stream.replace_source(IntensityCapture::zeroed());
            }
            if let Some(pid) = pid {
                let now = std::time::Instant::now();
                if self.retry_after.is_some_and(|retry| retry > now) { return; }
                self.retry_after = Some(now + std::time::Duration::from_secs(3));
                let capture = windows::start_process_capture(pid);
                stream.replace_source(capture.clone());
                self.source = Some((pid, capture));
            }
        }
        #[cfg(not(target_os = "windows"))]
        let _ = (app, stream);
    }
}

impl Drop for RhythmCapture {
    fn drop(&mut self) {
        #[cfg(target_os = "windows")]
        if let Some((_, capture)) = &self.source { capture.stop(); }
    }
}
