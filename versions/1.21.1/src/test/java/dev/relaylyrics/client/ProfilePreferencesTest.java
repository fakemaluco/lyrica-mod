package dev.relaylyrics.client;

import dev.lyrica.engine.StatusMetrics;
import dev.relaylyrics.protocol.ProtocolCodec;
import dev.relaylyrics.protocol.music.MusicCapabilities;
import dev.relaylyrics.protocol.music.PlaybackSnapshot;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ProfilePreferencesTest {
    @Test
    void mediaTracksWithoutUrisHaveStableLocalIdentitiesAcrossSources() {
        String id = ProfileReporter.profileTrackId(null, "Spotify.exe", "Track", "Artist", "Album");
        assertThat(id).startsWith("local:media:");
        for (String source : new String[]{"SpotifyAB.SpotifyMusic_zpdnekdrzrea0!Spotify",
                "C:\\Apps\\Spotify.exe", "Deezer.exe", "AppleMusic.exe", "TIDAL.exe",
                "YouTube Music", "YouTube", "chrome.exe", "msedge.exe", "firefox.exe",
                "vlc.exe", "", null}) {
            assertThat(ProfileReporter.profileTrackId(null, source,
                    " track ", "ARTIST", " album ")).isEqualTo(id);
        }
        assertThat(ProfileReporter.profileTrackId("youtube:video:abcdefghijk", "chrome.exe",
                "Track", "Artist", "Album")).isEqualTo(id);
        assertThat(ProfileReporter.profileTrackId("deezer:track:123", "Deezer.exe",
                "Track", "Artist", "Album")).isEqualTo(id);
        assertThat(ProfileReporter.profileTrackId(null, "Spotify.exe",
                "Different track", "Artist", "Album")).isNotEqualTo(id);
        assertThat(ProfileReporter.profileTrackId(null, "Spotify.exe",
                "Track", "Different artist", "Album")).isNotEqualTo(id);
        assertThat(ProfileReporter.profileTrackId(null, "Spotify.exe",
                "Track", "Artist", "Different album")).isNotEqualTo(id);
    }

    @Test
    void metadataFallbackRequiresTitleAndArtistAndKeepsSpotifyNoiseExcluded() {
        for (String source : new String[]{"Spotify.exe", "chrome.exe", "Deezer.exe", null}) {
            assertThat(ProfileReporter.profileTrackId(null, source, "Video title", "", "")).isNull();
            assertThat(ProfileReporter.profileTrackId(null, source, "Video title", null, "")).isNull();
            assertThat(ProfileReporter.profileTrackId(null, source, " ", "Artist", "")).isNull();
            assertThat(ProfileReporter.profileTrackId(null, source, null, "Artist", "")).isNull();
            assertThat(ProfileReporter.profileTrackId(null, source, "Nothing playing", "Artist", "")).isNull();
        }
        assertThat(ProfileReporter.profileTrackId(null, "Spotify.exe", "Advertisement", "Spotify", "")).isNull();
        assertThat(ProfileReporter.profileTrackId(null, "Spotify.exe", "DJ", "Spotify DJ", "")).isNull();
    }

    @Test
    void officialMusicIdentitiesStillTakePrecedence() {
        String spotify = "spotify:track:1234567890123456789012";
        String youtubeMusic = "youtube:music:abcdefghijk";
        assertThat(ProfileReporter.profileTrackId(spotify, null, "Track", "Artist", "")).isEqualTo(spotify);
        assertThat(ProfileReporter.profileTrackId(youtubeMusic, "chrome.exe",
                "Track", "Artist", "")).isEqualTo(youtubeMusic);
    }

    @Test
    void bawMcIsRecognizedByItsPublicDomain() {
        assertThat(ProfileReporter.knownProfileNetwork("bawmc.net")).isEqualTo("bawmc");
        assertThat(ProfileReporter.knownProfileNetwork("PLAY.BAWMC.NET.:25565")).isEqualTo("bawmc");
        assertThat(ProfileReporter.knownProfileNetwork("bawmc.net.example.com")).isEmpty();
    }

    @Test
    void profileStatsAreOnByDefaultAndExplicitOptOutPersistsForOneAccount() {
        UUID account = UUID.randomUUID();
        ClientPreferences preferences = new ClientPreferences();
        assertThat(preferences.isProfileStatsFor(account)).isTrue();
        preferences.setProfileStatsFor(account, false);
        ClientPreferences reopened = ProtocolCodec.read(ProtocolCodec.write(preferences), ClientPreferences.class);
        assertThat(reopened.isProfileStatsFor(account)).isFalse();
        assertThat(reopened.isProfileStatsFor(UUID.randomUUID())).isTrue();
        reopened.setProfileStatsFor(account, true);
        assertThat(ProtocolCodec.read(ProtocolCodec.write(reopened), ClientPreferences.class)
                .isProfileStatsFor(account)).isTrue();
    }

    @Test
    void oldSavedDisabledSettingStaysDisabled() throws Exception {
        UUID account = UUID.randomUUID();
        var mapper = ProtocolCodec.mapper();
        var oldPreferences = mapper.readValue("{\"profileStatsAccount\":null}", ClientPreferences.class);
        assertThat(oldPreferences.isProfileStatsFor(account)).isFalse();
        var saved = ProtocolCodec.read(ProtocolCodec.write(oldPreferences), ClientPreferences.class);
        assertThat(saved.isProfileStatsFor(account)).isFalse();
        var enabled = mapper.readValue("{\"profileStatsAccount\":\"" + account + "\"}", ClientPreferences.class);
        assertThat(enabled.isProfileStatsFor(account)).isTrue();
    }

    @Test
    void lrcRedProfileCounterCanRunWithoutPublicStatus() {
        StatusMetrics.setEnabled(false);
        StatusMetrics.setProfileRequestsEnabled(true);
        try {
            StatusMetrics.lrcRedRequest();
            assertThat(StatusMetrics.drainProfileRequests()).isEqualTo(1);
            assertThat(StatusMetrics.drain()).isEmpty();
            StatusMetrics.lrcRedRequest();
            StatusMetrics.setProfileRequestsEnabled(false);
            StatusMetrics.lrcRedRequest();
            assertThat(StatusMetrics.drainProfileRequests()).isZero();
        } finally {
            StatusMetrics.setProfileRequestsEnabled(false);
        }
    }

    @Test
    void profileCardParsesDisplayNameHandleAndDiscordAvatar() throws Exception {
        UUID id = UUID.fromString("119592c4-061c-4c92-8ed8-73438b861ff7");
        var account = new ProfileReporter.Account(id, "Fakiz_");
        var json = ProtocolCodec.mapper().readTree("""
                {
                  "username": "Fakiz_",
                  "displayName": "Fake",
                  "avatarUrl": "https://cdn.discordapp.com/avatars/123/abc.gif?size=256"
                }
                """);
        var card = ProfileReporter.parseProfileCard(account, 200, json);
        assertThat(card.exists()).isTrue();
        assertThat(card.primaryName()).isEqualTo("Fake");
        assertThat(card.handle()).isEqualTo("@Fakiz_");
        assertThat(card.avatarUrl()).isEqualTo("https://cdn.discordapp.com/avatars/123/abc.gif?size=256");
        assertThat(card.profileUrl()).isEqualTo("https://lyrica.fakiz.dev/Fakiz_");
    }

    @Test
    void profileCardFallsBackToMinecraftIdentityWhenNotFound() {
        UUID id = UUID.fromString("119592c4-061c-4c92-8ed8-73438b861ff7");
        var account = new ProfileReporter.Account(id, "Fakiz_");
        var card = ProfileReporter.parseProfileCard(account, 404, null);
        assertThat(card.exists()).isFalse();
        assertThat(card.primaryName()).isEqualTo("Fakiz_");
        assertThat(card.handle()).isEqualTo("@Fakiz_");
        assertThat(card.avatarUrl()).isEqualTo("https://mc-heads.net/avatar/119592c4061c4c928ed873438b861ff7/160");
        assertThat(card.profileUrl()).isEqualTo("https://lyrica.fakiz.dev/Fakiz_");
    }

    @Test
    void profileCoverKeepsHttpsAndDropsDataOrLocalUrls() {
        assertThat(ProfileReporter.profileCover("https://i.scdn.co/image/abc")).isEqualTo("https://i.scdn.co/image/abc");
        assertThat(ProfileReporter.profileCover("data:image/png;base64,iVBORw0KGgoAAAANSUhEUg==")).isEmpty();
        assertThat(ProfileReporter.profileCover("http://example.com/cover.png")).isEmpty();
        assertThat(ProfileReporter.profileCover("file:///C:/cover.png")).isEmpty();
        assertThat(ProfileReporter.profileCover(null)).isEmpty();
    }

    @Test
    void mediaBridgeObserveTracksContinuousPlaybackPauseResumeAndTrackChanges() {
        ProfileReporter.resetForTest();
        try {
            long sec = 1_000_000_000L;
            long t = sec;
            var trackA = new PlaybackSnapshot("Song One", "Artist One", "Album One",
                    "data:image/png;base64,AAAA", null, "Spotify.exe",
                    10_000, 180_000, true, 1.0, false, "off", false,
                    0, 0, 0, 0.5, new double[0], Instant.now(), MusicCapabilities.unavailable());
            var trackAPaused = new PlaybackSnapshot("Song One", "Artist One", "Album One",
                    "data:image/png;base64,AAAA", null, "Spotify.exe",
                    14_000, 180_000, false, 1.0, false, "off", false,
                    0, 0, 0, 0.5, new double[0], Instant.now(), MusicCapabilities.unavailable());
            var trackB = new PlaybackSnapshot("Song Two", "Artist Two", "Album Two",
                    "https://example.com/cover.jpg", null, "YouTube Music",
                    1_000, 200_000, true, 1.0, false, "off", false,
                    0, 0, 0, 0.5, new double[0], Instant.now(), MusicCapabilities.unavailable());

            for (int i = 0; i <= 16; i++) {
                ProfileReporter.observeForTest(t, trackA, 10_000 + i * 250L, "");
                t += sec / 4;
            }
            for (int i = 0; i < 8; i++) {
                ProfileReporter.observeForTest(t, trackAPaused, 14_000, "");
                t += sec / 4;
            }
            for (int i = 0; i < 8; i++) {
                ProfileReporter.observeForTest(t, trackA, 14_000 + i * 250L, "");
                t += sec / 4;
            }
            for (int i = 0; i <= 8; i++) {
                ProfileReporter.observeForTest(t, trackB, 1_000 + i * 250L, "");
                t += sec / 4;
            }

            var listenEvents = ProfileReporter.drainEventsForTest().stream()
                    .filter(e -> "listen".equals(e.get("kind")))
                    .toList();
            assertThat(listenEvents).hasSize(2);
            var first = listenEvents.get(0);
            var second = listenEvents.get(1);
            assertThat(first.get("title")).isEqualTo("Song One");
            assertThat(first.get("artist")).isEqualTo("Artist One");
            assertThat(first.get("cover")).isEqualTo("");
            assertThat((String) first.get("musicId")).startsWith("local:media:");
            assertThat((Integer) first.get("amount")).isEqualTo(6);

            assertThat(second.get("title")).isEqualTo("Song Two");
            assertThat(second.get("cover")).isEqualTo("https://example.com/cover.jpg");
            assertThat((String) second.get("musicId")).startsWith("local:media:");
            assertThat((Integer) second.get("amount")).isEqualTo(2);
            assertThat(second.get("playId")).isNotEqualTo(first.get("playId"));

            var noArtist = new PlaybackSnapshot("Random Video", "", "",
                    null, null, "chrome.exe", 0, 60_000, true, 1.0, false, "off", false,
                    0, 0, 0, 0.5, new double[0], Instant.now(), MusicCapabilities.unavailable());
            assertThat(ProfileReporter.trackRejectionReason(noArtist)).isEqualTo("missing_artist");
        } finally {
            ProfileReporter.resetForTest();
        }
    }

    @Test
    void webPresetAndSeenHistoryPersistAcrossJsonRoundTrip() {
        UUID owner = UUID.randomUUID();
        UUID code = UUID.randomUUID();
        String seenId = UUID.randomUUID().toString();
        ClientPreferences preferences = new ClientPreferences();
        preferences.setWebPreset(owner, "Ondas Coloridinhas", "scene.mode = \"3d\"", code);
        preferences.markWebPresetSeen(owner, seenId);

        ClientPreferences reopened = ProtocolCodec.read(ProtocolCodec.write(preferences), ClientPreferences.class);
        assertThat(reopened.webPresetOwner()).isEqualTo(owner.toString());
        assertThat(reopened.webPresetName()).isEqualTo("Ondas Coloridinhas");
        assertThat(reopened.webPresetScript()).isEqualTo("scene.mode = \"3d\"");
        assertThat(reopened.webPresetCode()).isEqualTo(code);
        assertThat(reopened.seenWebPreset(owner)).isEqualTo(seenId);

        reopened.clearWebPreset();
        ClientPreferences cleared = ProtocolCodec.read(ProtocolCodec.write(reopened), ClientPreferences.class);
        assertThat(cleared.webPresetOwner()).isNull();
        assertThat(cleared.webPresetName()).isNull();
        assertThat(cleared.webPresetScript()).isNull();
        assertThat(cleared.webPresetCode()).isNull();
        assertThat(cleared.seenWebPreset(owner)).isEqualTo(seenId);
    }
}
