mod ducking;
mod platform;
mod timeline;
mod session_selection;
mod reactive_audio;
mod island_meter;

use anyhow::Result;
use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use serde_json::{Value, json};
use std::io::{self, BufRead, Write};
use std::sync::mpsc::{self, Receiver};
use std::thread;
use std::time::{Duration, Instant};

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct MusicCapabilities {
    pub play_pause: bool,
    pub previous: bool,
    pub next: bool,
    pub seek: bool,
    pub volume: bool,
    pub shuffle: bool,
    pub repeat: bool,
    pub spotify_uri: bool,
    pub device_name: bool,
}

impl MusicCapabilities {
    fn unavailable() -> Self {
        Self {
            play_pause: false,
            previous: false,
            next: false,
            seek: false,
            volume: false,
            shuffle: false,
            repeat: false,
            spotify_uri: false,
            device_name: false,
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PlaybackSnapshot {
    pub title: String,
    pub artist: String,
    pub album: String,
    pub artwork_url: Option<String>,
    pub spotify_uri: Option<String>,
    pub device_name: Option<String>,
    pub position_millis: i64,
    pub duration_millis: i64,
    pub playing: bool,
    pub volume: f64,
    pub shuffled: bool,
    pub repeat_mode: String,
    #[serde(default)]
    pub liked: bool,
    #[serde(default)]
    pub intensity: f64,
    #[serde(default)]
    pub beat_phase: f64,
    #[serde(default)]
    pub bpm: f64,
    #[serde(default)]
    pub spectral_centroid: f64,
    #[serde(default)]
    pub intensity_bands: Vec<f64>,
    pub observed_at: DateTime<Utc>,
    pub capabilities: MusicCapabilities,
}

impl PlaybackSnapshot {
    fn unavailable() -> Self {
        Self {
            title: "Nothing playing".into(),
            artist: String::new(),
            album: String::new(),
            artwork_url: None,
            spotify_uri: None,
            device_name: None,
            position_millis: 0,
            duration_millis: 0,
            playing: false,
            volume: 0.0,
            shuffled: false,
            repeat_mode: "off".into(),
            liked: false,
            intensity: 0.0,
            beat_phase: 0.0,
            bpm: 0.0,
            spectral_centroid: 0.5,
            intensity_bands: Vec::new(),
            observed_at: Utc::now(),
            capabilities: MusicCapabilities::unavailable(),
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct MusicCommand {
    pub action: String,
    pub value: Option<f64>,
}

enum Event {
    Command(MusicCommand, String),
    Source(String),
    ReloadAudioOutput,
    Shutdown,
}

fn stdin_events(sender: mpsc::Sender<Event>, audio: std::sync::Arc<reactive_audio::ReactiveAudioStream>,
                rhythm: std::sync::Arc<reactive_audio::ReactiveAudioStream>,
                ducking: mpsc::Sender<ducking::Command>) {
    thread::spawn(move || {
        for line in io::stdin().lock().lines().map_while(Result::ok) {
            let Ok(value) = serde_json::from_str::<Value>(&line) else {
                continue;
            };
            match value.get("type").and_then(Value::as_str) {
                Some("command") => {
                    if let Ok(command) = serde_json::from_value(value["command"].clone()) {
                        let source = value.get("source").and_then(Value::as_str)
                            .unwrap_or("AUTOMATIC").to_owned();
                        if sender.send(Event::Command(command, source)).is_err() { break; }
                    }
                }
                Some("source") => {
                    let source = value.get("source").and_then(Value::as_str)
                        .unwrap_or("AUTOMATIC").to_owned();
                    if sender.send(Event::Source(source)).is_err() { break; }
                }
                Some("ducking") => {
                    if let Ok(request) = serde_json::from_value::<Option<ducking::Request>>(value["request"].clone()) {
                        let _ = ducking.send(ducking::Command::Update(request));
                    }
                }
                Some("audio_levels_enabled") => audio.set_enabled(value["enabled"].as_bool().unwrap_or(false)),
                Some("rhythm_audio_enabled") if value["version"].as_u64() == Some(1) =>
                    rhythm.set_enabled(value["enabled"].as_bool().unwrap_or(false)),
                Some("reload_audio_output") => {
                    if sender.send(Event::ReloadAudioOutput).is_err() { break; }
                }
                _ => {}
            }
        }
        // The helper is a child of Minecraft. EOF means the Java side closed or
        // crashed, so keeping the loopback port alive would create an orphan that
        // prevents the next game session from producing a pairing code.
        let _ = ducking.send(ducking::Command::Shutdown);
        let _ = sender.send(Event::Shutdown);
    });
}

fn output(value: Value) {
    let stdout = io::stdout();
    let mut lock = stdout.lock();
    let _ = serde_json::to_writer(&mut lock, &value);
    let _ = writeln!(&mut lock);
    let _ = lock.flush();
}

fn main() -> Result<()> {
    let (sender, receiver) = mpsc::channel();
    let audio = reactive_audio::ReactiveAudioStream::start("audio_levels");
    let rhythm = reactive_audio::ReactiveAudioStream::start("rhythm_audio_levels");
    let mut system = platform::SystemMedia::new()?;
    let ducking = ducking::Controller::start();
    stdin_events(sender, audio.clone(), rhythm.clone(), ducking.sender.clone());
    output(json!({"type": "rhythm_protocol", "version": 1, "isolated": cfg!(target_os = "windows")}));
    let mut intensity = platform::start_intensity_capture();
    audio.replace_source(intensity.clone());
    let mut active_source = "AUTOMATIC".to_owned();
    let mut timeline = timeline::TimelineTracker::default();
    let mut rhythm_capture = platform::RhythmCapture::default();
    loop {
        if !drain_events(&receiver, &mut system, &mut active_source, &mut intensity, &audio) {
            ducking.stop();
            audio.stop();
            rhythm.stop();
            intensity.stop();
            return Ok(());
        }
        let mut snapshot = system.snapshot_for(&active_source).unwrap_or_else(|_| PlaybackSnapshot::unavailable());
        let spotify_system_clock = cfg!(windows)
            && snapshot.device_name.as_deref().is_some_and(platform::is_spotify_app);
        let active_media_app = if snapshot.playing { snapshot.device_name.clone() } else { None };
        rhythm_capture.update(if rhythm.is_enabled() { active_media_app.as_deref() } else { None }, &rhythm);
        snapshot.intensity = intensity.intensity();
        if spotify_system_clock {
            timeline = timeline::TimelineTracker::default();
        } else {
            timeline.update(&mut snapshot, Instant::now());
        }
        snapshot.beat_phase = intensity.beat_phase();
        snapshot.bpm = intensity.bpm();
        snapshot.spectral_centroid = intensity.centroid();
        snapshot.intensity_bands = intensity.bands();
        let source = if spotify_system_clock { "WINDOWS_SPOTIFY" } else { "WINDOWS_MEDIA" };
        output(json!({"type": "snapshot", "snapshot": snapshot, "activeSource": source, "activeMediaApp": active_media_app}));
        thread::sleep(Duration::from_millis(500));
    }
}

fn drain_events(
    receiver: &Receiver<Event>,
    system: &mut platform::SystemMedia,
    active_source: &mut String,
    intensity: &mut platform::IntensityCapture,
    audio: &reactive_audio::ReactiveAudioStream,
) -> bool {
    while let Ok(event) = receiver.try_recv() {
        match event {
            Event::Command(command, source) => {
                if source != "SPOTIFY_ACCOUNT" { let _ = system.command_for(&command, &source); }
            }
            Event::Source(source) => *active_source = source,
            Event::ReloadAudioOutput => {
                intensity.stop();
                *intensity = platform::start_intensity_capture();
                audio.replace_source(intensity.clone());
                output(json!({"type": "audio_output_reloaded"}));
            }
            Event::Shutdown => return false,
        }
    }
    true
}

impl PlaybackSnapshot {
    fn is_meaningful(&self) -> bool {
        let title = self.title.trim();
        !title.is_empty() && !title.eq_ignore_ascii_case("nothing playing")
    }

}
