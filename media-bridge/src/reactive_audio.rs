use crate::platform::IntensityCapture;
use serde_json::json;
use base64::{Engine, engine::general_purpose::STANDARD};
use std::sync::{Arc, RwLock, atomic::{AtomicBool, Ordering}};
use std::thread;
use std::time::Duration;

/// Publishes meter snapshots; this never opens a device or performs an FFT.
pub struct ReactiveAudioStream {
    source: RwLock<IntensityCapture>,
    enabled: AtomicBool,
    running: AtomicBool,
}

impl ReactiveAudioStream {
    pub fn start(event: &'static str) -> Arc<Self> {
        let stream = Arc::new(Self {
            source: RwLock::new(IntensityCapture::zeroed()),
            enabled: AtomicBool::new(false),
            running: AtomicBool::new(true),
        });
        let worker = stream.clone();
        let system_audio = event == "audio_levels";
        let interval = Duration::from_millis(if system_audio { 16 } else { 50 });
        thread::spawn(move || {
            while worker.running.load(Ordering::Relaxed) {
                if worker.enabled.load(Ordering::Relaxed) {
                    let frame = worker.source.read().ok().map(|source|
                        (pooled_levels(&source), crate::platform::capture_age_nanos(&source),
                         if system_audio { source.stereo.lock().ok().map(|frame| frame.clone()) } else { None },
                         if system_audio { take_waveform(&source) } else { None }));
                    if let Some((levels, age, stereo, waveform)) = frame {
                        crate::output(json!({"type": event, "levels": levels, "capturedAgeNanos": age, "stereo": stereo, "waveform": waveform}));
                    }
                }
                thread::sleep(interval);
            }
        });
        stream
    }

    pub fn replace_source(&self, source: IntensityCapture) {
        if let Ok(mut current) = self.source.write() { *current = source; }
    }
    pub fn set_enabled(&self, enabled: bool) { self.enabled.store(enabled, Ordering::Relaxed); }
    pub fn is_enabled(&self) -> bool { self.enabled.load(Ordering::Relaxed) }
    pub fn stop(&self) { self.running.store(false, Ordering::Relaxed); }
}

fn take_waveform(source: &IntensityCapture) -> Option<serde_json::Value> {
    let (rate, bytes) = {
        let mut queue = source.waveform.lock().ok()?;
        if queue.bytes.is_empty() { return None; }
        (queue.rate, std::mem::take(&mut queue.bytes))
    };
    Some(json!({"rate": rate, "bins": STANDARD.encode(bytes)}))
}

/// Read the unsmoothed calibrated bands; visual attack/release happens only once in Minecraft.
fn pooled_levels(source: &IntensityCapture) -> [u32; 5] {
    std::array::from_fn(|bar| source.island_bands[bar].load(Ordering::Relaxed).min(10_000))
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn stream_uses_calibrated_meter_and_clamps_invalid_values() {
        let source=IntensityCapture::zeroed();
        for band in source.bands.iter() { band.store(10_000,Ordering::Relaxed); }
        assert_eq!(pooled_levels(&source),[0;5]);
        source.island_bands[2].store(3_200,Ordering::Relaxed);
        source.island_bands[4].store(u32::MAX,Ordering::Relaxed);
        assert_eq!(pooled_levels(&source),[0,0,3_200,0,10_000]);
    }
}
