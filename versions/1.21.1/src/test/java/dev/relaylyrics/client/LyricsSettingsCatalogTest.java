package dev.relaylyrics.client;

import dev.relaylyrics.client.LyricsSettingsCatalog.Category;
import dev.relaylyrics.client.music.WorldLyricsDirector;
import dev.relaylyrics.protocol.ProtocolCodec;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

class LyricsSettingsCatalogTest {
    @Test void migratesTheRetiredMusicSourceWithoutResettingPreferences() throws Exception {
        var preferences = ClientPreferences.decode("""
                {"musicSource":"SPICETIFY_BRIDGE","spotifyClientId":"keep-me","lyricsX":133}
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThat(preferences.getMusicSource()).isEqualTo(MusicSource.AUTOMATIC);
        assertThat(preferences.getSpotifyClientId()).isEqualTo("keep-me");
        assertThat(preferences.getLyricsX()).isEqualTo(133);
    }
    @Test void stableControlsCanRefreshCapturedPriorityAndCardsKeepSemanticIdentity() {
        var p = new ClientPreferences(); var c = catalog(p);
        c.expand("source_priority");
        var old = c.entries(Category.SOURCES).stream().filter(e -> e.key.endsWith("sources.priority.lrclib")).findFirst().orElseThrow();
        old.select.accept(0);
        var fresh = c.entries(Category.SOURCES).stream().filter(e -> e.key.equals(old.key)).findFirst().orElseThrow();
        old.refreshFrom(fresh); assertThat(old.value.get()).isEqualTo("#1");
        var popup = c.entries(Category.POPUP);
        assertThat(popup.stream().filter(e -> java.util.Set.of("visual_style","font","scale","alignment").contains(e.key.substring(LyricsSettingsCatalog.PREFIX.length()))))
                .allMatch(e -> e.section.equals("style"));
        assertThat(popup.stream().filter(e -> e.key.endsWith("lyrics_delay")))
                .allMatch(e -> !e.section.equals("style"));
        for (var category : c.categories()) {
            var entries = c.searchEntries(category);
            assertThat(entries.stream().map(e -> e.section+"|"+e.key).distinct().count()).isEqualTo((long) entries.size());
        }
    }
    @Test void searchingFoldedSectionsPreservesNavigationAndPreferences() throws Exception {
        var p = new ClientPreferences(); var c = catalog(p);
        var before = keys(c, Category.POPUP);
        String preferences = ProtocolCodec.mapper().writeValueAsString(p);
        assertThat(c.searchEntries(Category.POPUP)).anyMatch(e -> e.key.endsWith("motion.canvas"));
        assertThat(c.searchEntries(Category.POPUP)).anyMatch(e -> e.key.endsWith(".glow"));
        assertThat(keys(c, Category.POPUP)).isEqualTo(before);
        assertThat(c.expanded("motion_artwork")).isFalse();
        assertThat(c.expanded("effects")).isFalse();
        assertThat(ProtocolCodec.mapper().writeValueAsString(p)).isEqualTo(preferences);
    }
    private static LyricsSettingsCatalog catalog(ClientPreferences p) {
        return new LyricsSettingsCatalog(p, new LyricsSettingsCatalog.Actions() {
            public void run(String action) { }
            public String status(String name) { return name; }
        });
    }
    @Test void dimensionSlidersEditTheActiveMediaProfileWithoutChangingTheNormalPopup() {
        var p = new ClientPreferences();
        var c = new LyricsSettingsCatalog(p, new LyricsSettingsCatalog.Actions() {
            public void run(String action) { }
            public String status(String name) { return name; }
            public boolean videoPopupProfile() { return true; }
        });
        c.expand("interaction");
        var entries = c.entries(Category.POPUP);
        entries.stream().filter(e -> e.key.equals(LyricsSettingsCatalog.PREFIX + "width")).findFirst().orElseThrow().setNumber.accept(300);
        entries.stream().filter(e -> e.key.equals(LyricsSettingsCatalog.PREFIX + "height")).findFirst().orElseThrow().setNumber.accept(280);
        assertThat(p.getPopupWidth(dev.relaylyrics.client.music.PopupSizeProfile.CANVAS_WITH_LYRICS)).isEqualTo(300);
        assertThat(p.getPopupHeight(dev.relaylyrics.client.music.PopupSizeProfile.CANVAS_WITH_LYRICS)).isEqualTo(280);
        assertThat(p.getLyricsWidth()).isEqualTo(210);
        assertThat(p.getLyricsHeight()).isEqualTo(130);
    }
    private static List<String> keys(LyricsSettingsCatalog catalog, Category category) {
        return catalog.entries(category).stream().map(e -> e.key.substring(LyricsSettingsCatalog.PREFIX.length())).toList();
    }
    @Test void organizedCustomCategoryAndSmallMainPagesWithOptionalWorld() {
        var p = new ClientPreferences(); var c = catalog(p);
        assertThat(c.categories()).containsExactly(Category.POPUP, Category.ISLAND, Category.WORLD, Category.COMMUNITY, Category.CONNECTION,
                Category.SOURCES, Category.EXPERIMENTS, Category.ADVANCED);
        p.setWorldLyrics(true);
        assertThat(c.categories()).containsExactly(Category.POPUP, Category.ISLAND, Category.WORLD, Category.COMMUNITY, Category.CONNECTION,
                Category.SOURCES, Category.EXPERIMENTS, Category.ADVANCED);
        assertThat(keys(c, Category.ADVANCED)).doesNotContain("world_lyrics");
        assertThat(keys(c, Category.WORLD)).contains("world_lyrics", "world_style", "world_reveal", "world_presentation_intensity", "world_cinematic", "world_reposition")
                .doesNotContain("world_direction", "group.world_gemini");
        assertThat(keys(c, Category.POPUP)).doesNotContain("world_lyrics").contains("lyrics_delay", "lyrics_delay_reset");
    }
    @Test void worldOutlineRevealsItsColorPickerWhenEnabled() {
        var p = new ClientPreferences();
        p.setWorldLyrics(true);
        var c = catalog(p);
        c.expand("world");
        assertThat(keys(c, Category.WORLD)).contains("world_outline").doesNotContain("world_outline_color");
        p.setWorldLyricsOutline(true);
        assertThat(keys(c, Category.WORLD)).contains("world_position", "world_animation_speed", "world_outline_color", "world_restore");
        assertThat(keys(c, Category.POPUP)).doesNotContain("group.world", "world_position", "world_animation_speed", "world_outline_color");
    }

    @Test void jiAfkOptInRevealsTabAndCanBeReset() throws Exception {
        var p = ClientPreferences.decode("{}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThat(p.isJiAfkSettings()).isFalse();

        var c = catalog(p);
        assertThat(c.entries(Category.EXPERIMENTS).stream()
                .noneMatch(e -> e.key.equals(LyricsSettingsCatalog.PREFIX + "ji_afk.enabled"))).isTrue();
        p.setJiAfkSettings(true);
        assertThat(c.categories()).doesNotContain(Category.JI_AFK);
        var restored = ClientPreferences.decode(ProtocolCodec.mapper().writeValueAsBytes(p));
        assertThat(restored.isJiAfkSettings()).isTrue();

        catalog(restored).restore("all");
        assertThat(restored.isJiAfkSettings()).isFalse();
    }

    @Test void systemRhythmAndCaptureConsentDefaultEnabledAndSurviveSourceSwitch() {
        var p = new ClientPreferences();
        var c = catalog(p);
        assertThat(p.getRhythmSource()).isEqualTo(ClientPreferences.RhythmSource.SYSTEM);
        assertThat(p.isRhythmCaptureAllowed()).isTrue();
        assertThat(keys(c, Category.JI_AFK)).contains("rhythm.source", "rhythm.consent", "rhythm.status");
        p.setRhythmSource(ClientPreferences.RhythmSource.MAPS);
        assertThat(p.getRhythmSource()).isEqualTo(ClientPreferences.RhythmSource.SYSTEM);
        p.setRhythmSource(ClientPreferences.RhythmSource.ISOLATED);
        assertThat(p.isRhythmCaptureAllowed()).isTrue();
        p.setRhythmSource(ClientPreferences.RhythmSource.SYSTEM);
        assertThat(p.isRhythmCaptureAllowed()).isTrue();
    }

    @Test void jiAfkTypographyPersistsAndOffersOpacityForBrat() throws Exception {
        var preferences = ClientPreferences.decode("{}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var catalog = catalog(preferences);
        catalog.expand("ji_afk_visual");
        assertThat(preferences.getJiAfkTypography()).isEqualTo(ClientPreferences.JiAfkTypography.BRAT);
        assertThat(keys(catalog, Category.JI_AFK)).contains("ji_afk.typography", "ji_afk.opacity");

        var option = catalog.entries(Category.JI_AFK).stream()
                .filter(entry -> entry.key.endsWith("ji_afk.typography")).findFirst().orElseThrow();
        option.select.accept(ClientPreferences.JiAfkTypography.BRUTALIST.ordinal());
        assertThat(keys(catalog, Category.JI_AFK)).doesNotContain("ji_afk.opacity");
        var saved = ClientPreferences.decode(ProtocolCodec.mapper().writeValueAsBytes(preferences));
        assertThat(saved.getJiAfkTypography()).isEqualTo(ClientPreferences.JiAfkTypography.BRUTALIST);
    }

    @Test void openingEveryCategoryDoesNotMigrateOrOverwriteCustomValues() throws Exception {
        var p = ClientPreferences.decode("""
                {"worldLyricsPositionVersion":5,"worldLyrics":true,"worldLyricsAutomatic":false,"worldLyricsPreset":"MURAL",
                 "lyricsShadowDistance":3,"lyricsShadowOpacity":18,"lyricsGlowIntensity":"STRONG","lyricsTextScale":1.35,
                 "musicSource":"WINDOWS_MEDIA","spotifyClientId":"keep-client","googleFontFamily":"Inter"}
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String before = ProtocolCodec.mapper().writeValueAsString(p);
        var c = catalog(p);
        for (var category : c.categories()) c.entries(category);
        for (String group : List.of("effects", "background", "world", "experimental", "performance", "interaction", "connection_details")) c.expand(group);
        for (var category : c.categories()) c.entries(category);
        assertThat(LyricsSettingsPresets.effects(p)).isEqualTo(LyricsSettingsPresets.Effects.CUSTOM);
        assertThat(ProtocolCodec.mapper().writeValueAsString(p)).isEqualTo(before);
    }
    @Test void presetsTouchOnlyDocumentedEffectFields() {
        var p = new ClientPreferences();
        p.setGoogleFontFamily("Inter"); p.setLyricsTextScale(1.3); p.setLyricsAnimations(false);
        p.setLyricsAnimationFrameRate(30); p.setLyricsAlignment(LyricsTextAlignment.CENTER);
        p.setLyricsX(123); p.setLyricsY(87); p.setMusicSource(MusicSource.YOUTUBE_MUSIC); p.setLyricsTranslation(false);
        for (var preset : List.of(LyricsSettingsPresets.Effects.NONE, LyricsSettingsPresets.Effects.SOFT, LyricsSettingsPresets.Effects.SPICY)) {
            LyricsSettingsPresets.applyEffects(p, preset);
            assertThat(LyricsSettingsPresets.effects(p)).isEqualTo(preset);
            assertThat(p.isLyricsAnimations()).isFalse(); assertThat(p.getLyricsAnimationFrameRate()).isEqualTo(30);
            assertThat(p.getGoogleFontFamily()).isEqualTo("Inter"); assertThat(p.getLyricsTextScale()).isEqualTo(1.3);
            assertThat(p.getLyricsAlignment()).isEqualTo(LyricsTextAlignment.CENTER);
            assertThat(p.getLyricsX()).isEqualTo(123); assertThat(p.getLyricsY()).isEqualTo(87);
            assertThat(p.getMusicSource()).isEqualTo(MusicSource.AUTOMATIC); assertThat(p.isLyricsTranslation()).isFalse();
        }
    }
    @Test void allAdditionalAndInventoryCombinationsRoundTrip() throws Exception {
        for (int value = 0; value < 4; value++) {
            var p = new ClientPreferences();
            LyricsSettingsPresets.setAdditionalText(p, value); LyricsSettingsPresets.setInventoryContent(p, value);
            var restored = ProtocolCodec.mapper().readValue(ProtocolCodec.mapper().writeValueAsBytes(p), ClientPreferences.class);
            assertThat(LyricsSettingsPresets.additionalText(restored)).isEqualTo(value);
            assertThat(LyricsSettingsPresets.inventoryContent(restored)).isEqualTo(value);
        }
    }
    @Test void disablingEffectsHidesControlsAndKeepsTheirValues() {
        var p = new ClientPreferences(); var c = catalog(p);
        c.expand("effects"); c.expand("background"); c.expand("world");
        p.setLyricsShadowDistance(3); p.setWorldLyrics(false); p.setWorldLyricsAutomatic(false);
        p.setWorldLyricsPreset(WorldLyricsDirector.Preset.MONOLITH);
        p.setLyricsTextShadow(false); LyricsSettingsPresets.applyBackground(p, LyricsSettingsPresets.Background.SIMPLE);
        assertThat(keys(c, Category.POPUP)).doesNotContain("shadow_distance", "reactive_hue_amount", "world_depth");
        assertThat(keys(c, Category.WORLD)).doesNotContain("world_depth");
        p.setLyricsTextShadow(true); LyricsSettingsPresets.applyBackground(p, LyricsSettingsPresets.Background.REACTIVE); p.setWorldLyrics(true);
        assertThat(keys(c, Category.POPUP)).contains("shadow_distance").doesNotContain("reactive_hue_amount", "world_depth");
        assertThat(keys(c, Category.WORLD)).contains("world_depth");
        assertThat(p.getLyricsShadowDistance()).isEqualTo(3);
        p.setWorldLyricsAutomatic(true); assertThat(keys(c, Category.WORLD)).doesNotContain("world_preset");
        p.setWorldLyricsAutomatic(false); assertThat(keys(c, Category.WORLD)).contains("world_style").doesNotContain("world_preset");
        assertThat(p.getWorldLyricsPreset()).isEqualTo(WorldLyricsDirector.Preset.MONOLITH);
    }
    @Test void manualConnectionMethodsStaySelectableAndRecognized() {
        var p = new ClientPreferences(); var c = catalog(p);
        var available = List.of(MusicSource.AUTOMATIC, MusicSource.WINDOWS_MEDIA, MusicSource.SPOTIFY_ACCOUNT);
        for (var source : available) {
            p.setMusicSource(source);
            var entry = c.entries(Category.CONNECTION).get(0);
            assertThat(entry.value.get()).isEqualTo("@config.relaylyrics.music_source." + source.name().toLowerCase(java.util.Locale.ROOT));
            assertThat(entry.options).hasSize(available.size()).noneMatch(label -> label.endsWith(".youtube_music"));
            c.expand("connection_details");
            var methods = c.entries(Category.CONNECTION).stream().filter(e -> e.key.endsWith(".music_source")).findFirst().orElseThrow();
            assertThat(methods.options).hasSize(available.size()).noneMatch(label -> label.endsWith(".youtube_music"));
        }
    }
    @Test void choosingSourcePriorityMovesTheOriginWithoutDisablingProviders() {
        var p = new ClientPreferences(); var c = catalog(p);
        var enabled = p.getLyricsSources();
        c.expand("source_priority");
        var entry = c.entries(Category.SOURCES).stream().filter(e -> e.key.endsWith("sources.priority.lrclib")).findFirst().orElseThrow();
        entry.select.accept(0);
        assertThat(p.getLyricsSourceOrder()).startsWith("lrclib", "spicy_community");
        assertThat(p.getLyricsSources()).isEqualTo(enabled);
        assertThat(c.entries(Category.SOURCES).stream().filter(e -> e.key.endsWith("sources.priority.lrclib")).findFirst().orElseThrow().value.get()).isEqualTo("#1");
    }
    @Test void detailedSettingsStayInCustomizeAndNoPreviewActionsRemain() {
        var p = new ClientPreferences(); var c = catalog(p);
        for (String group : List.of("languages", "translation_provider", "updates", "support", "effects", "background", "world", "typography", "interaction")) c.expand(group);
        p.setWorldLyrics(true);
        assertThat(keys(c, Category.POPUP)).contains("font", "weight", "scale", "translation", "romanization", "glow", "shadow", "width", "height", "dynamic", "reactive")
                .doesNotContain("world_depth");
        assertThat(keys(c, Category.WORLD)).contains("world_depth", "font");
        assertThat(keys(c, Category.ADVANCED)).doesNotContain("shadow", "glow", "world_depth", "font", "width");
        for (var category : c.categories()) assertThat(keys(c, category)).noneMatch(key -> key.contains("preview"));
    }
    @Test void restoresRespectScopeAndRetainCredentialsAndMusicSource() {
        var p = new ClientPreferences(); var c = catalog(p);
        p.setWorldLyricsQuality(WorldLyricsDirector.Quality.HIGH); p.setWorldLyricsMaximumDistance(230); p.setWorldLyricsAnimationSpeed(1.7);
        c.restore("world_volume");
        assertThat(p.getWorldLyricsQuality()).isEqualTo(WorldLyricsDirector.Quality.HIGH);
        assertThat(p.getWorldLyricsMaximumDistance()).isEqualTo(230); assertThat(p.getWorldLyricsAnimationSpeed()).isEqualTo(1.7);
        p.setMusicSource(MusicSource.SPOTIFY_ACCOUNT); p.setSpotifyClientId("keep-me"); p.setLyricsX(133);
        c.restore("appearance"); assertThat(p.getLyricsX()).isEqualTo(133);
        c.restore("all");
        assertThat(p.getSpotifyClientId()).isEqualTo("keep-me"); assertThat(p.getMusicSource()).isEqualTo(MusicSource.SPOTIFY_ACCOUNT);
        assertThat(p.getLyricsX()).isEqualTo(24); assertThat(p.isWorldLyrics()).isTrue();
    }
    @Test void restoringDistanceWorksEvenWhenPreviousMaximumWasBelowDefaultMinimum() {
        var p = new ClientPreferences(); var c = catalog(p);
        p.setWorldLyricsMinimumDistance(3); p.setWorldLyricsMaximumDistance(3);
        c.restore("world_position");
        assertThat(p.getWorldLyricsMinimumDistance()).isEqualTo(8);
        assertThat(p.getWorldLyricsMaximumDistance()).isEqualTo(192);
    }
    @Test void allCatalogLabelsAndChoicesExistInBothLanguages() throws Exception {
        for (String language : List.of("en_us", "pt_br")) {
            try (var stream = getClass().getResourceAsStream("/assets/relaylyrics/lang/" + language + ".json")) {
                var translations = ProtocolCodec.mapper().readTree(stream);
                var p = new ClientPreferences(); var c = catalog(p);
                p.setWorldLyrics(true); LyricsSettingsPresets.applyBackground(p, LyricsSettingsPresets.Background.REACTIVE);
                for (String group : List.of("languages", "translation_provider", "updates", "support", "effects", "background", "world", "typography", "experimental", "performance", "interaction", "connection_details", "motion_artwork", "source_priority", "world_gemini")) c.expand(group);
                for (String provider : List.of("Google", "DeepL", "Gemini", "OpenAi")) {
                    p.setTranslationProvider(provider);
                for (boolean automatic : List.of(true, false)) {
                    p.setWorldLyricsAutomatic(automatic);
                    for (var category : c.categories()) for (var entry : c.entries(category)) {
                        assertThat(translations.has(entry.key)).as(language + ": " + entry.key).isTrue();
                        if (entry.kind == LyricsSettingsCatalog.Kind.TEXT) assertThat(translations.has(entry.key + ".placeholder")).as(entry.key + ".placeholder").isTrue();
                        for (String option : entry.options) if (option.startsWith("@config."))
                            assertThat(translations.has(option.substring(1))).as(language + ": " + option).isTrue();
                    }
                }
            }
        }
    }
    }
    @Test void islandOptionsShareOneAppearanceGroupAndRestoreTheirDefaults() {
        var p=new ClientPreferences();var c=catalog(p);
        var entries=c.entries(Category.ISLAND);
        assertThat(entries).anyMatch(e -> e.key.endsWith("island.kawarp")).anyMatch(e -> e.key.endsWith("island.video"));
        p.setIslandKawarpBackground(false);p.setIslandVideoCover(false);p.setJadeIsland(false);c.restore("appearance");
        assertThat(p.isIslandKawarpBackground()).isTrue();assertThat(p.isIslandVideoCover()).isTrue();
        assertThat(p.isJadeIsland()).isTrue();
    }
}
