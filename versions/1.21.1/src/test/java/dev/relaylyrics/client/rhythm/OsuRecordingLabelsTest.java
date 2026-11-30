package dev.relaylyrics.client.rhythm;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OsuRecordingLabelsTest {
    @Test void acceptsFeaturedArtistCreditsButKeepsRemixAndArtistChecks() {
        assertTrue(OsuBeatmaps.sameRecordingLabels("Non-breath oblige", "PinocchioP",
                "Non-breath oblige feat. Hatsune Miku", "PinocchioP"));
        assertTrue(OsuBeatmaps.sameRecordingLabels("Track (feat. Guest)", "Artist", "Track", "Artist"));
        assertFalse(OsuBeatmaps.sameRecordingLabels("Track", "Artist", "Track feat. Guest (Live)", "Artist"));
        assertFalse(OsuBeatmaps.sameRecordingLabels("Track", "Artist", "Track (Remix)", "Artist"));
        assertFalse(OsuBeatmaps.sameRecordingLabels("Track", "Artist", "Track", "Cover artist"));
        assertFalse(OsuBeatmaps.sameRecordingLabels("Track feat. Guest A", "Artist", "Track feat. Guest B", "Artist"));
    }
}
