use std::time::Instant;

use chrono::Utc;

use crate::PlaybackSnapshot;

/// Positions in Windows media sessions are anchored to LastUpdatedTime, not
/// necessarily to the instant the bridge reads them. Account for that initial
/// age before the monotonic tracker handles repeated reports.
pub fn project_position(position: i64, duration: i64, playing: bool, rate: f64, age_ms: i64) -> i64 {
    let projected = if playing && (0..=300_000).contains(&age_ms) && rate.is_finite() && rate > 0.0 {
        position.saturating_add((age_ms as f64 * rate) as i64)
    } else { position };
    if duration > 0 { projected.clamp(0, duration) } else { projected.max(0) }
}

/// Keeps a retained Windows timeline report from becoming the next song's clock.
#[cfg(any(windows, test))]
#[derive(Default)]
pub struct WindowsTimeline {
    track: String,
    last_anchor: Option<(i64, i64)>,
    outgoing_anchor: Option<(i64, i64)>,
}

#[cfg(any(windows, test))]
impl WindowsTimeline {
    pub fn position(&mut self, track: &str, raw: i64, updated_at_ms: Option<i64>,
                    now_ms: i64, duration: i64, playing: bool, rate: f64) -> i64 {
        if self.track != track {
            self.outgoing_anchor = self.last_anchor;
            self.track = track.to_owned();
        }
        if let Some((old_timestamp, old_position)) = self.outgoing_anchor {
            if updated_at_ms.is_none_or(|updated| updated <= old_timestamp) {
                // Metadata and transport update independently. If only the position
                // changed, use it without projecting from the previous song's time.
                return if old_position > 2_500 && (old_position - raw).abs() <= 800 {
                    0
                } else {
                    project_position(raw, duration, false, rate, 0)
                };
            }
            self.outgoing_anchor = None;
        }
        if let Some(updated) = updated_at_ms {
            self.last_anchor = Some((updated, raw));
        }
        let age_ms = updated_at_ms.map_or(0, |updated| now_ms - updated);
        project_position(raw, duration, playing, rate, age_ms)
    }
}

#[cfg(any(windows, test))]
#[derive(Clone, Copy, PartialEq)]
pub struct SessionPosition {
    pub position: i64,
    pub updated_at_ms: Option<i64>,
    pub rate: f64,
    pub playing: bool,
    pub changing: bool,
}

#[cfg(any(windows, test))]
#[derive(Default)]
pub struct SpotifySessionClock {
    track: String,
    duration: i64,
    report: Option<SessionPosition>,
    outgoing: Option<SessionPosition>,
    pending_position: Option<i64>,
    anchor: Option<(i64, Instant)>,
}

#[cfg(any(windows, test))]
impl SpotifySessionClock {
    pub fn update(
        &mut self, track: &str, mut report: SessionPosition, duration: i64, wall_ms: i64, now: Instant,
    ) -> (i64, bool) {
        if self.track != track {
            self.outgoing = self.report.take().or(self.outgoing);
            self.track = track.to_owned();
            self.duration = 0;
            self.pending_position = None;
            self.anchor = None;
        } else if self.duration > 0 && duration > 0
            && (self.duration - duration).abs() >= 500 && report.position <= 12_000
        {
            let (position, playing) = self.position_at(self.duration, now);
            if playing && self.duration - position <= 12_000 {
                // The timeline already belongs to the incoming song, but the title has
                // not changed yet. Keep projecting the outgoing song from its own report.
                return (position, playing);
            }
        }

        if report.changing {
            let (position, playing) = self.position_at(duration, now);
            // Spotify can announce a transport change at the end of the outgoing song.
            return (position, playing && duration > 0 && duration - position <= 2_000);
        }

        report.rate = if report.rate.is_finite() && report.rate > 0.0 { report.rate } else { 1.0 };
        let mut confirmed_track = false;
        if let Some(outgoing) = self.outgoing {
            let retains_position = outgoing.position > 2_500
                && (outgoing.position - report.position).abs() <= 800;
            if retains_position { return (0, false); }
            if report.updated_at_ms <= outgoing.updated_at_ms || report.updated_at_ms.is_none() {
                // If the timestamp was retained, two distinct near-start positions
                // still identify the new timeline on clients that don't stamp it.
                let advanced = self.pending_position.is_some_and(|previous|
                    previous < report.position && report.position <= 8_000);
                self.pending_position = Some(report.position);
                if !advanced { return self.position_at(duration, now); }
                report.updated_at_ms = None;
            } else {
                self.outgoing = None;
                self.pending_position = None;
                confirmed_track = true;
            }
        }

        let previous = self.report;
        if let Some(previous) = previous {
            if report.updated_at_ms.is_some() && report.updated_at_ms < previous.updated_at_ms {
                return self.position_at(duration, now);
            }
            let repeated = report.position == previous.position
                && report.playing == previous.playing && report.rate == previous.rate;
            if repeated && !confirmed_track { return self.position_at(duration, now); }
        }
        let new_timestamp = previous.is_none_or(|value| value.updated_at_ms != report.updated_at_ms);
        let age = if new_timestamp {
            report.updated_at_ms.map_or(0, |updated| wall_ms - updated)
        } else {
            0
        };
        let position = project_position(report.position, duration, report.playing, report.rate, age);
        self.report = Some(report);
        self.anchor = Some((position, now));
        self.duration = duration;
        (position, report.playing)
    }

    pub fn duration(&self, reported: i64) -> i64 {
        if self.duration > 0 { self.duration } else { reported }
    }

    fn position_at(&self, duration: i64, now: Instant) -> (i64, bool) {
        let (Some(report), Some((position, at))) = (self.report, self.anchor) else { return (0, false); };
        let elapsed = if report.playing {
            now.saturating_duration_since(at).as_secs_f64() * 1_000.0 * report.rate
        } else {
            0.0
        };
        let position = project_position(position.saturating_add(elapsed as i64), duration, false, 1.0, 0);
        (position, report.playing)
    }
}

/** Keeps lyric time moving when Windows or a background browser repeats a stale position. */
#[derive(Default)]
pub struct TimelineTracker {
    track: String,
    raw_position: i64,
    position: f64,
    observed: Option<Instant>,
    playing: bool,
    sample_time: Option<chrono::DateTime<Utc>>,
    opening_until: Option<Instant>,
}

impl TimelineTracker {
    pub fn update(&mut self, snapshot: &mut PlaybackSnapshot, now: Instant) {
        self.update_at(snapshot, now, Utc::now());
    }

    fn update_at(&mut self, snapshot: &mut PlaybackSnapshot, now: Instant, wall_now: chrono::DateTime<Utc>) {
        if !snapshot.is_meaningful() {
            *self = Self::default();
            return;
        }
        let track = format!("{}\n{}\n{}\n{}", snapshot.spotify_uri.as_deref().unwrap_or(""),
            snapshot.title, snapshot.artist, snapshot.duration_millis);
        let raw = snapshot.position_millis.max(0);
        let sample_time = snapshot.observed_at;
        let age_ms = (wall_now - sample_time).num_milliseconds().clamp(0, 2_000);
        let switching = self.observed.is_some() && self.track != track;
        let opening = switching && self.playing && snapshot.playing && raw <= 2500;
        let observed = raw as f64 + if snapshot.playing && !(opening && age_ms > 350) { age_ms as f64 } else { 0.0 };
        if self.observed.is_none() || self.track != track {
            self.opening_until = opening.then(|| now + std::time::Duration::from_millis(1250));
            self.sample_time = None;
            self.track = track;
            self.raw_position = raw;
            self.position = observed;
            self.observed = Some(now);
            self.playing = snapshot.playing;
        } else {
            let elapsed = now.duration_since(self.observed.unwrap()).as_secs_f64();
            let mut predicted = self.position + if self.playing { elapsed * 1_000.0 } else { 0.0 };
            if let Some(until) = self.opening_until {
                predicted = self.position + now.saturating_duration_since(until).as_secs_f64().min(elapsed) * 1_000.0;
            }
            let fresh = self.sample_time.is_none_or(|previous| sample_time >= previous);
            let state_changed = snapshot.playing != self.playing;
            if fresh && (state_changed || raw != self.raw_position) {
                let error = observed - predicted;
                // Correct in BOTH directions. Previously a new sample over a second
                // behind our prediction was ignored forever, leaving lyrics ahead.
                self.position = if self.opening_until.is_some() || state_changed || !snapshot.playing || error.abs() >= 750.0 {
                    observed
                } else {
                    predicted + error * (1.0 - (-elapsed / 0.12).exp())
                };
                self.opening_until = None;
            } else {
                self.position = predicted;
            }
            if self.opening_until.is_some_and(|until| now >= until) { self.opening_until = None; }
            if fresh {
                self.raw_position = raw;
                self.playing = snapshot.playing;
            }
            self.observed = Some(now);
        }
        self.sample_time = Some(self.sample_time.map_or(sample_time, |previous| previous.max(sample_time)));
        if snapshot.duration_millis > 0 {
            self.position = self.position.min(snapshot.duration_millis as f64);
        }
        snapshot.position_millis = self.position.round().max(0.0) as i64;
        snapshot.observed_at = wall_now;
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::time::Duration;

    fn report(position: i64, updated: i64) -> SessionPosition {
        SessionPosition {
            position, updated_at_ms: Some(updated), rate: 1.0, playing: true, changing: false,
        }
    }

    #[test]
    fn spotify_waits_for_the_new_timeline_then_uses_its_timestamp() {
        let time = Instant::now();
        let mut clock = SpotifySessionClock::default();
        assert_eq!(clock.update("One", report(177_500, 10_000), 180_000, 10_000, time), (177_500, true));
        let changing = SessionPosition { changing: true, playing: false, ..report(180_000, 11_000) };
        assert_eq!(clock.update("One", changing, 180_000, 11_000, time + Duration::from_secs(1)), (178_500, true));
        assert_eq!(clock.update("Two", changing, 180_000, 11_500, time + Duration::from_millis(1_500)), (0, false));
        assert_eq!(clock.update("Two", report(0, 10_000), 180_000, 12_000, time + Duration::from_secs(2)), (0, false));
        assert_eq!(clock.update("Two", report(100, 12_300), 180_000, 12_400, time + Duration::from_millis(2_400)), (200, true));
        // A later backward correction replaces the anchor instead of preserving a mix offset.
        assert_eq!(clock.update("Two", report(1_000, 13_700), 180_000, 13_800, time + Duration::from_millis(3_800)), (1_100, true));
        assert_eq!(clock.update("Two", report(1_000, 13_700), 180_000, 93_800, time + Duration::from_millis(83_800)), (81_100, true));
    }

    #[test]
    fn spotify_uses_moving_reports_with_a_reused_timestamp_then_reanchors_on_confirmation() {
        let time = Instant::now();
        let mut clock = SpotifySessionClock::default();
        clock.update("One", report(179_000, 10_000), 180_000, 10_000, time);
        assert_eq!(clock.update("Two", report(0, 10_000), 180_000, 11_000, time + Duration::from_secs(1)), (0, false));
        assert_eq!(clock.update("Two", report(300, 10_000), 180_000, 11_500, time + Duration::from_millis(1_500)), (300, true));
        assert_eq!(clock.update("Two", report(600, 10_000), 180_000, 12_000, time + Duration::from_secs(2)), (600, true));
        assert_eq!(clock.update("Two", report(600, 12_100), 180_000, 12_500, time + Duration::from_millis(2_500)), (1_000, true));
    }

    #[test]
    fn spotify_keeps_outgoing_time_when_the_next_timeline_arrives_before_its_title() {
        let time = Instant::now();
        let mut clock = SpotifySessionClock::default();
        clock.update("One", report(178_000, 10_000), 180_000, 10_000, time);
        assert_eq!(clock.update("One", report(4_400, 10_500), 173_910, 10_500, time + Duration::from_millis(500)), (178_500, true));
        assert_eq!(clock.duration(173_910), 180_000);
        assert_eq!(clock.update("Two", report(5_000, 11_000), 173_910, 11_100, time + Duration::from_millis(1_100)), (5_100, true));
        assert_eq!(clock.duration(173_910), 173_910);
    }

    #[test]
    fn spotify_reconciles_speed_pause_and_seek_from_the_session_reports() {
        let time = Instant::now();
        let mut clock = SpotifySessionClock::default();
        let fast = SessionPosition { rate: 1.1, ..report(10_000, 10_000) };
        assert_eq!(clock.update("One", fast, 180_000, 10_000, time), (10_000, true));
        assert_eq!(clock.update("One", fast, 180_000, 11_000, time + Duration::from_secs(1)), (11_100, true));
        let paused = SessionPosition { playing: false, ..report(11_000, 11_100) };
        assert_eq!(clock.update("One", paused, 180_000, 11_100, time + Duration::from_millis(1_100)), (11_000, false));
        assert_eq!(clock.update("One", paused, 180_000, 12_000, time + Duration::from_secs(2)), (11_000, false));
        assert_eq!(clock.update("One", report(25_000, 12_000), 180_000, 12_000, time + Duration::from_secs(2)), (25_000, true));
    }

    #[test]
    fn projects_initial_os_position_from_report_timestamp_only_when_playing() {
        assert_eq!(project_position(10_000, 120_000, true, 1.0, 3_000), 13_000);
        assert_eq!(project_position(10_000, 120_000, false, 1.0, 3_000), 10_000);
        assert_eq!(project_position(119_000, 120_000, true, 1.0, 3_000), 120_000);
        assert_eq!(project_position(10_000, 120_000, true, 1.0, -1), 10_000);
        assert_eq!(project_position(10_000, 120_000, true, 1.0, 86_400_000), 10_000);
    }

    #[test]
    fn windows_does_not_project_a_new_song_from_the_outgoing_timestamp() {
        let mut timeline = WindowsTimeline::default();
        assert_eq!(timeline.position("One", 160_000, Some(10_000), 12_000, 177_000, true, 1.0), 162_000);
        assert_eq!(timeline.position("Two", 160_000, Some(10_000), 12_500, 180_000, true, 1.0), 0);
        assert_eq!(timeline.position("Two", 40, Some(10_000), 13_000, 180_000, true, 1.0), 40);
        assert_eq!(timeline.position("Two", 40, Some(10_000), 15_000, 180_000, true, 1.0), 40);
        assert_eq!(timeline.position("Two", 2_610, Some(15_100), 15_200, 180_000, true, 1.0), 2_710);
        assert_eq!(timeline.position("Two", 2_610, Some(15_100), 15_700, 180_000, true, 1.0), 3_210);
    }

    #[test]
    fn windows_uses_a_fresh_anchor_on_the_first_sample_of_a_mix() {
        let mut timeline = WindowsTimeline::default();
        timeline.position("One", 160_000, Some(10_000), 12_000, 177_000, true, 1.0);
        assert_eq!(timeline.position("Two", 1_600, Some(12_000), 12_500, 180_000, true, 1.0), 2_100);
        assert_eq!(timeline.position("Two", 1_600, Some(12_000), 12_700, 180_000, false, 1.0), 1_600);
    }

    fn song(raw: i64, playing: bool) -> PlaybackSnapshot {
        let mut value = PlaybackSnapshot::unavailable();
        value.title = "Track".into();
        value.position_millis = raw;
        value.duration_millis = 30_000;
        value.playing = playing;
        value
    }

    #[test]
    fn catches_up_to_new_reports_that_are_over_a_second_behind() {
        let mut tracker = TimelineTracker::default();
        let start = Instant::now();
        let wall = Utc::now();
        let mut first = song(10_000, true);
        first.observed_at = wall;
        tracker.update_at(&mut first, start, wall);
        let mut corrected = song(10_100, true);
        corrected.observed_at = wall + chrono::Duration::milliseconds(2_000);
        tracker.update_at(&mut corrected, start + Duration::from_secs(2), wall + chrono::Duration::milliseconds(2_000));
        assert_eq!(corrected.position_millis, 10_100);
    }

    #[test]
    fn pause_uses_the_reported_position_even_when_the_last_raw_value_repeats() {
        let mut tracker = TimelineTracker::default();
        let start = Instant::now();
        tracker.update(&mut song(8_000, true), start);
        let mut paused = song(8_000, false);
        tracker.update(&mut paused, start + Duration::from_secs(2));
        assert_eq!(paused.position_millis, 8_000);
    }

    #[test]
    fn elapsed_time_is_not_lost_during_a_bridge_stall() {
        let mut tracker = TimelineTracker::default();
        let start = Instant::now();
        let mut first = song(1_000, true);
        tracker.update(&mut first, start);
        let mut repeated = song(1_000, true);
        tracker.update(&mut repeated, start + Duration::from_secs(8));
        assert!((8_990..=9_010).contains(&repeated.position_millis));
    }

    #[test]
    fn advances_through_repeated_windows_positions() {
        let mut tracker = TimelineTracker::default();
        let start = Instant::now();
        for index in 0..7 {
            let mut value = song(1_000, true);
            tracker.update(&mut value, start + Duration::from_millis(index * 500));
            if index == 6 { assert!((3_900..=4_100).contains(&value.position_millis)); }
        }
    }

    #[test]
    fn a_transition_holds_repeated_opening_reports_then_accepts_real_progress() {
        let start = Instant::now();
        let wall = Utc::now();
        let mut tracker = TimelineTracker::default();
        let mut outgoing = song(27_000, true);
        outgoing.observed_at = wall;
        tracker.update_at(&mut outgoing, start, wall);
        for ms in [500, 1000] {
            let mut incoming = song(0, true);
            incoming.title = "Incoming".into();
            incoming.observed_at = wall - chrono::Duration::milliseconds(800);
            tracker.update_at(&mut incoming, start + Duration::from_millis(ms), wall + chrono::Duration::milliseconds(ms as i64));
            assert_eq!(incoming.position_millis, 0);
        }
        let mut incoming = song(240, true);
        incoming.title = "Incoming".into();
        incoming.observed_at = wall + chrono::Duration::milliseconds(1500);
        let report = incoming.observed_at;
        tracker.update_at(&mut incoming, start + Duration::from_millis(1500), report);
        assert_eq!(incoming.position_millis, 240);
    }

    #[test]
    fn follows_seek_and_freezes_on_pause() {
        let mut tracker = TimelineTracker::default();
        let start = Instant::now();
        tracker.update(&mut song(8_000, true), start);
        let mut sought = song(2_000, true);
        tracker.update(&mut sought, start + Duration::from_millis(500));
        assert_eq!(sought.position_millis, 2_000);
        let mut paused = song(2_000, false);
        tracker.update(&mut paused, start + Duration::from_millis(1_000));
        let mut later = song(2_000, false);
        tracker.update(&mut later, start + Duration::from_millis(2_000));
        assert_eq!(later.position_millis, paused.position_millis);
    }
}
