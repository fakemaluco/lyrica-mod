package dev.relaylyrics.client;

import dev.relaylyrics.protocol.ProtocolCodec;
import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class WorldLyricsSungPreferencesTest {
    @Test void enabledByDefaultIncludingOldConfigsAndExplicitOptOutSurvivesSaving() throws Exception {
        assertThat(new ClientPreferences().isWorldLyricsSungOnly()).isTrue();
        var prefs = ClientPreferences.decode("{}".getBytes(StandardCharsets.UTF_8));
        assertThat(prefs.isWorldLyricsSungOnly()).isTrue();
        prefs.setWorldLyricsSungOnly(false);
        var restored = ClientPreferences.decode(ProtocolCodec.mapper().writeValueAsBytes(prefs));
        assertThat(restored.isWorldLyricsSungOnly()).isFalse();
    }

    @Test void worldToggleAndRestoreUpdateThePersistentPreference() {
        var prefs = new ClientPreferences();
        prefs.setWorldLyrics(true);
        var catalog = new LyricsSettingsCatalog(prefs, new LyricsSettingsCatalog.Actions() {
            public void run(String action) { }
            public String status(String name) { return ""; }
        });
        var entry = catalog.entries(LyricsSettingsCatalog.Category.WORLD).stream()
                .filter(e -> e.key.equals(LyricsSettingsCatalog.PREFIX + "world_sung_only"))
                .findFirst().orElseThrow();
        entry.activate.run();
        assertThat(prefs.isWorldLyricsSungOnly()).isFalse();
        catalog.restore("world_experience");
        assertThat(prefs.isWorldLyricsSungOnly()).isTrue();
    }
}
