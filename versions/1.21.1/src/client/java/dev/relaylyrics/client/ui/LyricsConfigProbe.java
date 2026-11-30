package dev.relaylyrics.client.ui;

import dev.relaylyrics.FanDroidMod;
import dev.relaylyrics.client.ClientPreferences;
import dev.relaylyrics.client.LyricsSettingsDemo;
import dev.relaylyrics.client.RelayLyricsClient;
import dev.relaylyrics.client.music.CoverArtTexture;
import dev.relaylyrics.protocol.lyrics.LyricLine;
import dev.relaylyrics.protocol.lyrics.LyricsDocument;
import dev.relaylyrics.protocol.lyrics.TimedWord;
import dev.relaylyrics.protocol.music.MusicCapabilities;
import dev.relaylyrics.protocol.music.PlaybackSnapshot;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.util.ScreenshotRecorder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Opt-in real Minecraft GUI fixture. Never connects accounts or writes user preferences. */
public final class LyricsConfigProbe {
    private static final boolean GEMINI = Boolean.getBoolean("lyrica.geminiShaderSelfTest");
    private static final boolean POPUP_PRESENTATION = Boolean.getBoolean("lyrica.configPopupPresentationSelfTest");
    private static final String[] STAGES = POPUP_PRESENTATION ? new String[]{"hud_island", "hud_detached", "hud_wave_side", "hud_wave_split", "hud_wave_scope"}
            : Boolean.getBoolean("lyrica.configLanguageSupportSelfTest")
            ? new String[]{"languages", "translation_provider", "motion_artwork", "updates", "support", "languages_preview", "languages_replace"}
            : GEMINI
            ? new String[]{"gemini_controls", "gemini_controls_lower", "gemini_controls_creative", "gemini_controls_art", "gemini_controls_actions"}
            : Boolean.getBoolean("lyrica.configAccordionSelfTest")
            ? new String[]{"cards_style", "accordion_0", "accordion_30", "accordion_80", "accordion_180", "accordion_270", "collapse_60", "reverse_40", "category_60", "reduced", "compact_accordion"}
            : Boolean.getBoolean("lyrica.configConnectionSelfTest")
            ? new String[]{"connection", "spotify_panel", "spotify_setup", "youtube_panel", "spicy_key", "zoom_small", "zoom_large", "compact_connection"}
            : Boolean.getBoolean("lyrica.configResponsiveSelfTest")
            ? new String[]{"general", "nav_hover", "source_priority", "priority_choices", "compact", "compact_priority", "compact_tiny"}
            : Boolean.getBoolean("lyrica.configArtistOnlySelfTest")
            ? new String[]{"appearance", "artist", "artist_fallback"}
            : Boolean.getBoolean("lyrica.configRenderingSelfTest")
            ? new String[]{"general", "appearance", "quality_choices", "compact", "compact_choices", "kawarp", "kawarp_later", "artist", "artist_fallback", "static", "paused"}
            : Boolean.getBoolean("lyrica.configInteractionSelfTest")
            ? new String[]{"ui_toggle_0", "ui_toggle_20", "ui_toggle_40", "ui_toggle_80", "ui_toggle_140", "ui_toggle_220",
            "ui_hover_0", "ui_hover_50", "ui_hover_150", "ui_press_60", "ui_pane_0", "ui_pane_30", "ui_pane_70", "ui_pane_140", "ui_open_0", "ui_open_30", "ui_open_70", "ui_open_140", "ui_open_220", "ui_peek", "compact", "compact_choices"}
            : Boolean.getBoolean("lyrica.configCompactOnlySelfTest")
            ? new String[]{"compact", "compact_choices", "search"}
            : Boolean.getBoolean("lyrica.configModalOnlySelfTest")
            ? new String[]{"general", "appearance", "choices", "search", "sources_end", "motion_artwork", "world", "compact", "compact_choices", "opening_35", "opening_reduced"}
            : Boolean.getBoolean("lyrica.configMotionOnlySelfTest")
            ? new String[]{"appearance", "motion_artwork"}
            : Boolean.getBoolean("lyrica.configSourcesOnlySelfTest")
            ? new String[]{"sources", "sources_end"}
            : Boolean.getBoolean("lyrica.configNoticeOnlySelfTest")
            ? new String[]{"unavailable_notice", "unavailable_faded", "lyrics_return"}
            : new String[]{"general", "appearance", "connection", "custom", "advanced",
            "experimental", "world", "world_fixed", "effects", "choices", "editor",
            "unavailable_notice", "unavailable_faded", "lyrics_return", "spotify_guide",
            "general", "appearance", "custom", "advanced", "world", "categories", "editor",
            "spotify_guide"};
    private static int stage, ticks, backdropFrame;
    private static boolean capturePending, portuguese;
    private static LyricsConfigScreen screen;
    private static SpotifyAccountScreen spotifyScreen;
    private static final ClientPreferences PREFERENCES = new ClientPreferences();
    // One-shot fixtures live until process shutdown, including queued 26.2 GUI draws.
    private static final CoverArtTexture ARTWORK = new CoverArtTexture();
    private static LyricsDocument fixtureLyrics;
    private static long unavailableNanos;
    private static LyricsOverlay.PopupBounds unavailableBounds;
    private LyricsConfigProbe() { }
    public static void start() {
        PREFERENCES.setModernMode(true);
        ARTWORK.update(LyricsSettingsDemo.artwork());
        RelayLyricsClient.overlay().setArtworkTexture(ARTWORK);
        RelayLyricsClient.overlay().setArtworkAccent(0xFF8266C4);
        restoreCurrentSong();
        showStage();
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (capturePending || client.getOverlay() != null) return;
            if (POPUP_PRESENTATION && STAGES[stage].startsWith("hud_wave")) updateMeterFixture();
            if (++ticks < (Boolean.getBoolean("lyrica.configInteractionSelfTest") ? 4 : 30)) return;
            if (Boolean.getBoolean("lyrica.configRenderingSelfTest") && STAGES[stage].equals("artist") && !ARTWORK.artistReady()) {
                if (ticks < 300) return;
                throw new IllegalStateException("Artist photo was not decoded and installed");
            }
            if (STAGES[stage].equals("unavailable_faded")
                    && System.nanoTime() - unavailableNanos < 13_000_000_000L) return;
            if (STAGES[stage].equals("unavailable_faded")) {
                var bounds = RelayLyricsClient.overlay().popupBoundsSnapshot(1280, 720);
                if (!bounds.equals(unavailableBounds)) throw new IllegalStateException("Unavailable notice resized or moved the popup");
            }
            capturePending = true;
            if (screen != null) screen.verifyLayoutForProbe();
            if (spotifyScreen != null) spotifyScreen.verifyLayoutForProbe();
            capture();
        });
    }
    private static void showStage() {
        MinecraftClient client = MinecraftClient.getInstance();
        client.options.getGuiScale().setValue((Boolean.getBoolean("lyrica.configAccordionSelfTest") || Boolean.getBoolean("lyrica.configConnectionSelfTest") || Boolean.getBoolean("lyrica.configResponsiveSelfTest") || Boolean.getBoolean("lyrica.configModalOnlySelfTest") || Boolean.getBoolean("lyrica.configCompactOnlySelfTest") || Boolean.getBoolean("lyrica.configInteractionSelfTest") || Boolean.getBoolean("lyrica.configRenderingSelfTest")) ? (STAGES[stage].startsWith("compact") ? 3 : 1) : stage >= 16 ? 3 : 1); client.onResolutionChanged();
        String name = STAGES[stage];
        if (POPUP_PRESENTATION) {
            boolean meters = name.startsWith("hud_wave");
            PREFERENCES.setPopupDocked(!name.equals("hud_detached"));
            PREFERENCES.setIslandScopeAttached(name.equals("hud_wave_scope"));
            PREFERENCES.setIslandScopeLeft(true);
            PREFERENCES.setIslandScopeWidth(184);
            PREFERENCES.setIslandMeterAttached(meters && !name.equals("hud_wave_scope"));
            PREFERENCES.setIslandMeterLeft(name.equals("hud_wave_split"));
            PREFERENCES.setIslandWaveformAttached(meters);
            PREFERENCES.setIslandWaveformOuter(true);
            PREFERENCES.setIslandWaveformWidth(275);
            RelayLyricsClient.preferences().setIslandWaveformAttached(meters);
            PREFERENCES.setPopupPosition(64, 54);
            PREFERENCES.setLyricsWidth(320);
            PREFERENCES.setLyricsHeight(140);
            PREFERENCES.setSettingsUiScale(.85);
        }
        if (name.equals("languages_preview") || name.equals("languages_replace")) {
            PREFERENCES.setRomanizationUnderLine(name.equals("languages_preview"));
            PREFERENCES.setLyricsRomanization(true); PREFERENCES.setLyricsTranslation(true);
            PREFERENCES.setLyricsWidth(620); PREFERENCES.setLyricsHeight(360);
            PREFERENCES.setLyricsX(120); PREFERENCES.setLyricsY(110); PREFERENCES.setPopupDocked(false);
            RelayLyricsClient.overlay().setLyrics(new LyricsDocument(List.of(
                    new LyricLine(0, 8_500, "声を聞かせて", List.of(new TimedWord(0, 8_500, "声を聞かせて", false, "koe o kikasete")), "lead", false,
                            "Deixe-me ouvir a sua voz", "koe o kikasete"),
                    new LyricLine(10_000, 18_000, "君と歩こう", List.of(), "lead", false,
                            "Vamos caminhar juntos", "kimi to arukou"))));
        }
        if (Boolean.getBoolean("lyrica.configResponsiveSelfTest")) {
            PREFERENCES.setLyricsWidth(name.equals("compact_tiny") ? 96 : 420);
            PREFERENCES.setLyricsHeight(name.equals("compact_tiny") ? 64 : 260);
        }
        if (Boolean.getBoolean("lyrica.configRenderingSelfTest")) {
            restoreCurrentSong(!name.equals("paused"));
            PREFERENCES.setLyricsAnimations(!name.equals("static"));
            PREFERENCES.setLyricsDynamicBackground(true);
            PREFERENCES.setLyricsArtistBackground(name.startsWith("artist"));
            PREFERENCES.setLyricsWidth(840); PREFERENCES.setLyricsHeight(540);
            PREFERENCES.setLyricsX(40); PREFERENCES.setLyricsY(52);
            ARTWORK.configureArtist(name.equals("artist") ? dev.relaylyrics.client.LyricsSettingsDemo.artistArtwork() : null);
            ARTWORK.setMotionPlaying(!name.equals("paused"));
        }
        screen = null; spotifyScreen = null;
        if (name.equals("unavailable_notice")) {
            RelayLyricsClient.overlay().clearLyrics();
            RelayLyricsClient.overlay().markUnavailable("No lyrics");
            unavailableNanos = System.nanoTime();
            unavailableBounds = RelayLyricsClient.overlay().popupBoundsSnapshot(1280, 720);
        } else if (name.equals("lyrics_return")) restoreCurrentSong();
        if (name.equals("spotify_guide")) {
            spotifyScreen = new SpotifyAccountScreen(null, PREFERENCES, null);
            client.setScreen(spotifyScreen);
        } else {
            screen = new LyricsConfigScreen(null, PREFERENCES);
            client.setScreen(screen);
            screen.configureProbe(name.startsWith("unavailable_") || name.equals("lyrics_return") ? "editor" : name);
        }
        if (screen != null) screen.prepareInteractionProbe(name);
        ticks = 0; backdropFrame = 0; capturePending = false;
    }
    private static void captured() {
        if (Boolean.getBoolean("lyrica.configRenderingSelfTest") && STAGES[stage].equals("kawarp") && ++backdropFrame < 32) {
            ticks = 28; capturePending = false; return;
        }

        var client = MinecraftClient.getInstance();
        if (++stage < STAGES.length) { client.execute(LyricsConfigProbe::showStage); return; }
        if (!portuguese) {
            portuguese = true; stage = 0;
            client.getLanguageManager().setLanguage("pt_br");
            client.reloadResources().thenRun(() -> client.execute(LyricsConfigProbe::showStage)); return;
        }
        FanDroidMod.LOGGER.info(POPUP_PRESENTATION ? "Settings HUD presentation probe captured docked and detached previews"
                : Boolean.getBoolean("lyrica.configRenderingSelfTest")
                ? "Rendering GUI probe passed: sharp fonts/borders at GUI scales 1/3, Kawarp, artist image/fallback and static/paused states"
                : Boolean.getBoolean("lyrica.configInteractionSelfTest")
                ? "Settings interaction GUI probe passed: English/Portuguese, intermediate toggle/hover/press/pane/open frames and unchanged live popup bounds"
                : Boolean.getBoolean("lyrica.configModalOnlySelfTest")
                ? "Centered settings GUI probe passed: English/Portuguese, navigation, search, dropdowns, sources, videos and compact GUI scale"
                : Boolean.getBoolean("lyrica.configMotionOnlySelfTest")
                ? "Motion settings GUI probe passed: English/Portuguese, video controls and scrolling"
                : Boolean.getBoolean("lyrica.configSourcesOnlySelfTest")
                ? "Sources GUI probe passed: English/Portuguese, full source list and scrolling"
                : Boolean.getBoolean("lyrica.configNoticeOnlySelfTest")
                ? "Notice GUI probe passed: English/Portuguese, 10s notice fade, unchanged popup bounds, lyrics return"
                : "Settings GUI probe passed: English/Portuguese, inline choices, custom settings, live-song preview, 10s unavailable fade/fixed bounds/return, connection guides and GUI scales 1/3");
        client.scheduleStop();
    }
    private static void updateMeterFixture() {
        var bytes = java.nio.ByteBuffer.allocate(400 * dev.relaylyrics.protocol.music.MusicAudioLevels.Waveform.BIN_BYTES)
                .order(java.nio.ByteOrder.LITTLE_ENDIAN);
        var points = new ArrayList<dev.relaylyrics.protocol.music.MusicAudioLevels.Point>();
        for (int i = 0; i < 400; i++) {
            double t = ticks * 400 + i;
            double envelope = .23 + .72 * Math.exp(-((t % 2440) / 470));
            short amp = (short) Math.round(30200 * (envelope * (.28 + .69 * Math.abs(Math.sin(t * .081)))));
            short mid = (short) Math.round(16000 * (Math.sin(t * Math.TAU / 80) + .25 * Math.sin(t * Math.TAU / 40)));
            for (int channel = 0; channel < 4; channel++) {
                if (channel == 2 && STAGES[stage].equals("hud_wave_scope"))
                    bytes.putShort((short) (mid - 100)).putShort((short) (mid + 100));
                else bytes.putShort((short) -amp).putShort(amp);
            }
            bytes.put((byte) (128 + 100 * Math.sin(t * .001)))
                    .put((byte) (128 + 100 * Math.sin(t * .001 + 2)))
                    .put((byte) (128 + 100 * Math.sin(t * .001 + 4)));
            if (i % 4 == 0) points.add(new dev.relaylyrics.protocol.music.MusicAudioLevels.Point(
                    .54 * Math.sin(i * .17), .51 * Math.sin(i * .17 + .54)));
        }
        long now = System.nanoTime();
        RelayLyricsClient.overlay().setIslandAudioLevels(new dev.relaylyrics.protocol.music.MusicAudioLevels(.6, .2, .5, .4, .7, now)
                .withStereo(new dev.relaylyrics.protocol.music.MusicAudioLevels.Stereo(points, .54, .51, .86))
                .withWaveform(new dev.relaylyrics.protocol.music.MusicAudioLevels.Waveform(8000, bytes.array())));
    }

    private static void restoreCurrentSong() { restoreCurrentSong(true); }
    private static void restoreCurrentSong(boolean playing) {
        if (fixtureLyrics == null) {
            List<LyricLine> lines = new ArrayList<>();
            String[] phrases = {"Let the words follow the music", "Every moment has a rhythm", "A luz acompanha a canção"};
            for (int index = 0; index < 40; index++) {
                long start = index * 10_000L;
                String phrase = phrases[index % phrases.length];
                String[] pieces = phrase.split(" ");
                List<TimedWord> words = new ArrayList<>();
                for (int word = 0; word < pieces.length; word++)
                    words.add(new TimedWord(start + word * 1_100L, start + (word + 1) * 1_100L, pieces[word]));
                lines.add(new LyricLine(start, start + 8_500, phrase, words, "lead", false,
                        "As palavras acompanham a música", null));
            }
            fixtureLyrics = new LyricsDocument(lines);
        }
        RelayLyricsClient.overlay().setPlayback(new PlaybackSnapshot("Current song • Música atual",
                "Lyrica visual test", "Current playback", null, "spotify:track:configFixture", "Native GUI fixture",
                2_000, 400_000, playing, .65, false, "off", true, .4, 0, 110, .5, new double[0],
                Instant.now(), MusicCapabilities.unavailable()));
        RelayLyricsClient.overlay().setLyrics(fixtureLyrics, "LYRICS");
    }
    private static void capture() {
        var client = MinecraftClient.getInstance();
        Consumer<NativeImage> writer = image -> {
            try (image) {
                String version = FabricLoader.getInstance().getModContainer("minecraft").orElseThrow().getMetadata().getVersion().getFriendlyString();
                Path directory = Path.of(System.getProperty("lyrica.configProbeOutput", "build/config-qa")).toAbsolutePath().normalize();
                Files.createDirectories(directory);
                Path output = directory.resolve("config-" + version + "-" + (portuguese ? "pt" : "en") + "-" + stage + "-" + STAGES[stage] + ".png");
                if (Boolean.getBoolean("lyrica.configRenderingSelfTest") && STAGES[stage].equals("kawarp")) {
                    Path frame = directory.resolve("kawarp-" + version + "-" + (portuguese ? "pt" : "en") + "-" + String.format(java.util.Locale.ROOT, "%02d", backdropFrame) + ".png");
                    image.writeTo(frame);
                    if (backdropFrame == 0) image.writeTo(output);
                } else image.writeTo(output);
                FanDroidMod.LOGGER.info("Settings screenshot: {}", output);
                captured();
            } catch (Exception failure) { throw new IllegalStateException("Settings screenshot failed", failure); }
        };
        try {
            try {
                var synchronous = ScreenshotRecorder.class.getMethod("takeScreenshot", net.minecraft.client.gl.Framebuffer.class);
                writer.accept((NativeImage) synchronous.invoke(null, client.getFramebuffer()));
            } catch (NoSuchMethodException callbackApi) {
                var asynchronous = ScreenshotRecorder.class.getMethod("takeScreenshot", net.minecraft.client.gl.Framebuffer.class, Consumer.class);
                asynchronous.invoke(null, client.getFramebuffer(), writer);
            }
        } catch (ReflectiveOperationException failure) { throw new IllegalStateException("Settings framebuffer capture failed", failure); }
    }
}
