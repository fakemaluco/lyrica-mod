package dev.relaylyrics.client.ui;

import dev.relaylyrics.FanDroidMod;
import dev.relaylyrics.client.*;
import dev.relaylyrics.client.music.*;
import dev.relaylyrics.protocol.lyrics.*;
import dev.relaylyrics.protocol.music.*;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.fabricmc.loader.api.FabricLoader;
import javax.imageio.ImageIO;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.function.Consumer;

/** Native fixtures on a disposable world, with a real optional lighting runtime. */
public final class WorldLyricsProbe {
    private static final boolean OBSTACLES = Boolean.getBoolean("lyrica.worldObstacleSelfTest");
    private static final boolean PRESENTATION = Boolean.getBoolean("lyrica.worldPresentationSelfTest");
    private static final boolean SMART_LAYOUT = Boolean.getBoolean("lyrica.studioSmartLayoutSelfTest");
    private static final String[] SMART_CASES = {"dense", "loose", "wide", "tall", "single", "long", "mixed-width",
            "poster-loose", "poster-micro", "poster-zero", "poster-enter-one", "poster-enter-two",
            "poster-enter-four", "poster-enter-five"};
    private static final String EXTREME_POSTER = "TEMPESTADE NO HORIZONTE DE MADRUGADA";
    private static final String[] SMART_TEXT = {
            "Luzes cruzam a cidade", "Luzes cruzam a cidade", "Luzes cruzam a cidade", "Luzes cruzam a cidade",
            "Inconstitucionalissimamente", "A lua vai deixando luz pelo caminho quando a cidade inteira dorme",
            "III WWW i moinho extraordinária", EXTREME_POSTER, EXTREME_POSTER, EXTREME_POSTER,
            EXTREME_POSTER, EXTREME_POSTER, EXTREME_POSTER, EXTREME_POSTER
    };
    private static final boolean COMPOSITION = Boolean.getBoolean("lyrica.studioCompositionSelfTest");
    private static final boolean VOLUME = Boolean.getBoolean("lyrica.studioVolumeSelfTest");
    private static Vec3d volumeCenter;
    private static final boolean CAMERA_FOLLOW = Boolean.getBoolean("lyrica.studioCameraFollowSelfTest");
    private static final boolean MOTION = Boolean.getBoolean("lyrica.studioMotionSelfTest");
    private static WorldLyricsRenderer.Anchor firstOrbit, firstFollow;
    private static final boolean STUDIO_EDITOR = Boolean.getBoolean("lyrica.studioEditorSelfTest");
    private static final boolean STUDIO = VOLUME || SMART_LAYOUT || CAMERA_FOLLOW || COMPOSITION || MOTION || STUDIO_EDITOR || Boolean.getBoolean("lyrica.studioSelfTest");
    private static Integer studioWallZ;
    private static String fixedAnchors;
    private static final boolean PLACEMENT = Boolean.getBoolean("lyrica.popupPlacementSelfTest");
    private static final boolean CINEMATIC = Boolean.getBoolean("lyrica.worldCinematicSelfTest");
    private static int cinematicBefore, cinematicReframesBefore, cinematicWorldBefore;
    private static final String[] STAGES=VOLUME ? new String[]{"volume-ground", "volume-strafe", "volume-circle", "volume-above",
            "volume-below", "volume-flight", "volume-in-corridor"} : SMART_LAYOUT ? SMART_CASES : CAMERA_FOLLOW ? new String[]{"camera-forward", "camera-up", "camera-down",
            "camera-rapid-turn", "camera-flight", "camera-occlusion", "camera-crossed-wall", "camera-overlap", "camera-third-person"} : COMPOSITION ? new String[]{"typelock-reference", "typelock-short", "typelock-long"} : MOTION ? new String[]{"orbit-start", "orbit-later", "follow-start", "follow-after-move"} : STUDIO_EDITOR ? new String[]{"studio-minecraft-font", "studio-oswald-font", "studio-through-wall", "studio-editor-notice"} : STUDIO ? new String[]{"studio-baseline", "studio-kinetic-hero", "studio-editorial-stack", "studio-small-block", "studio-3d-depth"} : OBSTACLES ? new String[]{"dense-forest", "low-canopy-tunnel", "obstacle-added", "camera-turn-fixed", "paused-opaque-occlusion", "near-stone-wall"} : PRESENTATION ? new String[]{"falling-entry", "falling-formed", "progressive", "coexist", "staircase", "spotlight", "planar", "volume", "paused-camera", "spicy-glyphs", "scattered-words", "mixed-chunks", "motion-disabled"} : PLACEMENT ? new String[]{"align-xaero", "align-center", "align-free", "size-empty", "size-lyrics"} : CINEMATIC ? new String[]{"f1-world","ji-afk-caption","ji-afk-elytra","ji-afk-paused","ji-return"} : new String[]{"around","sky","glyph-lift-a","glyph-lift-b","popup-font-changed","duet",
            "night-unlit","night-lit","night-removed","elytra-short","elytra-long","elytra-turn"};
    private static int total,ticks,stage = Integer.getInteger("lyrica.worldPresentationStage", 0);
    private static boolean initialized,capturePending;
    private static WorldLyricsLights.Point lastLight;
    private static double darkFloor,shortFlight;
    private static java.awt.image.BufferedImage darkFrame;
    private WorldLyricsProbe() { }
    public static void tick(MinecraftClient client) {
        if (Boolean.getBoolean("lyrica.worldContextSelfTest")) { WorldLyricsContextProbe.tick(client); return; }
        if (Boolean.getBoolean("lyrica.islandJadeSelfTest") || Boolean.getBoolean("lyrica.musicPresenceSelfTest") || !Boolean.getBoolean("lyrica.worldExperienceSelfTest")) return;
        if (++total>4000) throw new IllegalStateException("Spatial world probe timed out at "+STAGES[stage]);
        if (client.player==null && total%100==0) FanDroidMod.LOGGER.info("World fixture waiting: {}",client.currentScreen);
        if (client.player==null || client.world==null || client.getOverlay()!=null || capturePending) return;
        // Keep the disposable fixture deterministic even if a movement key is held when the window opens.
        if (!VOLUME || volumeCenter == null) {
        client.player.setPosition(MOTION && stage == 3 ? 2.5 : .5,81,.5); client.player.setYaw(CINEMATIC && (stage==2 && ticks>=40 || stage==3) ? 105 : !PRESENTATION && stage==11 && ticks>=25 ? 41 : 0); client.player.setPitch(0);
        client.player.setVelocity(Vec3d.ZERO); client.player.setSprinting(false);
        }
        if (OBSTACLES && ticks >= 40) {
            if (stage == 3) client.player.setYaw(135);
        }
        if (!initialized) {
            initialized=true;
            client.options.pauseOnLostFocus=false;
            if (VOLUME || CAMERA_FOLLOW || SMART_LAYOUT) client.mouse.unlockCursor();
            var server=client.getServer();
            if (server==null) throw new IllegalStateException("Use the disposable integrated QA world");
            server.execute(() -> {
                for (String command : List.of("fill -24 80 -24 24 80 24 minecraft:stone",
                        "fill -24 81 -24 -1 99 24 minecraft:air","fill 0 81 -24 24 99 24 minecraft:air","gamemode spectator @a","tp @a 0 81 0 0 0","time set day","weather clear"))
                    WorldLyricsRenderHook.probeCommand(server,command);
            });
            var p=RelayLyricsClient.preferences();
            p.setWorldLyrics(true);p.setLyricsVisible(true);p.setLyricsPinned(false);
            p.setWorldLyricsQuality(WorldLyricsDirector.Quality.HIGH);p.setWorldLyricsSize(1.2);
            p.setWorldLyricsLuminance(15);client.setScreen(null);apply();
        }
        client.inGameHud.getChatHud().clear(false);
        if (SMART_LAYOUT) {
            tickSmartLayout(client);
            return;
        }
        if (VOLUME) { tickVolume(client); return; }
        if (CAMERA_FOLLOW) { tickCameraFollow(client); return; }
        if (STUDIO) { tickStudio(client); return; }
        if (OBSTACLES) { tickObstacles(client); return; }
        if (PRESENTATION) { tickPresentation(client); return; }
        if (PLACEMENT) { tickPlacement(client); return; }
        if (CINEMATIC) { tickCinematic(client); return; }
        if (stage==0 && ticks==39) apply();
        if (stage==11 && ticks==25) WorldLyricsRenderer.probeFlight(new Vec3d(-.95,-.06,.35),true);
        if (++ticks<100) return;
        if (!WorldLyricsRenderer.verifyProbe(stage==5 ? 3 : 1,false) || !WorldLyricsRenderer.probeHasVolume()) return;
        if (stage==5 && !WorldLyricsRenderer.probeBackingBelowLead())
            throw new IllegalStateException("Backing vocal did not fit beneath its lead on open ground: " + WorldLyricsRenderer.probeAnchors());
        if (!WorldLyricsRenderer.probeFontMatchesPopup()) throw new IllegalStateException("World font differs from popup font");
        if (Boolean.getBoolean("lyrica.worldTerrainLightSelfTest") && !WorldLyricsLights.available()) throw new IllegalStateException("Lighting API did not initialize");
        if (stage==7 && Boolean.getBoolean("lyrica.worldTerrainLightSelfTest")) {
            var points=WorldLyricsLights.latestPoints();if (points.isEmpty()) throw new IllegalStateException("No word light emitter");
            lastLight=points.getFirst();double level=terrainLightLevel(lastLight);
            if (level<1) throw new IllegalStateException("Terrain engine reported no ground light: "+level+" at "+lastLight);
            FanDroidMod.LOGGER.info("Actual dynamic ground light: {}",level);
        }
        if (stage==8 && lastLight!=null && terrainLightLevel(lastLight)>.01) throw new IllegalStateException("Old word light was not removed");
        if (stage==9) shortFlight=WorldLyricsRenderer.probeAnchorDistance();
        if (stage==10 && (shortFlight<=0 || Math.abs(WorldLyricsRenderer.probeAnchorDistance()-shortFlight)>12))
            throw new IllegalStateException("A long verse inflated the next chunk's flight runway: "+shortFlight+" -> "+WorldLyricsRenderer.probeAnchorDistance());
        if (stage==11 && WorldLyricsRenderer.probeCourseChanges()!=0) throw new IllegalStateException("Elytra turn moved a fixed phrase");
        capturePending=true;capture(client);
    }
    private static boolean placementConfigured;
    private static int placementGuiWarmup;
    private static void tickPlacement(MinecraftClient client) {
        var overlay = RelayLyricsClient.overlay(); var p = RelayLyricsClient.preferences();
        if (placementGuiWarmup++ == 0) {
            client.options.getGuiScale().setValue(Math.clamp(Integer.getInteger("lyrica.popupPlacementGuiScale", 1), 1, 4));
            client.onResolutionChanged();
        }
        if (placementGuiWarmup < 15) return;

        int width = client.getWindow().getScaledWidth(), height = client.getWindow().getScaledHeight();
        var targets = PopupHudTargets.targets(width, height, true, System.nanoTime());
        if (targets.isEmpty()) { ticks++; return; }
        p.setWorldLyrics(false); p.setLyricsPinned(true); p.setPopupDocked(false);
        p.setInventoryPopup(true); p.setLyricsAllowGuiOverlap(true);
        if (client.currentScreen == null) {
            client.setScreen(new net.minecraft.client.gui.screen.ingame.InventoryScreen(client.player));
            ticks = 0; return;
        }
        if (++ticks < 15) return;
        if (!placementConfigured) {
            placementConfigured = true;
            overlay.mouseReleased();
            var line = phrase("As palavras acompanham a música", "v1", false);
            overlay.setLyrics(new LyricsDocument(stage == 3 ? List.of() : List.of(line)));
            overlay.setPlayback(new PlaybackSnapshot("Placement fixture", "Lyrica", "", null, "fixture:placement", "Local fixture",
                    1900, 60000, false, .65, false, "off", false, .4, 0, 110, .5, new double[0], Instant.now(), MusicCapabilities.unavailable()));
            p.setPopupWidth(PopupSizeProfile.LYRICS_ONLY, 260); p.setPopupHeight(PopupSizeProfile.LYRICS_ONLY, 180);
            p.setPopupWidth(PopupSizeProfile.EMPTY, 180); p.setPopupHeight(PopupSizeProfile.EMPTY, 110);
            p.setPopupPosition(24, 24);
            if (stage <= 2) {
                var start = overlay.popupBoundsSnapshot(width, height);
                double dx = start.width() / 2.0, dy = start.height() / 2.0;
                if (!overlay.mousePressed(start.x() + dx, start.y() + dy, 0))
                    throw new IllegalStateException("Popup did not accept the QA drag");
                var map = targets.getFirst().bounds();
                int targetX = stage == 0 ? map.right() + 6 : (int) Math.round((width - start.width()) / 2.0);
                int targetY = stage == 0 ? map.y() : (int) Math.round((height - start.height()) / 2.0);
                if (targetX + start.width() > width) targetX = map.x() - start.width() - 6;
                overlay.mouseDragged(targetX + dx + (stage == 2 ? 14 : 2), targetY + dy + (stage == 2 ? 11 : 2), stage != 2);
                var actual = overlay.popupBoundsSnapshot(width, height);
                if (stage == 0 && (actual.x() != targetX || actual.y() != targetY || !overlay.hasPopupAlignmentGuide()))
                    throw new IllegalStateException("Xaero alignment missed its exact rectangle: map=" + map + ", popup=" + actual);
                if (stage == 1 && (Math.abs(actual.x() + actual.width() / 2.0 - width / 2.0) > .5
                        || Math.abs(actual.y() + actual.height() / 2.0 - height / 2.0) > .5))
                    throw new IllegalStateException("Screen center alignment missed: " + actual);
                if (stage == 2 && (overlay.hasPopupAlignmentGuide() || actual.x() != targetX + 14 || actual.y() != targetY + 11))
                    throw new IllegalStateException("Releasing Shift did not restore free dragging");
            }
        }
        if (ticks < 70) return;
        if (stage == 3 && (overlay.popupStoredWidth() != 180 || overlay.popupStoredHeight() != 110))
            throw new IllegalStateException("Empty-track size profile did not restore");
        if (stage == 4 && (overlay.popupStoredWidth() != 260 || overlay.popupStoredHeight() != 180))
            throw new IllegalStateException("Lyrics size profile did not restore");
        FanDroidMod.LOGGER.info("Popup placement fixture {} passed: bounds={}, profile={}, minimap={}",
                STAGES[stage], overlay.popupBoundsSnapshot(width, height), overlay.popupSizeProfile(), targets.getFirst().bounds());
        placementConfigured = false; capturePending = true; capture(client);
    }

    private static void tickCinematic(MinecraftClient client) {
        var overlay = RelayLyricsClient.overlay();
        if (ticks == 0) {
            cinematicBefore = overlay.cinematicCaptionProbeFrames();
            cinematicReframesBefore = WorldLyricsRenderer.probeCinematicReframes();
            cinematicWorldBefore = WorldLyricsRenderer.probeCinematicFrames();
            // Keep 3D enabled through Ji shots, paused playback, and return to the player.
            RelayLyricsClient.preferences().setWorldLyrics(true);
            WorldLyricsRenderer.probeFlight(stage == 2 ? new Vec3d(.5, -.08, 1.2) : null, stage == 2);
            client.options.hudHidden = stage == 0;
            overlay.setPlayback(new PlaybackSnapshot("AFK fixture", "Lyrica", "", null, "spotify:track:cinematic", "Local fixture",
                    1900, 60000, stage != 3, .65, false, "off", false, .4, 0, 110, .5, new double[0], Instant.now(), MusicCapabilities.unavailable()));
            try {
                var manager = Class.forName("com.ji.afkcinematic.cinematic.CinematicManager");
                var state = Class.forName("com.ji.afkcinematic.cinematic.CinematicState");
                var mode = java.util.Arrays.stream(state.getEnumConstants()).filter(x -> x.toString().equals(stage >= 1 && stage <= 3 ? "CINEMATIC_ACTIVE" : "IDLE")).findFirst().orElseThrow();
                manager.getMethod("setState", state).invoke(null, mode);
                Class.forName("com.ji.afkcinematic.render.HUDController").getMethod("setHidden", boolean.class).invoke(null, stage >= 1 && stage <= 3);
                Class.forName("com.ji.afkcinematic.render.LetterboxRenderer").getMethod(stage == 1 ? "fadeIn" : stage == 4 ? "reset" : "tick").invoke(null);
            } catch (ReflectiveOperationException error) { throw new IllegalStateException("Ji runtime API missing", error); }
        }
        if (++ticks < 100) return;
        if (stage == 0 && (!WorldLyricsRenderer.verifyProbe(1, false) || !WorldLyricsRenderer.probeHasVolume()))
            throw new IllegalStateException("F1 suppressed the world renderer");
        int frames = overlay.cinematicCaptionProbeFrames() - cinematicBefore;
        if (stage == 2 && WorldLyricsRenderer.probeCinematicReframes() <= cinematicReframesBefore)
            throw new IllegalStateException("Ji camera turn left 3D lyrics behind");
        if (stage >= 1 && stage <= 3 && WorldLyricsRenderer.probeCinematicFrames() <= cinematicWorldBefore)
            throw new IllegalStateException("Ji suppressed world lyrics during its camera shots: " + WorldLyricsRenderer.probeSummary() + ", Ji=" + CompatibilityManager.jiAfkCinematicActive() + ", playback=" + overlay.worldPlayback() + ", captions=" + frames);
        if (stage == 4 && !WorldLyricsRenderer.verifyProbe(1, false))
            throw new IllegalStateException("World lyrics did not resume after Ji returned control");
        if ((stage == 1 || stage == 2) && frames < 1) throw new IllegalStateException("Ji cancelled the lyric caption along with its HUD");
        if (stage == 1 && overlay.cinematicWordFillFrames() < 1) throw new IllegalStateException("AFK did not render progressive word fill");
        if (stage >= 3 && frames != 0) throw new IllegalStateException("Caption remained visible while paused or outside AFK");
        FanDroidMod.LOGGER.info("Cinematic fixture {}: caption frames={}, Ji active={}", STAGES[stage], frames, CompatibilityManager.jiAfkCinematicActive());
        capturePending = true; capture(client);
    }
    /** Offline frames covering composition, independent blocks, Spicy glyphs and geometry. */
    private static void applyPresentation() {
        var p = RelayLyricsClient.preferences();
        p.setWorldLyricsDirection(WorldLyricsPresentation.Direction.AUTOMATIC);
        p.setWorldLyricsPresentationIntensity(WorldLyricsPresentation.Intensity.DISCREET);
        p.setWorldLyricsVolumetric(stage == 7); p.setWorldLyricsCinematic(false);
        p.setLyricsAnimations(stage != 12); p.setLyricsFont(LyricsFont.MINECRAFT);
        p.setWorldLyricsSize(1.6); p.setWorldLyricsTerrainLight(false);
        String composition = switch (stage) {
            case 0, 1, 9, 10, 12 -> "FALLING_WORDS"; case 3 -> "COEXIST"; case 4 -> "STAIRCASE";
            case 5, 11 -> "SPOTLIGHT"; default -> "PROGRESSIVE";
        };
        System.setProperty("lyrica.worldComposition", composition);
        var lines = new ArrayList<LyricLine>();
        for (int line = 0; line < 2; line++) {
            long start = line * 4200L;
            String[] words = line == 0 ? new String[]{"Palavras", "formam", "parte", "da", "música"}
                    : new String[]{"Outra", "frase", "fica", "no", "mundo"};
            var timed = new ArrayList<TimedWord>();
            for (int word = 0; word < words.length; word++)
                timed.add(new TimedWord(start + word * 800, start + (word + 1) * 800, (word == 0 ? "" : " ") + words[word]));
            lines.add(new LyricLine(start, start + 4000, String.join(" ", words), timed, "v1", false, null, null));
        }
        if (stage >= 9) {
            lines.clear();
            String[] words = stage == 10 ? new String[]{"I'm", "a", "loser"}
                    : stage == 11 ? new String[]{"Do", "you", "wanna", "tear"} : new String[]{"Glifos", "cantam"};
            long duration = stage == 11 ? 600 : stage == 10 ? 800 : 4_000;
            var timed = new ArrayList<TimedWord>();
            for (int index = 0; index < words.length; index++)
                timed.add(new TimedWord(index * duration, (index + 1) * duration, (index == 0 ? "" : " ") + words[index]));
            lines.add(new LyricLine(0, duration * words.length, String.join(" ", words), timed, "v1", false, null, null));
        }
        var overlay = RelayLyricsClient.overlay();
        overlay.setLyrics(new LyricsDocument(lines));
        long position = stage == 0 ? 100 : stage == 3 ? 4800 : stage == 11 ? 2100 : stage >= 9 ? 1900 : 2850;
        overlay.setPlayback(new PlaybackSnapshot("Composition fixture", "Lyrica", "", null,
                "spotify:track:composition" + stage, "Local fixture", position, 60000, false,
                .65, false, "off", false, .4, 0, 110, .5, new double[0], Instant.now(), MusicCapabilities.unavailable()));
        fixedAnchors = null;
    }

    private static void tickPresentation(MinecraftClient client) {
        if (++ticks < 60) return;
        if (stage == 8) {
            if (fixedAnchors == null) fixedAnchors = WorldLyricsRenderer.probeAnchors();
            client.player.setYaw(5);
            if (ticks < 90) return;
            if (!fixedAnchors.equals(WorldLyricsRenderer.probeAnchors())) throw new IllegalStateException("Paused camera moved fixed anchors");
        }
        if (!WorldLyricsRenderer.verifyProbe(stage == 3 ? 2 : 1, false))
            throw new IllegalStateException("Missing presentation scene: " + STAGES[stage] + " " + WorldLyricsRenderer.probeSummary());
        if (WorldLyricsRenderer.probeWordCount() > 48) throw new IllegalStateException("Word budget exceeded");
        if (stage == 0 && WorldLyricsRenderer.probeWordCount() != 1) throw new IllegalStateException("Future words revealed");
        if (stage == 1 && WorldLyricsRenderer.probeWordCount() != 4) throw new IllegalStateException("A sung word was lost during scattering: " + WorldLyricsRenderer.probeSummary());
        if ((stage == 6 || stage == 8) && !WorldLyricsRenderer.probeFlat()) throw new IllegalStateException("Planar text acquired thickness");
        if (stage == 7 && !WorldLyricsRenderer.probeHasVolume()) throw new IllegalStateException("Volume toggle did not build geometry");
        if (stage == 9 && WorldLyricsRenderer.probeSpicyMotion() < 1) throw new IllegalStateException("Discreet suppressed Spicy glyph springs");
        if (stage == 12 && WorldLyricsRenderer.probeSpicyMotion() != 0) throw new IllegalStateException("Animation disable did not stop Spicy");
        if (stage >= 10 && stage <= 11 && (WorldLyricsRenderer.probeGroups() < 3 || !WorldLyricsRenderer.probeRotation()))
            throw new IllegalStateException("Word/chunk blocks were not scattered and rotated: " + WorldLyricsRenderer.probeSummary());
        if (WorldLyricsRenderer.probeGroups() > WorldLyricsPresentation.MAX_GROUPS) throw new IllegalStateException("Group budget exceeded");
        capturePending = true; capture(client);
    }

    private static volatile boolean obstacleWorldReady;
    private static boolean obstacleLyricsPending;
    private static volatile boolean obstacleMutationQueued;
    private static int obstacleRecoveryBefore;
    private static String obstacleBeforeAnchors, obstacleStableAnchors;

    /** Dense, reproducible collision fixtures in the disposable QA save; playback stays paused. */
    private static void applyObstacles() {
        var p = RelayLyricsClient.preferences();
        p.setWorldLyricsReposition(true);
        p.setWorldLyricsDirection(WorldLyricsPresentation.Direction.AUTOMATIC);
        p.setWorldLyricsPresentationIntensity(WorldLyricsPresentation.Intensity.DISCREET);
        p.setWorldLyricsVolumetric(false); p.setWorldLyricsCinematic(false);
        p.setLyricsAnimations(true); p.setLyricsRomanization(false); p.setLyricsFont(LyricsFont.MINECRAFT);
        p.setWorldLyricsSize(1.2); p.setWorldLyricsTerrainLight(false);
        System.setProperty("lyrica.worldComposition", "FALLING_WORDS");
        obstacleWorldReady = false; obstacleLyricsPending = true; obstacleMutationQueued = false;
        obstacleBeforeAnchors = obstacleStableAnchors = null;
        var commands = new ArrayList<String>(List.of(
                "fill -24 81 -24 -1 99 24 minecraft:air",
                "fill 0 81 -24 24 99 24 minecraft:air",
                "fill -24 80 -24 24 80 24 minecraft:stone"));
        if (stage == 0) {
            commands.addAll(List.of(
                    "fill -6 81 3 6 89 3 minecraft:oak_leaves[persistent=true]",
                    "fill -6 81 -3 6 89 -3 minecraft:oak_leaves[persistent=true]",
                    "fill -3 81 -3 -3 89 3 minecraft:oak_leaves[persistent=true]",
                    "fill 3 81 -3 3 89 3 minecraft:oak_leaves[persistent=true]",
                    "fill -6 85 -6 6 87 6 minecraft:oak_leaves[persistent=true]",
                    "fill -2 81 2 -2 86 2 minecraft:oak_log",
                    "fill 2 81 2 2 86 2 minecraft:oak_log"));
        } else if (stage == 1) {
            commands.addAll(List.of(
                    "fill -2 81 -2 -1 85 8 minecraft:stone",
                    "fill 1 81 -2 2 85 8 minecraft:stone",
                    "fill -2 83 -2 2 85 8 minecraft:stone",
                    "fill 0 81 3 0 82 3 minecraft:stone"));
        } else if (stage == 5) {
            commands.add("fill -12 81 1 12 94 1 minecraft:stone");
        }
        var client = MinecraftClient.getInstance();
        var server = client.getServer();
        if (server == null) throw new IllegalStateException("Obstacle QA requires its disposable integrated world");
        server.execute(() -> {
            for (String command : commands) WorldLyricsRenderHook.probeCommand(server, command);
            obstacleWorldReady = true;
        });
    }

    private static void obstacleLyrics() {
        var words = List.of(new TimedWord(0, 700, "As"), new TimedWord(700, 1400, " palavras"),
                new TimedWord(1400, 2100, " continuam"), new TimedWord(2100, 8000, " juntas"));
        var line = new LyricLine(0, 8000, "As palavras continuam juntas", words, "v1", false, null, null);
        var overlay = RelayLyricsClient.overlay();
        overlay.setLyrics(new LyricsDocument(List.of(line)));
        overlay.setPlayback(new PlaybackSnapshot("Obstacle fixture", "Lyrica", "", null,
                "fixture:obstacles:" + stage, "Local fixture", 3000, 60000, false,
                .65, false, "off", false, .4, 0, 110, .5, new double[0], Instant.now(), MusicCapabilities.unavailable()));
    }

    private static void tickObstacles(MinecraftClient client) {
        if (!obstacleWorldReady) return;
        if (obstacleLyricsPending) { obstacleLyricsPending = false; obstacleLyrics(); ticks = 0; return; }
        if (++ticks == 40) {
            obstacleBeforeAnchors = WorldLyricsRenderer.probeAnchors();
            obstacleRecoveryBefore = WorldLyricsRenderer.probeRecoveryCount();
            if (stage == 2 || stage == 4) {
                obstacleMutationQueued = true;
                var server = client.getServer();
                server.execute(() -> {
                    String command = stage == 2 ? "fill -16 81 3 16 94 3 minecraft:stone"
                            : "fill -16 81 3 16 94 7 minecraft:oak_leaves[persistent=true]";
                    WorldLyricsRenderHook.probeCommand(server, command);
                    obstacleMutationQueued = false;
                });
            }
        }
        if (ticks < 110 || obstacleMutationQueued) return;
        if (stage != 3 && (!WorldLyricsRenderer.verifyProbe(1, false) || WorldLyricsRenderer.probeWordCount() != 4
                || !WorldLyricsRenderer.probeReadable()))
            throw new IllegalStateException("Obstacle fixture lost readable phrase: " + STAGES[stage] + " " + WorldLyricsRenderer.probeSummary());
        if (WorldLyricsRenderer.probeGroups() > WorldLyricsPresentation.MAX_GROUPS)
            throw new IllegalStateException("Obstacle recovery exceeded the group budget");
        if ((stage == 1 || stage == 5) && !WorldLyricsRenderer.probeCompact())
            throw new IllegalStateException("Blocked space did not select a coherent compact phrase: " + STAGES[stage]);
        if (stage == 3 && !Objects.equals(obstacleBeforeAnchors, WorldLyricsRenderer.probeAnchors()))
            throw new IllegalStateException("A camera turn moved the paused phrase");
        if ((stage == 2 || stage == 4) && (WorldLyricsRenderer.probeRecoveryCount() <= obstacleRecoveryBefore
                || Objects.equals(obstacleBeforeAnchors, WorldLyricsRenderer.probeAnchors())))
            throw new IllegalStateException("Paused playback prevented obstacle/camera recovery: " + STAGES[stage]);
        if (obstacleStableAnchors == null) { obstacleStableAnchors = WorldLyricsRenderer.probeAnchors(); return; }
        if (ticks < 130) return;
        if (!Objects.equals(obstacleStableAnchors, WorldLyricsRenderer.probeAnchors()))
            throw new IllegalStateException("Readable obstacle phrase kept moving: " + STAGES[stage]);
        FanDroidMod.LOGGER.info("Obstacle fixture passed: {}, compact={}, recovery={}, words={}", STAGES[stage],
                WorldLyricsRenderer.probeCompact(), WorldLyricsRenderer.probeRecoveryCount(), WorldLyricsRenderer.probeWordCount());
        capturePending = true; capture(client);
    }

    private static double terrainLightLevel(WorldLyricsLights.Point point) {
        try {
            Class<?> type=Class.forName("dev.lambdaurora.lambdynlights.LambDynLights");Object engine=type.getField("INSTANCE").get(null);
            return ((Number)type.getMethod("getDynamicLightLevel",BlockPos.class).invoke(engine,BlockPos.ofFloored(point.x(),81,point.z()))).doubleValue();
        } catch (ReflectiveOperationException error) { throw new IllegalStateException("Could not query actual lighting runtime",error); }
    }
    private static void tickStudio(MinecraftClient client) {
        if (++ticks < 60) return;
        if (dev.relaylyrics.client.studio.LyricaStudioRuntime.engine().isFallbackActive()) {
            throw new IllegalStateException("Lyrica Studio fallback tripped at stage " + STAGES[stage] + ": "
                    + dev.relaylyrics.client.studio.LyricaStudioRuntime.engine().status(true).lastError());
        }
        if (MOTION) {
            if (!WorldLyricsRenderer.verifyProbe(1, false)) return;
            var anchor = WorldLyricsRenderer.probeMotionAnchor();
            if (anchor == null) return;
            double px = stage == 3 ? 2.5 : .5;
            double targetRadius = stage < 2 ? 5 : 4.5;
            double radius = Math.hypot(anchor.x() - px, anchor.z() - .5);
            if (Math.abs(radius - targetRadius) > .08)
                throw new IllegalStateException("Wrong radius for " + STAGES[stage] + ": " + radius);
            switch (stage) {
                case 0 -> firstOrbit = anchor;
                case 1 -> {
                    if (firstOrbit == null || anchor.x() - firstOrbit.x() < 3)
                        throw new IllegalStateException("Orbit did not travel around player");
                }
                case 2 -> firstFollow = anchor;
                case 3 -> {
                    if (firstFollow == null || Math.abs(anchor.x() - firstFollow.x() - 2) > .08
                            || Math.abs(anchor.z() - firstFollow.z()) > .08)
                        throw new IllegalStateException("Follow drifted when player moved");
                }
            }
            FanDroidMod.LOGGER.info("Studio player motion {}: world [{}, {}, {}], radius {}",
                    STAGES[stage], anchor.x(), anchor.y(), anchor.z(), radius);
            capturePending = true;
            capture(client);
            return;
        }
        if (STUDIO_EDITOR && stage == 3) {
            if (!(client.currentScreen instanceof LyricsConfigScreen)) {
                var screen = new LyricsConfigScreen(null);
                client.setScreen(screen);
                screen.probeStudioEditor();
                ticks = 10;
                return;
            }
            capturePending = true;
            capture(client);
            return;
        }
        if (!WorldLyricsRenderer.verifyProbe(1, false)) return;
        if (COMPOSITION) {
            int expected = switch (stage) { case 0 -> 6; case 1 -> 3; default -> 11; };
            if (WorldLyricsRenderer.probeWordCount() != expected) {
                if (ticks < 160) return;
                throw new IllegalStateException("Poster missed words: " + WorldLyricsRenderer.probeWordCount()
                        + "/" + expected + " " + WorldLyricsRenderer.probeSummary());
            }
        }
        if (STUDIO_EDITOR && stage == 2) {
            if (studioWallZ == null) {
                var anchors = WorldLyricsRenderer.probePlacedAnchors();
                if (anchors.isEmpty()) return;
                var anchor = anchors.getFirst();
                if (anchor.z() < 3) throw new IllegalStateException("Billboard is outside the wall fixture: " + anchor);
                int z = Math.clamp((int) Math.floor(anchor.z() / 2), 2, 8);
                studioWallZ = z;
                var server = client.getServer();
                server.execute(() -> WorldLyricsRenderHook.probeCommand(server,
                        "fill -12 81 " + z + " 12 94 " + z + " minecraft:stone"));
                return;
            }
            if (!client.world.getBlockState(new BlockPos(0, 82, studioWallZ)).isOf(net.minecraft.block.Blocks.STONE)) return;
        }
        capturePending = true;
        capture(client);
    }

    private static void tickVolume(MinecraftClient client) {
        ticks++;
        if (volumeCenter != null) {
            double phase = Math.min(1, ticks / 55.0);
            double angle = switch (stage) {
                case 1 -> phase * Math.PI / 2;
                case 2 -> Math.PI / 2 + phase * Math.PI * 2;
                case 3, 4, 5 -> Math.PI / 2;
                default -> 0;
            };
            double radius = stage == 5 ? 5 + 7 * phase : 6;
            double vertical = switch (stage) {
                case 3 -> .5 + 8 * phase;
                case 4 -> 8.5 - 12 * phase;
                case 5 -> 2 + 4 * phase;
                default -> -1;
            };
            var position = volumeCenter.add(Math.sin(angle) * radius, vertical, -Math.cos(angle) * radius);
            if (stage == 6) position = volumeCenter.add(12, 6, 0).lerp(position, phase);
            var direction = volumeCenter.subtract(position);
            client.player.setPosition(position.x, position.y - client.player.getEyeHeight(client.player.getPose()), position.z);
            client.player.setYaw((float) Math.toDegrees(Math.atan2(-direction.x, direction.z)));
            client.player.setPitch((float) Math.toDegrees(Math.atan2(-direction.y, Math.hypot(direction.x, direction.z))));
            client.player.setVelocity(Vec3d.ZERO);
            WorldLyricsRenderer.probeFlight(stage == 5 ? new Vec3d(1.25, -.09, 0) : null, stage == 5);
            if (stage == 6 && ticks == 56) {
                BlockPos p = BlockPos.ofFloored(position);
                var server = client.getServer();
                server.execute(() -> {
                    for (int side : new int[]{-1, 1}) {
                        int x = p.getX() + 4 * side;
                        WorldLyricsRenderHook.probeCommand(server, "fill " + x + " " + (p.getY() - 2) + " " + (p.getZ() - 2)
                                + " " + x + " " + (p.getY() + 5) + " " + (p.getZ() + 2) + " minecraft:stone");
                    }
                });
            }
        }
        var submitted = WorldLyricsRenderer.probeSubmittedAnchors();
        if (submitted.isEmpty() || !WorldLyricsRenderer.probeHasVolume()) {
            if (ticks > 155) throw new IllegalStateException("Missing volume in " + STAGES[stage] + " " + WorldLyricsRenderer.probeSummary());
            return;
        }
        if (ticks < 65) return;
        if (Boolean.getBoolean("lyrica.studioVolumeRequireShader") && !CompatibilityManager.worldShaderActive())
            throw new IllegalStateException("Iris did not report an active shader pack");
        var anchor = submitted.getFirst();
        var center = new Vec3d(anchor.x(), anchor.y(), anchor.z());
        if (volumeCenter == null) volumeCenter = center;
        if (volumeCenter.distanceTo(center) > .01)
            throw new IllegalStateException("The billboard moved its world position: " + center + " vs " + volumeCenter);
        var camera = WorldLyricsRenderHook.cameraPosition(client);
        var normal = new Vec3d(anchor.normalX(), anchor.normalY(), anchor.normalZ());
        if (normal.dotProduct(camera.subtract(center).normalize()) < .999)
            throw new IllegalStateException("The volume did not face the camera: " + normal + " vs " + camera);
        if (dev.relaylyrics.client.studio.LyricaStudioRuntime.engine().isFallbackActive())
            throw new IllegalStateException(dev.relaylyrics.client.studio.LyricaStudioRuntime.engine().status(true).lastError());
        capturePending = true;
        capture(client);
    }

    private static void applyVolume() {
        var p = RelayLyricsClient.preferences();
        p.setLyricsAnimations(true);
        p.setLyricsFont(LyricsFont.MINECRAFT);
        p.setWorldLyricsOutline(true);
        p.setLyricaStudioEnabled(true);
        var result = dev.relaylyrics.client.studio.LyricaStudioRuntime.applyScript("""
                scene.mode = "3d"
                scene.motion = "world"
                scene.billboard = true
                scene.reposition = false
                scene.reveal = "full"
                scene.compose = true
                scene.bevel = false
                scene.outline = false
                scene.shadow = true
                scene.extrude_depth = 0.35
                scene.face_color = "#ff398d"
                scene.side_color = "#3257fb"
                word.bold = true
                word.opacity = 0.75
                word.shadow_blur = 0.35
                """);
        if (!result.ok()) throw new IllegalStateException(result.errorMessage());
        var overlay = RelayLyricsClient.overlay();
        overlay.setLyrics(new LyricsDocument(List.of(phrase("Lyrica em volume", "v1", false))));
        overlay.setPlayback(new PlaybackSnapshot("Volume fixture", "Lyrica", "", null, "fixture:volume",
                "Local fixture", 2500, 60000, false, .65, false, "off", false, .4, 0, 110, .5,
                new double[0], Instant.now(), MusicCapabilities.unavailable()));
    }

    private static void tickCameraFollow(MinecraftClient client) {
        ticks++;
        client.options.setPerspective(stage == 8 ? net.minecraft.client.option.Perspective.THIRD_PERSON_BACK
                : net.minecraft.client.option.Perspective.FIRST_PERSON);
        client.player.setYaw(stage == 3 && ticks >= 30 ? 174 : 0);
        client.player.setPitch(stage == 1 ? -90 : stage == 2 ? 90 : stage == 4 ? -25 : 0);
        if (stage == 4) client.player.setPosition(.5 + ticks * .10, 81 + ticks * .08, .5);
        if (stage == 6) client.player.setPosition(.5, 82, Math.min(4.5, .5 + ticks * .1));
        if (ticks < 65) return;
        if ((stage == 5 || stage == 6) && !client.world.getBlockState(new BlockPos(0, 83, 3)).isOf(net.minecraft.block.Blocks.STONE)) return;
        var submitted = WorldLyricsRenderer.probeSubmittedAnchors();
        var engine = dev.relaylyrics.client.studio.LyricaStudioRuntime.engine();
        if (engine.isFallbackActive()) throw new IllegalStateException(engine.status(true).lastError());
        if (submitted.size() < (stage == 7 ? 2 : 1)) {
            if (ticks > 120) throw new IllegalStateException("Missing camera-follow lyrics: " + STAGES[stage] + " "
                    + WorldLyricsRenderer.probeSummary());
            return;
        }
        var camera = WorldLyricsRenderHook.cameraPosition(client);
        var forward = WorldLyricsRenderHook.cameraForward(client).normalize();
        var target = camera.add(forward.multiply(6));
        for (var anchor : submitted) {
            var center = new Vec3d(anchor.x(), anchor.y(), anchor.z());
            if (center.distanceTo(target) > (stage == 3 || stage == 4 ? .85 : .12))
                throw new IllegalStateException("Camera-follow anchor diverged: " + STAGES[stage] + " / " + center + " / " + target);
        }
        if (stage == 7 && submitted.stream().map(anchor -> new Vec3d(anchor.x(), anchor.y(), anchor.z())).distinct().count() != 1)
            throw new IllegalStateException("Overlapping phrases used different anchors");
        FanDroidMod.LOGGER.info("Studio camera follow {}: {} submitted anchors, target={}", STAGES[stage], submitted.size(), target);
        capturePending = true;
        capture(client);
    }

    private static void applyCameraFollow() {
        var p = RelayLyricsClient.preferences();
        p.setLyricsFont(LyricsFont.MINECRAFT);
        p.setLyricsAnimations(true);
        p.setWorldLyricsReposition(true);
        p.setWorldLyricsTerrainLight(false);
        p.setLyricaStudioEnabled(true);
        var script = dev.relaylyrics.client.studio.StudioScriptExamples.CAMERA_FOLLOW.script();
        var result = dev.relaylyrics.client.studio.LyricaStudioRuntime.applyScript(script);
        if (!result.ok()) throw new IllegalStateException(result.errorMessage());
        var first = new LyricLine(0, 2400, "Perto da câmera", List.of(new TimedWord(0, 2400, "Perto da câmera")),
                "v1", false, null, null);
        var second = new LyricLine(2210, 4600, "Vem a próxima", List.of(new TimedWord(2210, 4600, "Vem a próxima")),
                "v1", false, null, null);
        var overlay = RelayLyricsClient.overlay();
        overlay.setLyrics(new LyricsDocument(List.of(first, second)));
        overlay.setPlayback(new PlaybackSnapshot("Camera follow fixture", "Lyrica", "", null,
                "fixture:camera-follow:" + stage, "Local fixture", stage == 7 ? 2340 : 1200, 60000, false,
                .65, false, "off", false, .4, 0, 110, .5, new double[0], Instant.now(), MusicCapabilities.unavailable()));
        if (stage == 5) {
            var server = MinecraftClient.getInstance().getServer();
            server.execute(() -> WorldLyricsRenderHook.probeCommand(server, "fill -7 81 3 7 89 3 minecraft:stone"));
        }
    }

    private static void tickSmartLayout(MinecraftClient client) {
        client.options.setPerspective(net.minecraft.client.option.Perspective.FIRST_PERSON);
        if (++ticks < 40) return;
        var status = dev.relaylyrics.client.studio.LyricaStudioRuntime.engine().status(true);
        if (!status.lastError().isBlank()) throw new IllegalStateException(status.lastError());
        int expected = stage >= 10 ? posterRevealedWords() : SMART_TEXT[stage].split(" ").length;
        if (WorldLyricsRenderer.probeWordCount() != expected) {
            if (ticks < 140) return;
            throw new IllegalStateException("Smart layout omitted words in " + STAGES[stage] + ": "
                    + WorldLyricsRenderer.probeWordCount() + "/" + expected);
        }
        capturePending = true;
        capture(client);
    }

    private static int posterRevealedWords() {
        return switch (stage) { case 10 -> 1; case 11 -> 2; case 12 -> 4; default -> 5; };
    }

    private static void applySmartLayout() {
        var preferences = RelayLyricsClient.preferences();
        preferences.setLyricsFont(LyricsFont.MINECRAFT);
        preferences.setLyricsAnimations(stage >= 10);
        preferences.setWorldLyricsTerrainLight(false);
        preferences.setWorldLyricsGeminiFont(false);
        preferences.setWorldLyricsSize(1.1);
        preferences.setLyricaStudioEnabled(true);
        String options = switch (stage) {
            case 0 -> "density=1.2, gap=0.14";
            case 1 -> "density=0.55, gap=0.14";
            case 2 -> "width=9, height=2.2";
            case 3 -> "width=3.1, height=5.9";
            case 4 -> "width=3.1, height=2";
            case 5 -> "width=7.5, height=4.5, allow_rotation=true";
            default -> "width=7.5, height=4.5, allow_rotation=true";
        };
        var script = """
                scene.motion = "camera_follow"
                scene.mode = "2d_fixed"
                scene.distance = 6
                scene.follow_smoothing = 0
                scene.font_family = "minecraft"
                scene.reveal = "full"
                word.color = "#FFF0D2"
                word.outline = true
                word.outline_color = "#292033"
                word.outline_width = 0.5
                colors = ["#FFE7AD", "#FFAB9D", "#CDE8FF", "#CED8AF", "#F1CBFF", "#F6F6E7"]
                word.color = colors[word.index %% 6]
                compose(words, style="kinetic", %s)
                """.formatted(options);
        if (stage >= 7) {
            script = dev.relaylyrics.client.studio.StudioScriptExamples.TIGHT_POSTER.script();
            if (stage < 10) script = script.replace("scene.reveal = \"words\"", "scene.reveal = \"full\"");
            if (stage == 7) script = script.replace("gap=0.015", "gap=0.14");
            if (stage == 9) script = script.replace("gap=0.015", "gap=0");
            script = "scene.motion = \"camera_follow\"\nscene.distance = 6\nscene.follow_smoothing = 0\n" + script;
        }
        var result = dev.relaylyrics.client.studio.LyricaStudioRuntime.applyScript(script);
        if (!result.ok()) throw new IllegalStateException(result.errorMessage());

        var text = SMART_TEXT[stage];
        var parts = text.split(" ");
        List<TimedWord> words = new ArrayList<>();
        for (int i = 0; i < parts.length; i++)
            words.add(new TimedWord(i * 900L, (i + 1) * 900L, (i == 0 ? "" : " ") + parts[i]));
        long end = words.getLast().endMillis();
        var line = new LyricLine(0, end, text, words, "v1", false, null, null);
        var overlay = RelayLyricsClient.overlay();
        overlay.setLyrics(new LyricsDocument(List.of(line)));
        overlay.setPlayback(new PlaybackSnapshot("Smart layout fixture", "Lyrica", "", null,
                "fixture:smart-layout:" + stage, "Local fixture", stage < 10 ? end - 80 : (posterRevealedWords() - 1) * 900L + 430,
                60000, false,
                .65, false, "off", false, .4, 0, 110, .5, new double[0], Instant.now(), MusicCapabilities.unavailable()));
    }

    private static void applyStudio() {
        var p = RelayLyricsClient.preferences();
        var overlay = RelayLyricsClient.overlay();
        p.setLyricsFont(LyricsFont.MINECRAFT);
        p.setLyricsAnimations(true);
        p.setLyricsRomanization(false);
        p.setWorldLyricsVolumetric(true);
        p.setWorldLyricsSungOnly(false);
        p.setWorldLyricsReveal(WorldLyricsPresentation.Reveal.PHRASE_AND_WORD);
        p.setWorldLyricsStyle(WorldLyricsExperience.Style.SPICY);
        p.setWorldLyricsPosition(WorldLyricsSpace.Position.AROUND);
        p.setWorldLyricsTerrainLight(false);
        if (COMPOSITION) {
            p.setLyricaStudioEnabled(true);
            var script = dev.relaylyrics.client.studio.StudioScriptExamples.TYPELOCK_POSTER.script();
            var result = dev.relaylyrics.client.studio.LyricaStudioRuntime.applyScript(script);
            if (!result.ok()) throw new IllegalStateException(result.errorMessage());
        } else if (MOTION) {
            p.setLyricaStudioEnabled(true);
            var example = stage < 2 ? dev.relaylyrics.client.studio.StudioScriptExamples.ORBITAL_CREAM
                    : dev.relaylyrics.client.studio.StudioScriptExamples.COMET_NOTE;
            var res = dev.relaylyrics.client.studio.LyricaStudioRuntime.applyScript(example.script());
            if (!res.ok()) throw new IllegalStateException(res.errorMessage());
        } else if (STUDIO_EDITOR) {
            p.setLyricaStudioEnabled(true);
            String font = stage == 0 ? "minecraft" : "oswald";
            var res = dev.relaylyrics.client.studio.LyricaStudioRuntime.applyScript("""
                    scene.mode = "2d_fixed"
                    scene.distance = 6.5
                    scene.reposition = false
                    scene.see_through = true
                    scene.font_family = "%s"
                    word.color = "#FF27F1"
                    word.outline = true
                    word.outline_color = "#341440"
                    if word.state == "active":
                        word.color = "#FFF0AA"
                    """.formatted(font));
            if (!res.ok()) throw new IllegalStateException(res.errorMessage());
        } else if (stage == 0) {
            p.setLyricaStudioEnabled(false);
            dev.relaylyrics.client.studio.LyricaStudioRuntime.resetScript();
        } else {
            p.setLyricaStudioEnabled(true);
            var example = dev.relaylyrics.client.studio.StudioScriptExamples.at(stage - 1);
            var res = dev.relaylyrics.client.studio.LyricaStudioRuntime.applyScript(example.script());
            if (!res.ok()) {
                throw new IllegalStateException("Studio example failed to compile (" + example.name() + "): " + res.errorMessage());
            }
        }
        String[] wordsText = COMPOSITION ? switch (stage) {
            case 0 -> new String[]{"I", "just", "can't", "escape", "this", "feeling"};
            case 1 -> new String[]{"Tudo", "vira", "luz"};
            default -> new String[]{"A", "cidade", "se", "dobra", "quando", "o", "último", "trem", "atravessa", "a", "noite"};
        } : MOTION ? (stage < 2
                ? new String[]{"Luz", "em", "órbita"} : new String[]{"Levo", "o", "céu"})
                : STUDIO_EDITOR ? new String[]{"Studio", "Font", "Check"}
                : new String[]{ "The", "extraordinary", "music", "fills", "the", "midnight", "sky" };
        List<TimedWord> words = new ArrayList<>();
        long t = 0;
        for (int i = 0; i < wordsText.length; i++) {
            long dur = 900;
            words.add(new TimedWord(t, t + dur, (i == 0 ? "" : " ") + wordsText[i]));
            t += dur;
        }
        LyricLine lead = new LyricLine(0, t, String.join(" ", wordsText), words, "v1", false, null, null);
        overlay.setLyrics(new LyricsDocument(
                List.of(new LyricVocalGroup(lead.startMillis(), lead.endMillis(), lead, List.of(), LyricAlignment.NORMAL)),
                LyricsMetadata.unknown()));
        overlay.setPlayback(new PlaybackSnapshot("Studio QA", "Lyrica", "", null, "spotify:track:studio" + stage, "Local fixture",
                COMPOSITION ? t - 120 : MOTION ? (stage == 0 ? 370 : stage == 1 ? 1840 : 1250) : STUDIO_EDITOR ? 1250 : 2500, 60000, false, .65, false, "off", false, .4, 0, 110, .5, new double[0], Instant.now(), MusicCapabilities.unavailable()));
    }

    private static LyricLine phrase(String text,String agent,boolean background) {
        String[] parts=text.split(" ");List<TimedWord> words=new ArrayList<>();long end=0;
        for (int i=0;i<parts.length;i++) { long duration=i==0 ? 6000 : 700;words.add(new TimedWord(end,end+duration,(i==0 ? "" : " ")+parts[i]));end+=duration; }
        return new LyricLine(0,end,text,words,agent,background,null,null);
    }
    private static void apply() {
        if (SMART_LAYOUT) { applySmartLayout(); return; }
        if (VOLUME) { applyVolume(); return; }
        if (CAMERA_FOLLOW) { applyCameraFollow(); return; }
        if (STUDIO) { applyStudio(); return; }
        if (OBSTACLES) { applyObstacles(); return; }
        if (PRESENTATION) { applyPresentation(); return; }
        if (PLACEMENT) return;
        var p=RelayLyricsClient.preferences();var overlay=RelayLyricsClient.overlay();
        if (stage==11) {
            overlay.setPlayback(new PlaybackSnapshot("Spatial fixture","Lyrica","",null,"spotify:track:spatial10","Local fixture",
                    1900,60000,true,.65,false,"off",false,.4,0,110,.5,new double[0],Instant.now(),MusicCapabilities.unavailable()));
            return;
        }

        p.setLyricsFont(stage==4 ? LyricsFont.UNIFORM : LyricsFont.MINECRAFT);
        p.setLyricsFontWeight(stage==4 ? LyricsFontWeight.BOLD : LyricsFontWeight.REGULAR);
        p.setLyricsAnimations(true);p.setLyricsRomanization(false);
        p.setWorldLyricsVolumetric(true);
        p.setWorldLyricsStyle(stage==2 || stage==3 ? WorldLyricsExperience.Style.SCULPTED : WorldLyricsExperience.Style.SPICY);
        p.setWorldLyricsPosition(stage==1 || stage>=9 ? WorldLyricsSpace.Position.SKY : WorldLyricsSpace.Position.AROUND);
        p.setWorldLyricsTerrainLight(stage!=6 && stage!=8);
        WorldLyricsRenderer.probeFlight(stage>=9 ? new Vec3d(.35,-.06,1.0) : null,stage>=9);
        if (stage==6) { var server=MinecraftClient.getInstance().getServer();server.execute(() -> WorldLyricsRenderHook.probeCommand(server,"time set midnight")); }
        LyricLine lead=phrase(stage>=6 && stage<=8 ? "Ilumina os blocos do mundo" : stage==9 ? "Voa comigo" : stage==10
                ? "Atravessando o céu com uma frase muito maior que precisa de mais espaço para continuar acompanhando a nossa trajetória" : "Movimento faz parte da música","v1",false);
        List<LyricVocalGroup> groups=new ArrayList<>();
        groups.add(new LyricVocalGroup(lead.startMillis(),lead.endMillis(),lead,stage==5 ? List.of(phrase("Voz de fundo","v1",true)) : List.of(),LyricAlignment.NORMAL));
        if (stage==5) { var duet=phrase("Outra voz na canção","v2",false);groups.add(new LyricVocalGroup(duet.startMillis(),duet.endMillis(),duet,List.of(),LyricAlignment.OPPOSITE)); }
        overlay.setLyrics(new LyricsDocument(groups,LyricsMetadata.unknown()));
        overlay.setPlayback(new PlaybackSnapshot("Spatial fixture","Lyrica","",null,"spotify:track:spatial"+stage,"Local fixture",
                stage==2 ? 1300 : 1900,60000,false,.65,false,"off",false,.4,0,110,.5,new double[0],Instant.now(),MusicCapabilities.unavailable()));
    }
    private static void capture(MinecraftClient client) {
        Consumer<NativeImage> writer=image -> {
            try (image) {
                String version=FabricLoader.getInstance().getModContainer("minecraft").orElseThrow().getMetadata().getVersion().getFriendlyString();
                Path dir=Path.of(System.getProperty("lyrica.worldProbeOutput","build/world-spatial-qa")).toAbsolutePath().normalize();Files.createDirectories(dir);
                Path output=dir.resolve("world-"+version+"-"+STAGES[stage]+".png");image.writeTo(output);
                if (!VOLUME && !SMART_LAYOUT && !PRESENTATION && (stage==6 || stage==7)) {
                    var pixels=ImageIO.read(output.toFile());long sum=0,count=0;
                    for (int y=pixels.getHeight()*72/100;y<pixels.getHeight()*98/100;y++) for (int x=0;x<pixels.getWidth();x++) { int rgb=pixels.getRGB(x,y);sum+=(rgb>>16&255)+(rgb>>8&255)+(rgb&255);count+=3; }
                    double mean=sum/(double)count;
                    if (stage==6) { darkFloor=mean;darkFrame=pixels; }
                    else if (Boolean.getBoolean("lyrica.worldTerrainLightSelfTest")) {
                        double brightest=0;
                        // Lighting is local: compare a floor patch, rather than sky/ambient brightness across the whole view.
                        for (int y=pixels.getHeight()*56/100;y<pixels.getHeight()-64;y+=32) for (int x=0;x<pixels.getWidth()-64;x+=32) {
                            long change=0;
                            for (int py=y;py<y+64;py++) for (int px=x;px<x+64;px++) {
                                int a=darkFrame.getRGB(px,py),b=pixels.getRGB(px,py);
                                change+=(b>>16&255)+(b>>8&255)+(b&255)-(a>>16&255)-(a>>8&255)-(a&255);
                            }
                            brightest=Math.max(brightest,change/(64.0*64*3));
                        }
                        FanDroidMod.LOGGER.info("Ground framebuffer local light increase: {} (whole floor {} -> {})",brightest,darkFloor,mean);
                        if (brightest<.5) throw new IllegalStateException("No floor patch received visible light");
                    }
                }
                if (CAMERA_FOLLOW && stage == 5) {
                    var pixels = ImageIO.read(output.toFile());
                    long lyricPixels = 0;
                    for (int y = 0; y < pixels.getHeight(); y++) for (int x = 0; x < pixels.getWidth(); x++) {
                        int rgb = pixels.getRGB(x, y);
                        int red = rgb >> 16 & 255, green = rgb >> 8 & 255, blue = rgb & 255;
                        if (red > 140 && blue > 160 && blue - green >= 12 && red - green >= 7) lyricPixels++;
                    }
                    if (lyricPixels < 40) throw new IllegalStateException("No lyric pixels through the stone wall: " + lyricPixels);
                }
                if (STUDIO_EDITOR && stage < 3) {
                    var pixels = ImageIO.read(output.toFile());
                    long magenta = 0;
                    for (int y = 0; y < pixels.getHeight(); y++) {
                        for (int x = 0; x < pixels.getWidth(); x++) {
                            int rgb = pixels.getRGB(x, y);
                            if ((rgb >> 16 & 255) > 150 && (rgb >> 8 & 255) < 95 && (rgb & 255) > 140) magenta++;
                        }
                    }
                    if (magenta < 40) throw new IllegalStateException("Studio fixture lettering missing from " + output + ": " + magenta);
                    FanDroidMod.LOGGER.info("Studio framebuffer {}: {} visible lyric pixels", STAGES[stage], magenta);
                }
                FanDroidMod.LOGGER.info("Spatial world screenshot: {} ({}, distance={})",output,WorldLyricsRenderer.probeSummary(),WorldLyricsRenderer.probeAnchorDistance());
                if (++stage==STAGES.length) { FanDroidMod.LOGGER.info(VOLUME ? "Studio volume GL probe passed" : SMART_LAYOUT ? "Studio smart layout GL probe passed" : CAMERA_FOLLOW ? "Studio camera follow GL probe passed" : COMPOSITION ? "Studio phrase composition GL probe passed" : MOTION ? "Studio player motion GL probe passed" : STUDIO_EDITOR ? "Studio font and wall GL probe passed" : OBSTACLES ? "Obstacle recovery GL probe passed: forest, tunnel, new blocks, moving camera, paused recovery and near wall" : PRESENTATION ? "Cinematic presentation GL probe passed: five compositions, planar/volume, coexistence, future-word gate and fixed paused anchors" : "Spatial world GL probe passed: volumes, popup fonts, sides/sky, lighting and fixed anchors");client.scheduleStop();return; }
                ticks=0;
                if (!VOLUME && (!MOTION || stage != 3)) apply();
                capturePending=false;
            } catch (Exception error) { throw new IllegalStateException("Spatial screenshot failed",error); }
        };
        try {
            try { var method=ScreenshotRecorder.class.getMethod("takeScreenshot",net.minecraft.client.gl.Framebuffer.class);writer.accept((NativeImage)method.invoke(null,client.getFramebuffer())); }
            catch (NoSuchMethodException asynchronous) { ScreenshotRecorder.class.getMethod("takeScreenshot",net.minecraft.client.gl.Framebuffer.class,Consumer.class).invoke(null,client.getFramebuffer(),writer); }
        } catch (ReflectiveOperationException error) { throw new IllegalStateException("World screenshot failed",error); }
    }
}
