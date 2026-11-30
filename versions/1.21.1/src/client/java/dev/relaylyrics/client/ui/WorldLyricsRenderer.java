package dev.relaylyrics.client.ui;

import dev.relaylyrics.client.ClientPreferences;
import dev.relaylyrics.client.SungTextColor;
import dev.relaylyrics.client.CompatibilityManager;
import dev.relaylyrics.client.music.WorldLyricsExperience;
import dev.relaylyrics.client.music.WorldLyricsPresentation;
import dev.relaylyrics.client.music.WorldLyricsStage;
import dev.relaylyrics.client.music.WorldLyricsRecovery;
import dev.relaylyrics.client.music.WorldLyricsSpace;
import dev.relaylyrics.client.music.WorldLyricsLights;
import dev.relaylyrics.client.LyricsFont;
import dev.relaylyrics.client.LyricsFontWeight;
import dev.relaylyrics.client.RelayLyricsClient;
import dev.relaylyrics.client.WorldLyricsRenderHook;
import dev.relaylyrics.client.music.LyricsAnimation;
import dev.relaylyrics.client.music.LyricsRenderText;
import dev.relaylyrics.client.music.WorldLyricsPlan;
import dev.relaylyrics.client.music.WorldLyricsLayout;
import dev.relaylyrics.client.music.WorldLyricsLayout.ReadingFit;
import dev.relaylyrics.client.music.WorldLyricsDirector;
import dev.relaylyrics.client.music.WorldLyricsPlacement;
import dev.relaylyrics.client.music.WorldLyricsMotion;
import dev.relaylyrics.client.music.WorldLyricsContext;
import dev.relaylyrics.client.music.WorldLyricsSpatial;
import dev.relaylyrics.client.studio.LyricaStudioRuntime;
import dev.relaylyrics.client.studio.StudioCameraFollow;
import dev.relaylyrics.client.studio.StudioContext;
import dev.relaylyrics.client.studio.StudioPlayerMotion;
import dev.relaylyrics.client.studio.StudioOverrides;
import dev.relaylyrics.client.studio.StudioWorldPlacement;
import dev.relaylyrics.client.studio.StudioGroundPhysics;
import dev.relaylyrics.client.studio.StudioAdaptiveQuality;
import dev.relaylyrics.client.studio.StudioPlacementDebug;
import dev.relaylyrics.client.studio.StudioPlacementDebug.Reason;
import dev.relaylyrics.client.studio.StudioBillboard;
import dev.relaylyrics.client.studio.expression.ProceduralMath;
import dev.relaylyrics.protocol.lyrics.LyricLine;
import dev.relaylyrics.protocol.lyrics.LyricAlignment;
import dev.relaylyrics.protocol.lyrics.TimedWord;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.text.Text;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import org.joml.Quaternionf;

import java.util.*;

/** Local-only, fixed world anchors. Layout is rebuilt only when a line or font changes. */
public final class WorldLyricsRenderer {
    private static final double FORWARD_DISTANCE = 6.25;
    private static final float BASE_PIXEL_SCALE = .055F;
    private static final LinkedHashMap<LineKey, SceneLine> LINES = new LinkedHashMap<>();
    private static final WorldLyricsPlan.SceneState STATE = new WorldLyricsPlan.SceneState();
    private static WorldLyricsPlan.Interlude currentInterlude;
    private static Anchor interludeAnchor;
    private static String layoutStyle;
    private static Object fontStorage;
    private static Boolean wallMode;
    private static String anchorStyle;
    private static WorldLyricsDirector.Preset lastPreset;
    private static Anchor stageAnchor;
    private static Object timelineDocument;
    private static WorldLyricsExperience.Timeline timeline;
    private static WorldLyricsPresentation.Timeline presentation;
    private static List<WorldLyricsPresentation.Cue> visibleCues = List.of();
    private static int visibleWords;
    private static int recoveryCount;
    private static SceneLine placementOwner;
    private static Vec3d searchView;
    private static long placementSongTime;
    private static final WorldLyricsContext.Tracker MOTION = new WorldLyricsContext.Tracker();
    private static WorldLyricsContext.Snapshot context = WorldLyricsContext.Snapshot.STILL;
    private static final WorldLyricsSpatial.RayBudget RAYS = new WorldLyricsSpatial.RayBudget();
    private static final Map<RayKey, CachedRay> RAY_CACHE = new LinkedHashMap<>();
    private static final Map<Anchor, Boolean> PHYSICAL_CLEARANCE = new HashMap<>();
    private static long rayTick;
    private static int peakRaycasts, perspectiveConflicts;
    private static Anchor probeMotionAnchor;
    static Anchor probeMotionAnchor() { return probeMotionAnchor; }
    static List<Anchor> probeSubmittedAnchors() { return List.copyOf(PROBE_SUBMITTED); }
    static boolean probeGround() { return LINES.values().stream().flatMap(scene -> scene.groupAnchors.values().stream()).anyMatch(anchor -> anchor.ground); }
    static boolean probeFloorFlat() { return LINES.values().stream().flatMap(scene -> scene.groupAnchors.values().stream()).anyMatch(anchor -> anchor.ground && anchor.normalY > .99); }
    static int probeRaycasts() { return RAYS.used(); }
    static int probePeakRaycasts() { return peakRaycasts; }
    static int probePerspectiveConflicts() { return perspectiveConflicts; }
    private static final List<Anchor> PROBE_SUBMITTED = new ArrayList<>();
    private static final boolean TRACE_PLACEMENT = Boolean.getBoolean("lyrica.worldContextTrace");
    private static void tracePlacement(String result, Anchor anchor) {
        if (TRACE_PLACEMENT) dev.relaylyrics.FanDroidMod.LOGGER.info("World lyric placement {}: {}", result, anchor);
    }
    static List<Anchor> probePlacedAnchors() {
        return LINES.values().stream().flatMap(scene -> scene.groupAnchors.values().stream()).toList();
    }
    static int probeVisibleConflicts() {
        var client = MinecraftClient.getInstance();
        var view = viewpoint(client, WorldLyricsRenderHook.cameraPosition(client));
        var panels = PROBE_SUBMITTED.stream().map(anchor -> WorldLyricsSpatial.project(panel(anchor), view)).toList();
        int conflicts = 0;
        for (int i = 0; i < panels.size(); i++) for (int j = i + 1; j < panels.size(); j++)
            if (WorldLyricsSpatial.overlap(panels.get(i), panels.get(j), 0)) conflicts++;
        return conflicts;
    }
    static boolean probeConfined() { return confined; }
    static boolean probeCompact() { return LINES.values().stream().anyMatch(scene -> scene.compact); }
    static int probeRecoveryCount() { return recoveryCount; }
    static boolean probeReadable() { return !LINES.isEmpty() && LINES.values().stream().allMatch(scene -> scene.readable); }
    private static Map<String, WorldLyricsPresentation.Cue> lastOverrides;
    private static WorldLyricsPresentation.Intensity lastIntensity;
    private static WorldLyricsPresentation.Reveal lastReveal;
    private static long nextClearanceCheck, clearanceChangeAt;
    private static boolean confined;
    private static ReadingFit roomFit = ReadingFit.FULL, candidateFit = ReadingFit.FULL;
    private static ReadingFit distanceFit;
    private static final StudioWorldPlacement.FlightLatch GROUND_FLIGHT = new StudioWorldPlacement.FlightLatch();
    private static Object groundWorld;
    private static boolean groundFlight;
    private static StudioWorldPlacement.Ground groundPolicy;
    private static final Map<Anchor, Double> GROUND_HEIGHTS = new WeakHashMap<>();
    private static final Map<Anchor, double[]> GROUND_PROFILES = new WeakHashMap<>();
    private record FallClearanceKey(Anchor anchor, double height) { }
    private static final Map<FallClearanceKey, Double> FALL_CLEARANCE = new HashMap<>();
    private record WordSupportKey(Anchor anchor, int word, int page, double center, double halfWidth) { }
    private static final Map<RayKey, Double> GROUND_SUPPORT_CACHE = new HashMap<>();
    private static final double[] GROUND_DISTANCES = {1,.72,.48};
    private static final double[] GROUND_ANGLES = {0,-.30,.30,-.62,.62};
    // Center first: reject unsupported candidates before testing the outer footprint.
    private static final double[] GROUND_ALONG = {0,-1,1};
    private static final double[] GROUND_SIDES = {0,-.48,.48};
    private static final double[] FALL_RATIOS = {1,.5,.25};
    private static final Map<WordSupportKey, Double> WORD_SUPPORT = new HashMap<>();
    private record HandoffKey(String cue, long start, long end) { }
    private static final Map<HandoffKey, Anchor> HANDOFF_FROM = new HashMap<>();
    private record HandoffSweepKey(HandoffKey cue, Anchor from, Anchor to) { }
    private static final Map<HandoffSweepKey, Boolean> HANDOFF_SAFE = new HashMap<>();
    private static long groundHandoffAt;
    private static int groundChecks;
    private static int impactDraws;
    private static final StudioAdaptiveQuality ADAPTIVE_QUALITY = new StudioAdaptiveQuality();
    private static final StudioPlacementDebug PLACEMENT_DEBUG = new StudioPlacementDebug();
    private static StudioAdaptiveQuality.Tier adaptiveTier = StudioAdaptiveQuality.Tier.ULTRA;
    private static List<WorldLyricsPlan.WorldLine> visibleCache = List.of();
    private static long visibleAt = Long.MIN_VALUE;
    private static WorldLyricsExperience.Budget frameBudget;
    private static boolean safeRendering;
    private static long configureAt;
    private static StudioContext.SongContext activeSongContext = StudioContext.SongContext.EMPTY;
    private static String trackCache;
    private static Object trackIdentity;
    private static long trackRevision;
    private static long frameClock;
    private static int courseChanges;
    private static boolean cinematicActive;
    private static final WorldLyricsSpace.CinematicCamera CINEMATIC_CAMERA = new WorldLyricsSpace.CinematicCamera();
    private static final org.joml.Vector3f SCRATCH_PHRASE_POSITION = new org.joml.Vector3f();
    private static final Set<Integer> SCRATCH_DECORATED_WORDS = new HashSet<>();
    private static final Set<Integer> SCRATCH_IMPACTED_UNITS = new HashSet<>();
    private static final Map<Integer, Integer> SCRATCH_NEXT_CHAR_BY_WORD = new HashMap<>();
    private static long cinematicHandoffAt;
    private static int cinematicReframes;
    static int probeCinematicReframes() { return cinematicReframes; }
    static int probeCourseChanges() { return courseChanges; }
    private static int cinematicWorldFrames;
    static int probeCinematicFrames() { return cinematicWorldFrames; }
    private static Vec3d probeVelocity;
    private static boolean probeGliding;
    static void probeFlight(Vec3d velocity, boolean gliding) {
        if (!Boolean.getBoolean("lyrica.worldExperienceSelfTest")) throw new IllegalStateException("Opt-in probe only");
        probeVelocity=velocity; probeGliding=gliding;
    }
    private static boolean gliding(MinecraftClient client) {
        return !cinematicActive && (Boolean.getBoolean("lyrica.worldExperienceSelfTest") && probeGliding || WorldLyricsRenderHook.gliding(client.player));
    }
    static double probeAnchorDistance() { return LINES.values().stream().filter(scene -> scene.base != null).mapToDouble(scene -> scene.base.distance).findFirst().orElse(0); }
    static double probeTravelAlignment() {
        var client=MinecraftClient.getInstance();
        if (LINES.isEmpty()) return -1;
        Anchor anchor=LINES.values().iterator().next().base;
        return new Vec3d(anchor.x,anchor.y,anchor.z).subtract(WorldLyricsRenderHook.cameraPosition(client)).normalize().dotProduct(travel(client).normalize());
    }
    static int probeWordCount() { return visibleWords; }
    static boolean probeBackingBelowLead() {
        for (var scene : LINES.values()) {
            if (scene.lead == null || scene.lead.groupAnchors.isEmpty()) continue;
            Anchor lead = scene.lead.groupAnchors.lastEntry().getValue();
            if (scene.groupAnchors.values().stream().anyMatch(anchor -> anchor.y < lead.y
                    && Math.hypot(anchor.x - lead.x, anchor.z - lead.z) < lead.distance * .05)) return true;
        }
        return false;
    }
    static boolean probeFlat() { return drawnPieces > 0 && drawnMeshes == 0; }
    static String probeAnchors() { return LINES.values().stream().flatMap(scene -> scene.groupAnchors.values().stream()).map(Object::toString).sorted().toList().toString(); }
    static boolean probeHasVolume() { return drawnMeshes>0 && drawnHalos==0; }
    static boolean probeFontMatchesPopup() {
        var expected=PlatformTextStyles.withFont(Text.literal("X"),RelayLyricsClient.preferences().getLyricsFont().id()).getStyle().getFont();
        return LINES.values().stream().filter(line -> line.layout!=null).flatMap(line -> line.layout.drawn.stream())
                .flatMap(page -> page.rows.stream()).flatMap(row -> row.pieces.stream()).allMatch(piece -> piece.text.getStyle().getFont().equals(expected));
    }
    private static final WorldLyricsPresentation.PauseExit PAUSE_EXIT = new WorldLyricsPresentation.PauseExit();
    private static long lastDrawSongTime;
    private static boolean leavingForPause;
    private static double pauseProgress;

    private static int drawnPieces, drawnMeshes, drawnHalos, spicyMotionPieces;
    static int probeSpicyMotion() { return spicyMotionPieces; }
    static int probeGroups() { return LINES.values().stream().mapToInt(scene -> scene.groupAnchors.size()).sum(); }
    static boolean probeRotation() { return LINES.values().stream().filter(scene -> scene.layout != null).flatMap(scene -> scene.layout.groups.stream()).anyMatch(group -> Math.abs(group.rotationDegrees()) > 1); }
    static boolean verifyProbe(int expectedLines, boolean safe) { return LINES.size() >= expectedLines && drawnPieces > 0 && (!safe || drawnMeshes == 0); }
    static boolean probeWall() { return LINES.values().stream().flatMap(scene -> scene.groupAnchors.values().stream()).anyMatch(anchor -> anchor.wall); }
    static String probeSummary() { return "wall=" + probeWall() + ", lines=" + LINES.size() + ", groups=" + probeGroups() + ", spicy=" + probeSpicyMotion() + ", pieces=" + drawnPieces + ", meshes=" + drawnMeshes + ", halos=" + drawnHalos + ", compact=" + probeCompact() + ", readable=" + probeReadable() + ", recovery=" + recoveryCount + ", safe=" + safeRendering + ", quality=" + adaptiveTier + ", frameMs=" + ADAPTIVE_QUALITY.frameMs() + ", cpuMs=" + ADAPTIVE_QUALITY.cpuMs(); }


    private static Object travelWorld;
    private static Vec3d previousPlayerPosition;
    private static Vec3d playerTravelPerTick = Vec3d.ZERO;
    private static final LyricLine PREVIEW_LINE = new LyricLine(0, 15_000,
            "Letras fazem parte do mundo",
            List.of(new TimedWord(0, 3_000, "Letras"), new TimedWord(3_000, 6_000, "fazem"),
                    new TimedWord(6_000, 9_000, "parte"), new TimedWord(9_000, 12_000, "do"),
                    new TimedWord(12_000, 15_000, "mundo")), null, false, null, null);
    private static long previewStartedNanos;

    private WorldLyricsRenderer() { }

    /** Shows a timed sample in the current world even when no music is playing. */
    public static void previewCurrentPhrase() { clear(); previewStartedNanos = System.nanoTime(); }
    public static StudioAdaptiveQuality.Tier currentAdaptiveTier() { return adaptiveTier; }

    public static void tickPlayerMotion(MinecraftClient client) {
        if (client.player == null || client.world == null || !RelayLyricsClient.preferences().isWorldLyrics()) {
            clear(); STATE.clear(); timelineDocument=null; timeline=null; visibleCache=List.of();
            previousPlayerPosition = null; travelWorld = null; playerTravelPerTick = Vec3d.ZERO; MOTION.reset(); context = WorldLyricsContext.Snapshot.STILL;
            CINEMATIC_CAMERA.reset(); cinematicActive = false; cinematicHandoffAt = 0; return;
        }
        Vec3d position = new Vec3d(client.player.getX(), client.player.getY(), client.player.getZ());
        if (travelWorld == client.world && previousPlayerPosition != null) {
            Vec3d delta = position.subtract(previousPlayerPosition);
            if (delta.lengthSquared() > 64) { clear(); STATE.clear(); MOTION.reset(); context = WorldLyricsContext.Snapshot.STILL; playerTravelPerTick = client.player.getVelocity(); }
            else playerTravelPerTick = delta;
        } else playerTravelPerTick = client.player.getVelocity();
        if (travelWorld != client.world) {
            MOTION.reset(); context = WorldLyricsContext.Snapshot.STILL;
            nextClearanceCheck = clearanceChangeAt = 0;
            confined = false;
            roomFit = candidateFit = ReadingFit.FULL;
        }
        previousPlayerPosition = position; travelWorld = client.world;
    }

    private static Vec3d travel(MinecraftClient client) {
        if (cinematicActive) return Vec3d.ZERO;
        if (Boolean.getBoolean("lyrica.worldExperienceSelfTest") && probeVelocity!=null) return probeVelocity;
        return travelWorld == client.world && previousPlayerPosition != null ? playerTravelPerTick : client.player.getVelocity();
    }

    public static void render(MatrixStack matrices, VertexConsumerProvider consumers, Vec3d cameraPos) {
        if (CompatibilityManager.worldShadowPass()) return;
        var prefs = RelayLyricsClient.preferences();
        var debugClient = MinecraftClient.getInstance();
        PLACEMENT_DEBUG.begin(prefs.isWorldLyricsPlacementDebug() && prefs.isLyricsVisible() && prefs.isWorldLyrics()
                && debugClient.world != null && debugClient.player != null && matrices != null && consumers != null,
                System.nanoTime());
        if (!prefs.isLyricsVisible() || !prefs.isWorldLyrics()) {
            ADAPTIVE_QUALITY.reset();
            renderInternal(matrices,consumers,cameraPos);
            return;
        }
        long started = System.nanoTime();
        adaptiveTier = ADAPTIVE_QUALITY.update(prefs.getWorldLyricsQualityMode(),prefs.getWorldLyricsQuality(),started);
        particleFrameDt = lastParticleFrameNanos == 0L || started <= lastParticleFrameNanos
                ? 1.0 / 60.0
                : Math.clamp((started - lastParticleFrameNanos) / 1_000_000_000.0, 1.0 / 240.0, 1.0 / 15.0);
        lastParticleFrameNanos = started;
        boolean particleFrameOpened = dev.relaylyrics.client.studio.particles.LyricsParticleRuntime.isActive();
        if (particleFrameOpened) {
            dev.relaylyrics.client.studio.particles.LyricsParticleRuntime.beginRenderFrame();
        }
        try {
            renderInternal(matrices,consumers,cameraPos);
        } finally {
            if (particleFrameOpened) {
                dev.relaylyrics.client.studio.particles.LyricsParticleRuntime.endRenderFrame();
            }
            ADAPTIVE_QUALITY.recordCpu(System.nanoTime()-started);
        }
        if (PLACEMENT_DEBUG.enabled()) {
            PLACEMENT_DEBUG.publish(adaptiveTier.name(),ADAPTIVE_QUALITY.frameMs(),ADAPTIVE_QUALITY.cpuMs(),RAYS.used(),groundChecks,groundFlight);
            if (!usesAlwaysVisiblePass()) WorldLyricsOutline.drawPlacementDebug(matrices.peek().getPositionMatrix(),consumers,PLACEMENT_DEBUG,vector(cameraPos));
        }
    }
    private static void renderInternal(MatrixStack matrices, VertexConsumerProvider consumers, Vec3d cameraPos) {
        MinecraftClient client = MinecraftClient.getInstance();
        ClientPreferences preferences = RelayLyricsClient.preferences();
        LyricsOverlay overlay = RelayLyricsClient.overlay();
        // Auxiliary shader passes must not advance the scene from a light's camera.
        if (CompatibilityManager.worldShadowPass()) return;
        WorldLyricsFrameProbe.frame();
        if (!preferences.isLyricsVisible()) return;
        if (!preferences.isWorldLyrics() || overlay == null || client.player == null
                || client.world == null || matrices == null || consumers == null) {
            clear(); STATE.clear(); return;
        }
        if (!Objects.equals(wallMode, preferences.isWorldLyricsAutoWalls())) {
            clear(); wallMode = preferences.isWorldLyricsAutoWalls();
        }
        cinematicActive = CompatibilityManager.jiAfkCinematicActive();
        frameClock=System.nanoTime(); WorldLyricsLights.begin(client.world,frameClock);
        long tick = client.world.getTime();
        if (groundWorld != client.world) {
            RAYS.reset();
            GROUND_SUPPORT_CACHE.clear();
            RAY_CACHE.clear();
            PHYSICAL_CLEARANCE.clear();
            groundChecks = 0;
            rayTick = Long.MIN_VALUE;
        }
        if (tick != rayTick) {
            rayTick = tick;
            PHYSICAL_CLEARANCE.clear(); FALL_CLEARANCE.clear(); WORD_SUPPORT.clear(); GROUND_SUPPORT_CACHE.clear(); HANDOFF_SAFE.clear(); groundChecks = 0;
            RAY_CACHE.entrySet().removeIf(entry -> entry.getValue().tick > rayTick || rayTick - entry.getValue().tick > 4);
        }
        RAYS.beginTick(rayTick);
        impactDraws = 0;
        if (groundHandoffAt != 0 && frameClock - groundHandoffAt > 420_000_000L) {
            HANDOFF_FROM.clear(); HANDOFF_SAFE.clear(); groundHandoffAt = 0;
        }
        Vec3d actualVelocity = (Boolean.getBoolean("lyrica.worldExperienceSelfTest") && probeVelocity != null ? probeVelocity : cinematicActive ? Vec3d.ZERO : client.player.hasVehicle() ? client.player.getRootVehicle().getVelocity() : client.player.getVelocity()).multiply(20);
        context = MOTION.update(frameClock, new WorldLyricsContext.Input(actualVelocity.x, actualVelocity.y, actualVelocity.z,
                client.player.isOnGround(), client.player.isSneaking(), client.player.isSprinting(), client.player.isSwimming(),
                client.player.hasVehicle(), client.player.getAbilities().flying || gliding(client)));
        var sceneOverride = activeScene(preferences);
        if (groundWorld != client.world || groundPolicy != sceneOverride.ground()) {
            groundWorld = client.world; groundPolicy = sceneOverride.ground();
            GROUND_FLIGHT.reset(); groundFlight = false; clear();
        }
        boolean nextGroundFlight = groundPolicy != null && groundPolicy.switchesToSky()
                && GROUND_FLIGHT.update(client.player.getAbilities().flying || gliding(client), frameClock);
        if (nextGroundFlight != groundFlight) {
            var old = new HashMap<HandoffKey, Anchor>();
            for (var line : LINES.values()) {
                var layout = line.compact ? line.compactLayout : line.layout;
                if (layout == null || line.cue == null) continue;
                for (int i=0;i<layout.pages.size() && i<layout.groups.size();i++) {
                    var page = layout.pages.get(i);
                    Anchor a = line.compact ? line.compactAnchor : line.groupAnchors.get(layout.groups.get(i).index());
                    if (a != null && old.size()<64) old.put(new HandoffKey(line.cue.id(),page.startMillis(),page.endMillis()),a);
                }
            }
            groundFlight = nextGroundFlight;
            clear(); cinematicHandoffAt = frameClock;
            if (preferences.isLyricsAnimations() && !old.isEmpty()) {
                HANDOFF_FROM.putAll(old); groundHandoffAt = frameClock;
            }
        }
        var motion = groundPolicy == null ? sceneOverride.playerMotion() : null;
        boolean cameraFollowing = motion != null && motion.cameraFollowing();
        if (cameraFollowing != cameraFollowActive) {
            clear();
            cameraFollowActive = cameraFollowing;
        }
        // Ji owns the viewpoint. Reframe on entry, camera cuts/pans, and return to the player.
        Vec3d cameraLook = placementDirection(client);
        boolean cinematicActive = sceneOverride.cinematic() != null ? sceneOverride.cinematic() : preferences.isWorldLyricsCinematic();
        boolean repositionActive = repositionEnabled(preferences, sceneOverride);
        if (!cameraFollowing && repositionActive && CINEMATIC_CAMERA.update(cinematicActive, cameraPos.x, cameraPos.y, cameraPos.z,
                cameraLook.x, cameraLook.y, cameraLook.z, frameClock)) {
            clear(); STATE.clear(); cinematicHandoffAt = frameClock; cinematicReframes++;
        }
        var playback = overlay.worldPlayback();
        long elapsedPreview = (System.nanoTime() - previewStartedNanos) / 1_000_000;
        boolean preview = previewStartedNanos != 0 && elapsedPreview >= 0 && elapsedPreview <= 15_450;
        // Untimed text belongs in the scrollable popup; it cannot be placed at a musical moment.
        if (!preview && (overlay.isLyricsTransitionWaiting() || overlay.document() == null || overlay.document().metadata().syncMode()
                == dev.relaylyrics.protocol.lyrics.LyricsSyncMode.STATIC)) {
            clear(); STATE.clear(); return;
        }
        long now = preview ? elapsedPreview : playback.positionMillis();
        if (!Objects.equals(trackIdentity,playback.track()) || trackRevision != playback.revision()) {
            trackIdentity = playback.track(); trackRevision = playback.revision();
            trackCache = playback.track() + "|seek=" + playback.revision();
        }
        String track = preview ? "world-preview" : trackCache;
        boolean playing = preview || playback.playing();
        List<LyricLine> sourceLines = preview ? List.of(PREVIEW_LINE)
                : overlay.document() == null ? List.of() : overlay.document().lines();
        boolean reactive = false;
        Vec3d velocity = travel(client);
        if (STATE.update(client.world, preview ? PREVIEW_LINE : overlay.document(), track, now, playing, System.nanoTime(),
                client.player.isOnGround(), velocity.length() > .05 && (client.player.getAbilities().flying || gliding(client)),
                velocity.length(), reactive)) clear();
        // Placement fixtures intentionally freeze the audio clock. The pause fixture uses real pause behavior.
        boolean frozenFixture = Boolean.getBoolean("lyrica.worldExperienceSelfTest")
                && !Boolean.getBoolean("lyrica.worldPauseSelfTest");
        leavingForPause = !playing && !frozenFixture;
        pauseProgress = PAUSE_EXIT.progress(frameClock, !leavingForPause, preferences.isLyricsAnimations());
        if (leavingForPause) {
            drawnPieces = drawnMeshes = drawnHalos = spicyMotionPieces = visibleWords = 0;
            PROBE_SUBMITTED.clear();
            if (pauseProgress < 1) {
                for (var scene : LINES.values()) if (scene.layout != null && (cameraFollowing || scene.base != null))
                    renderLine(matrices, consumers, cameraPos, scene, lastDrawSongTime, preferences, STATE.reaction(false), false);
            }
            return;
        }
        lastDrawSongTime = now;
        if (LyricaStudioRuntime.renderEnabled(preferences) && LyricaStudioRuntime.renderEngine().hasPieceRules(true)) {
            var doc = preview ? null : overlay.document();
            var meta = doc == null ? null : doc.metadata();
            long songDuration = doc != null && !doc.lines().isEmpty() ? doc.lines().getLast().endMillis() : 0L;
            activeSongContext = new StudioContext.SongContext(
                    meta != null ? meta.trackKey() : track,
                    meta != null ? meta.title() : "",
                    meta != null ? meta.artist() : "",
                    meta != null ? meta.album() : "",
                    now, songDuration, playing);
        } else {
            activeSongContext = StudioContext.SongContext.EMPTY;
        }
        WorldLyricsDirector.Settings director = directorSettings(preferences);
        long configureNow = System.nanoTime();
        if (configureNow - configureAt >= 50_000_000L) {
            configureAt = configureNow;
            String anchors = preferences.getWorldLyricsStyle() + "|" + effectivePosition(preferences)
                    + "|" + preferences.getWorldLyricsDepth() + "|" + preferences.getWorldLyricsQuality()
                    + "|" + preferences.isWorldLyricsCinematic() + "|" + preferences.getWorldLyricsPresentationIntensity()
                    + "|" + preferences.getWorldLyricsReveal() + "|" + distanceRange(client, preferences)
                    + "|" + LyricaStudioRuntime.renderEnabled(preferences) + "|" + LyricaStudioRuntime.scriptRevision();
            if (!Objects.equals(anchors, anchorStyle)) { clear(); anchorStyle = anchors; }
            String style = preferences.getLyricsFont().id() + "|" + preferences.getGoogleFontFamily()
                    + "|" + preferences.getLyricsFontWeight() + "|" + preferences.isLyricsRomanization()
                    + "|" + overlay.fontLayoutRevision() + "|" + effectiveWorldSize(preferences)
                    + "|" + preferences.isWorldLyricsGeminiFont();
            if (!Objects.equals(style, layoutStyle) || fontStorage != client.textRenderer) {
                LINES.values().forEach(scene -> {
                    scene.layout = null;
                    scene.compactLayout = null;
                    scene.preparedIndex = -1;
                    scene.preparedAnchor = null;
                    scene.nextVisibilityCheck = 0;
                });
                WorldTextMesh.clear(); LyricsGlyphRasterizer.clearVerticalBounds(); layoutStyle = style; fontStorage = client.textRenderer;
            }
            safeRendering = false;
        }
        if (timelineDocument != overlay.document() || timeline == null) {
            timelineDocument = overlay.document(); timeline = new WorldLyricsExperience.Timeline(overlay.document());
            presentation = new WorldLyricsPresentation.Timeline(overlay.document());
            visibleAt = Long.MIN_VALUE;
        }
        // The session is updated by MusicService.tick(), never from a render pass.
        var overrides = preferences.getWorldLyricsDirection() == WorldLyricsPresentation.Direction.GEMINI
                && RelayLyricsClient.music() != null ? RelayLyricsClient.music().geminiLyrics().overrides()
                : Map.<String, WorldLyricsPresentation.Cue>of();
        if (Boolean.getBoolean("lyrica.worldPresentationSelfTest")) {
            var demo = new LinkedHashMap<String, WorldLyricsPresentation.Cue>();
            var composition = WorldLyricsPresentation.Composition.valueOf(System.getProperty("lyrica.worldComposition", "PROGRESSIVE"));
            for (var original : presentation.cues()) {
                var example = WorldLyricsPresentation.demonstration(original.source(), composition);
                demo.put(original.id(), new WorldLyricsPresentation.Cue(original.id(), example.source(), example.composition(),
                        example.region(), example.entrance(), example.volumetric(), example.holdMillis(), example.accents(), example.groupEnds()));
            }
            overrides = demo;
        }
        var reveal = studioReveal(preferences, sceneOverride);
        if (!cameraFollowing) updateRoomClearance(client, cameraPos);
        if (lastReveal != reveal) {
            clear();
            lastReveal = reveal;
        }
        var grouping = activeScene(preferences).grouping();
        boolean wordOnly = grouping != null ? grouping == StudioWorldPlacement.Grouping.WORD
                : reveal == WorldLyricsPresentation.Reveal.WORD_BY_WORD;
        boolean sequential = grouping != null ? grouping == StudioWorldPlacement.Grouping.WORD
                || grouping == StudioWorldPlacement.Grouping.SHORT || grouping == StudioWorldPlacement.Grouping.MEDIUM
                : wordOnly || reveal == WorldLyricsPresentation.Reveal.READING_LINE;
        boolean animateReading = preferences.isLyricsAnimations();
        double readingSpeed = sceneOverride.transitionSpeed() != null ? sceneOverride.transitionSpeed() : preferences.getWorldLyricsAnimationSpeed();
        long wordTail = animateReading ? WorldLyricsPresentation.readingTailMillis(true, readingSpeed) : 0;
        var effectiveIntensity = sceneOverride.intensity() != null ? sceneOverride.intensity() : preferences.getWorldLyricsPresentationIntensity();
        if (visibleAt == Long.MIN_VALUE || now < visibleAt || now - visibleAt >= 25
                || overrides != lastOverrides || lastIntensity != effectiveIntensity) {
            visibleAt = now; lastOverrides = overrides; lastIntensity = effectiveIntensity;
            visibleCues = presentation.visible(now, overrides, lastIntensity);
        }
        if (preview) {
            var sample = new WorldLyricsPlan.WorldLine(PREVIEW_LINE, LyricAlignment.NORMAL, false);
            var cue = WorldLyricsPresentation.demonstration(sample, WorldLyricsPresentation.Composition.PROGRESSIVE);
            String demo = System.getProperty("lyrica.worldComposition", "");
            if (!demo.isEmpty()) {
                try { cue = WorldLyricsPresentation.demonstration(sample, WorldLyricsPresentation.Composition.valueOf(demo)); }
                catch (IllegalArgumentException ignored) { }
            }
            visibleCues = List.of(new WorldLyricsPresentation.Cue(cue.id(), cue.source(), cue.composition(),
                    cue.region(), cue.entrance(), cue.volumetric(), 450, cue.accents(), cue.groupEnds(), cue.look()));
        }
        var frameCues = sequential ? visibleCues.stream()
                .filter(cue -> cue.source().line().startMillis() <= now && now - cue.source().line().endMillis() < wordTail)
                .sorted(Comparator.comparing((WorldLyricsPresentation.Cue cue) -> cue.source().line().endMillis() <= now)
                        .thenComparing(cue -> cue.source().backing())
                        .thenComparing(Comparator.comparingLong((WorldLyricsPresentation.Cue cue) -> cue.source().line().startMillis()).reversed()))
                .limit(1).toList() : visibleCues;
        List<WorldLyricsPlan.WorldLine> visible = frameCues.stream().map(WorldLyricsPresentation.Cue::source).toList();
        visibleWords = 0;
        drawnPieces = drawnMeshes = drawnHalos = spicyMotionPieces = 0;
        PROBE_SUBMITTED.clear();
        var effectiveQuality = sceneOverride.quality() != null ? sceneOverride.quality() : preferences.getWorldLyricsQuality();
        frameBudget = new WorldLyricsExperience.Budget(
                preferences.getWorldLyricsQualityMode() == StudioAdaptiveQuality.Mode.MANUAL ? effectiveQuality : adaptiveTier.cap(effectiveQuality), safeRendering);
        Set<LineKey> keys = new HashSet<>();
        for (var line : visible) keys.add(key(line));
        LINES.entrySet().removeIf(entry -> {
            var scene = entry.getValue();
            if (keys.contains(entry.getKey())) return false;
            if (scriptExitRunning(scene, now, preferences)) return false;
            if (scene.scriptExitUntil != Long.MIN_VALUE && now >= scene.scriptExitUntil) return true;
            if (cameraFollowing) {
                return !animateReading || scene.layout == null || now < scene.cue.source().line().endMillis()
                        || now >= scene.cue.visibleUntil();
            }
            if (scene.fit != ReadingFit.FULL) return !animateReading || scene.layout == null || scene.groupAnchors.isEmpty()
                    || now - Math.min(scene.wordsStopAt, scene.cue.source().line().endMillis()) >=
                            WorldLyricsPresentation.readingTailMillis(scene.fit == ReadingFit.WORD, readingSpeed);
            if (!preferences.isLyricsAnimations() || scene.layout == null || scene.base == null
                    || now < scene.cue.source().line().endMillis() || now >= scene.cue.visibleUntil()) return true;
            if (scene.yieldedAt == Long.MIN_VALUE) scene.yieldedAt = now;
            return now - scene.yieldedAt >= studioYieldWindowMs(preferences);
        });
        for (var scene : LINES.values()) pruneGroupAnchors(scene, now, animateReading, readingSpeed);
        var priority = Comparator.comparingInt((WorldLyricsPresentation.Cue cue) -> cue.source().line().endMillis() <= now
                ? 2 : cue.source().backing() ? 1 : 0);
        Boolean openSky = null;
        for (var cue : frameCues.stream().sorted(priority).toList()) {
            var planned = cue.source();
            LineKey key = key(planned);
            SceneLine scene = LINES.get(key);
            if (scene == null) {
                var selected = composition(planned.line(), planned.backing(), false, director, lastPreset);
                double distance = readingDistance(planned.line(), now, selected, director);
                scene = new SceneLine(null, 0, selected, now, new PhraseBounds(1, 1), 15);
                if (openSky == null) openSky = groundPolicy != null ? groundFlight : !cameraFollowing && openSkyView(client, cameraPos, preferences);
                scene.openSky = openSky && !planned.backing() && !Boolean.getBoolean("lyrica.worldPresentationSelfTest");
                scene.requestedDistance = cameraFollowing ? motion.cameraFollowDistance()
                        : scene.openSky ? distanceRange(client, preferences).maximum() : distance;
                if (!preview) scene.wordsStopAt = presentation.nextLeadStart(planned.line().startMillis());
                scene.cue = Boolean.getBoolean("lyrica.worldPresentationSelfTest") && !wordOnly
                        ? cue : WorldLyricsPresentation.withReveal(cue, reveal);
                if (LyricaStudioRuntime.renderEnabled(preferences)) {
                    var studioEngine = LyricaStudioRuntime.renderEngine();
                    if (studioEngine.hasCueRules(true)) {
                        var lineCtx = new StudioContext.LineContext(
                                scene.cue.id(), planned.line().text(),
                                planned.line().startMillis(), planned.line().endMillis(), now,
                                planned.backing(), WorldLyricsPlan.tokens(planned.line(), false).size(),
                                scene.requestedDistance, scene.openSky, preferences.isWorldLyricsCinematic(), "line",
                                groundContext(client, null, sceneOverride));
                        var cueOverride = studioEngine.evaluateCue(true, lineCtx);
                        scene.studioSettings = cueOverride.scene();
                        if (!cueOverride.isEmpty()) {
                            scene.cue = cueOverride.applyTo(scene.cue);
                            if (!cameraFollowing && cueOverride.distance() != null) {
                                scene.requestedDistance = distanceRange(client, preferences).clamp(cueOverride.distance());
                            }
                        }
                    }
                }
                long scriptOverlap = LyricaStudioRuntime.renderEnabled(preferences) && preferences.isLyricsAnimations()
                        ? LyricaStudioRuntime.renderEngine().transitionOverlapMillis(true) : 0;
                if (scene.cue.holdMillis() < scriptOverlap) {
                    var oldCue = scene.cue;
                    scene.cue = new WorldLyricsPresentation.Cue(oldCue.id(), oldCue.source(), oldCue.composition(),
                            oldCue.region(), oldCue.entrance(), oldCue.volumetric(), scriptOverlap,
                            oldCue.accents(), oldCue.groupEnds(), oldCue.look());
                }
                var cueSettings = scene.studioSettings;
                if (!cameraFollowing && !planned.backing() && !Boolean.getBoolean("lyrica.worldPresentationSelfTest")
                        && effectivePosition(preferences) == WorldLyricsSpace.Position.SKY
                        && openSkyView(client, cameraPos, preferences)) {
                    scene.openSky = true;
                    scene.requestedDistance = distanceRange(client, preferences).maximum();
                }
                if (animateReading && LyricaStudioRuntime.renderEnabled(preferences)) {
                    long tail = LyricaStudioRuntime.renderEngine().scriptExitTailMillis(true,
                            WorldLyricsPlan.wordTokens(planned.line(), false).size(),
                            planned.line().text().codePointCount(0, planned.line().text().length()),
                            Math.max(1L, planned.line().endMillis() - planned.line().startMillis()));
                    if (tail > 0) {
                        scene.scriptExitUntil = planned.line().endMillis() + tail;
                        var oldCue = scene.cue;
                        long hold = Math.max(oldCue.holdMillis(), tail + WorldLyricsPresentation.FADE_MILLIS);
                        scene.cue = new WorldLyricsPresentation.Cue(oldCue.id(), oldCue.source(), oldCue.composition(),
                                oldCue.region(), oldCue.entrance(), oldCue.volumetric(), hold,
                                oldCue.accents(), oldCue.groupEnds(), oldCue.look());
                    }
                }
                boolean composed = Boolean.TRUE.equals(cueSettings.compose()) || cueSettings.studioReveal() != null
                        || reveal == WorldLyricsPresentation.Reveal.WHOLE_LINE
                        || reveal == WorldLyricsPresentation.Reveal.PHRASE_AND_WORD
                                && LyricaStudioRuntime.renderEngine().hasPhraseTransforms(LyricaStudioRuntime.renderEnabled(preferences))
                        || cueSettings.playerMotion() != null && cueSettings.playerMotion().mode() == StudioPlayerMotion.Mode.CIRCLE;
                if (cueSettings.grouping() != null) {
                    var requestedGrouping = cueSettings.grouping();
                    var line = planned.line();
                    scene.fit = requestedGrouping.fit(scene.requestedDistance, distanceFit, roomFit,
                            WorldLyricsPlan.wordTokens(line, false).size(), line.endMillis() - line.startMillis());
                    if (!planned.backing()) distanceFit = scene.fit;
                    scene.fitLocked = requestedGrouping != StudioWorldPlacement.Grouping.ADAPTIVE;
                    scene.cue = WorldLyricsPresentation.withReveal(scene.cue, scene.fit == ReadingFit.WORD
                            ? WorldLyricsPresentation.Reveal.WORD_BY_WORD : WorldLyricsPresentation.Reveal.PHRASE_AND_WORD);
                } else if (composed && !wordOnly) {
                    scene.cue = WorldLyricsPresentation.withReveal(scene.cue, WorldLyricsPresentation.Reveal.PHRASE_AND_WORD);
                    scene.fit = ReadingFit.FULL;
                    scene.fitLocked = true;
                } else if (scene.cue.composition() == WorldLyricsPresentation.Composition.WORD_BY_WORD) {
                    scene.fit = ReadingFit.WORD;
                } else if (reveal == WorldLyricsPresentation.Reveal.READING_LINE) {
                    scene.fit = ReadingFit.SHORT;
                    scene.fitLocked = true;
                } else if (!cameraFollowing && scene.cue.composition() == WorldLyricsPresentation.Composition.COEXIST
                        && !Boolean.getBoolean("lyrica.worldPresentationSelfTest")) {
                    ReadingFit fit = ReadingFit.atDistance(distance, distanceFit);
                    if (!planned.backing() && now < planned.line().endMillis()) distanceFit = fit;
                    scene.fit = fit.limitTo(roomFit).limitTo(ReadingFit.MEDIUM);
                }
                if (scene.openSky && cueSettings.grouping() == null) {
                    if (!composed && scene.fit != ReadingFit.WORD && reveal != WorldLyricsPresentation.Reveal.READING_LINE)
                        scene.fit = ReadingFit.openSky(WorldLyricsPlan.wordTokens(planned.line(), false));
                    scene.fitLocked = true;
                }
                LINES.put(key, scene);
            }
            var lead = presentation.leadFor(planned);
            var leadScene = lead != null && lead.line().startMillis() <= now && now < lead.line().endMillis()
                    ? LINES.get(key(lead)) : null;
            if (!cameraFollowing && leadScene != null && leadScene.groupAnchors.isEmpty()) leadScene = null;
            if (groundPolicy != null) leadScene = null;
            if (leadScene != null && scene.lead != leadScene && scene.fit == ReadingFit.FULL) {
                scene.groupAnchors.clear();
                scene.compactAnchor = null;
                scene.observedGroups = Set.of();
                scene.nextVisibilityCheck = 0;
                scene.recovery.reset();
            }
            if (leadScene != null) scene.lead = leadScene;
            if (scene.layout == null) {
                scene.layout = layout(planned.line(), preferences, scene.requestedDistance, scene.cue, false, scene.layoutContext, scene.frozenGroups, scene.fit, scene.openSky);
                scene.activePage = WorldLyricsPlacement.pageIndex(scene.layout.pages, now);
            }
            if (playing && !scene.layout.pages.isEmpty()) {
                // Timed pages share the phrase placement until its current view becomes unreadable.
                scene.activePage = WorldLyricsPlacement.pageIndex(scene.layout.pages, now);
                // Anchors stay fixed until this phrase leaves the scene.
            }
            renderLine(matrices, consumers, cameraPos, scene, now, preferences, STATE.reaction(reactive), true);
        }
        for (var entry : LINES.entrySet()) {
            if (!keys.contains(entry.getKey()))
                renderLine(matrices, consumers, cameraPos, entry.getValue(), now, preferences, STATE.reaction(reactive), entry.getValue().fit == ReadingFit.FULL);
        }
        var gap = cameraFollowing || preview || !visible.isEmpty() || !LINES.isEmpty() ? null : timeline.interlude(now);
        if (visible.isEmpty() && gap != null && gap.visibility(now) > .01) {
            if (!gap.equals(currentInterlude) || interludeAnchor == null) {
                currentInterlude = gap;
                var calm = new WorldLyricsDirector.Composition(WorldLyricsDirector.Preset.LANDSCAPE,
                        WorldLyricsDirector.Placement.FRONT, WorldLyricsDirector.Entrance.DISSOLVE,
                        WorldLyricsDirector.Motion.BREATHE, 0, 0, 0, false, 1, 0);
                try { interludeAnchor = createAnchor(client, cameraPos, 1, preferences, calm,
                        WorldLyricsDirector.readingDistance(STATE.blocksPerSecond(), 2, STATE.flying(), false, director),
                        new PhraseBounds(1.5, 1)); } catch (DeferredSearch ignored) { /* Continue next tick. */ }
            }
            if (interludeAnchor != null) renderInterlude(matrices, consumers, cameraPos, gap, now, preferences);
        } else { currentInterlude = null; interludeAnchor = null; }
        if (cinematicActive && drawnPieces > 0) cinematicWorldFrames++;
        if (dev.relaylyrics.client.studio.particles.LyricsParticleRuntime.isActive()
                && dev.relaylyrics.client.studio.particles.LyricsParticleRuntime.pool().activeCount() > 0) {
            var camFwd = WorldLyricsRenderHook.cameraForward(client);
            var camUp = WorldLyricsRenderHook.cameraUp(client);
            var camRight = new WorldLyricsSpatial.Vector(camFwd.x, camFwd.y, camFwd.z)
                    .cross(new WorldLyricsSpatial.Vector(camUp.x, camUp.y, camUp.z)).normalized();
            var camUpVec = new WorldLyricsSpatial.Vector(camUp.x, camUp.y, camUp.z).normalized();
            WorldLyricsOutline.drawCustomParticles(matrices.peek().getPositionMatrix(), consumers,
                    dev.relaylyrics.client.studio.particles.LyricsParticleRuntime.pool(),
                    vector(cameraPos), camRight, camUpVec);
        }
    }

    private static final Set<String> SMART_LAYOUT_CUES = new HashSet<>();
    private static final StudioCameraFollow CAMERA_FOLLOW = new StudioCameraFollow();
    private static long lastParticleFrameNanos;
    private static double particleFrameDt = 1.0 / 60.0;
    private static boolean cameraFollowActive;
    private static final Map<String, double[]> MORPH_PREV_WORD_POS = new HashMap<>();
    private static final Map<String, double[]> MORPH_CUR_WORD_POS = new HashMap<>();
    private static String morphLastLineId = "";
    private static long morphLastLineStart = Long.MIN_VALUE;
    private static double playerMotionHeading = Double.NaN;

    private static void clear() {
        if (PLACEMENT_DEBUG.enabled()) PLACEMENT_DEBUG.clear();
        CAMERA_FOLLOW.reset();
        MORPH_PREV_WORD_POS.clear(); MORPH_CUR_WORD_POS.clear();
        morphLastLineId = ""; morphLastLineStart = Long.MIN_VALUE;
        playerMotionHeading = Double.NaN;
        distanceFit = null;
        LINES.clear(); GROUND_HEIGHTS.clear(); GROUND_PROFILES.clear(); FALL_CLEARANCE.clear(); WORD_SUPPORT.clear(); GROUND_SUPPORT_CACHE.clear();
        HANDOFF_FROM.clear(); HANDOFF_SAFE.clear(); groundHandoffAt = 0;
        RAY_CACHE.clear(); PHYSICAL_CLEARANCE.clear(); currentInterlude = null; interludeAnchor = null; lastPreset = null; stageAnchor = null; visibleAt = Long.MIN_VALUE;
    }
    private static LineKey key(WorldLyricsPlan.WorldLine value) {
        return new LineKey(value.line(), value.backing());
    }

    private static WorldLyricsDirector.Settings directorSettings(ClientPreferences p) {
        return new WorldLyricsDirector.Settings(false, WorldLyricsDirector.Preset.SIGN,
                Set.of(WorldLyricsDirector.Preset.SIGN), WorldLyricsDirector.Variation.LOW,
                7, 256, 1, 0, 0, p.getWorldLyricsDepth(), p.getWorldLyricsAnimationIntensity(),
                1, false, p.getWorldLyricsQuality());
    }

    private static double readingDistance(LyricLine line, long now, WorldLyricsDirector.Composition composition,
                                          WorldLyricsDirector.Settings settings) {
        var tokens = WorldLyricsPlan.tokens(line, false);
        double seconds = Math.min(2.5, Math.max(.35, (line.endMillis() - now) / 1000.0));
        if (WorldLyricsPlan.hasWordTiming(line) && !tokens.isEmpty()) {
            int words = 0; long end = tokens.getFirst().endMillis();
            for (var token : tokens) {
                if (token.endMillis() < now) continue;
                if (token.startsWord() && ++words > 3) break;
                end = token.endMillis();
            }
            seconds = Math.max(.35, (end - now) / 1000.0);
        }
        return context.readingDistance(seconds,
                distanceRange(MinecraftClient.getInstance(), RelayLyricsClient.preferences()), RelayLyricsClient.preferences().getWorldLyricsDistanceSensitivity());
    }

    private static WorldLyricsSpace.DistanceRange distanceRange(MinecraftClient client, ClientPreferences preferences) {
        var scene = activeScene(preferences);
        double min = scene.distanceMin() != null ? scene.distanceMin()
                : (Boolean.TRUE.equals(scene.spawnNear()) ? 2.5 : preferences.getWorldLyricsMinimumDistance());
        double max = scene.distanceMax() != null ? scene.distanceMax()
                : (Boolean.TRUE.equals(scene.spawnNear()) ? 5.5 : preferences.getWorldLyricsMaximumDistance());
        if (max < min) max = min + 1.0;
        return WorldLyricsSpace.placementRange(min, max, Math.max(24, client.options.getViewDistance().getValue() * 14));
    }

    // Render-thread scope: overlapping cues must not inherit the last evaluated cue's settings.
    private static StudioOverrides.SceneSettings renderingSceneSettings;

    private static StudioOverrides.SceneSettings activeScene(ClientPreferences preferences) {
        if (renderingSceneSettings != null) return renderingSceneSettings;
        if (preferences == null || !LyricaStudioRuntime.renderEnabled(preferences)) return StudioOverrides.SceneSettings.EMPTY;
        return LyricaStudioRuntime.renderEngine().activeSceneSettings(true);
    }

    private static Vec3d atDistance(Vec3d camera, Vec3d center, double distance) {
        return camera.add(center.subtract(camera).normalize().multiply(distance));
    }

    private static Vec3d placementDirection(MinecraftClient client) {
        Vec3d look = searchDirection(client);
        Vec3d movement = travel(client);
        if (gliding(client) && movement.length() > .05) return movement.normalize();
        if (movement.length() > .1 && look.dotProduct(movement.normalize()) > .4)
            return look.multiply(.7).add(movement.normalize().multiply(.3)).normalize();
        return look;
    }

    private static boolean reusable(MinecraftClient client, Vec3d camera, Anchor anchor) {
        Vec3d to = new Vec3d(anchor.x, anchor.y, anchor.z).subtract(camera);
        return to.length() >= Math.max(2.5, anchor.distance * .45) && to.length() <= anchor.distance * 1.8
                && to.normalize().dotProduct(placementDirection(client)) > .55 && freePanel(client, camera, anchor);
    }

    private static void keepReadingHorizon(MinecraftClient client, Vec3d camera, SceneLine scene,
                                           LyricLine line, long now, WorldLyricsDirector.Settings settings,
                                           boolean animate) {
        if (scene.base.wall || scene.base.ground) return;
        Anchor previous = scene.base;
        long pageEnd = Math.min(line.endMillis(), scene.layout.pages.get(scene.activePage).endMillis());
        // Simultaneous voices share one decision, including at different timed page boundaries.
        for (var entry : LINES.entrySet()) {
            SceneLine sibling = entry.getValue();
            if (sibling.base != previous || sibling.layout == null || sibling.layout.pages.isEmpty()) continue;
            int page = WorldLyricsPlacement.pageIndex(sibling.layout.pages, now);
            pageEnd = Math.max(pageEnd, Math.min(entry.getKey().line().endMillis(),
                    sibling.layout.pages.get(page).endMillis()));
        }
        double remaining = (pageEnd - now) / 1000.0;
        Vec3d toAnchor = new Vec3d(previous.x, previous.y, previous.z).subtract(camera);
        double ahead = toAnchor.length();
        double closingSpeed = ahead > 0 ? travel(client).dotProduct(toAnchor.multiply(1 / ahead)) * 20 : 0;
        double movementSpeed = travel(client).length() * 20;
        var relocation = scene.relocation.evaluate(now, ahead, previous.distance, closingSpeed,
                movementSpeed, remaining, (now - scene.anchoredAt) / 1000.0, STATE.flying(),
                scene.from != null && now - scene.moveStartedAt < scene.moveDuration);
        if (relocation == WorldLyricsSpace.Relocation.KEEP) return;
        boolean courseChanged = relocation == WorldLyricsSpace.Relocation.TURN;
        scene.relocation.attempted(now);
        double target = readingDistance(line,now,scene.composition,settings);
        // Move only when the current reading runway is nearly exhausted.
        Anchor replacement = createAnchor(client, camera, previous.bands, RelayLyricsClient.preferences(),
                scene.composition, target, scene.bounds);
        if (replacement == null) return;
        if (!courseChanged && replacement.distance <= ahead + Math.max(8, closingSpeed * .45)) return;
        Anchor displayed = scene.display(now, animate);
        double span = new Vec3d(displayed.x, displayed.y, displayed.z)
                .distanceTo(new Vec3d(replacement.x, replacement.y, replacement.z));
        long duration = Math.round(Math.clamp(Math.min(Math.min(300 + span * (STATE.flying() ? 5 : 12),
                (pageEnd - now) * .55), closingSpeed > 0 ? ahead / closingSpeed * 800 : 850),
                300, STATE.flying() ? 850 : 1100));
        double rise = animate && !courseChanged ? relocationRise(client, displayed, replacement, scene.composition.depth()) : 0;
        if (animate && !courseChanged && !clearRelocationPath(client, displayed, replacement, rise)) {
            return;
        }
        scene.relocation.placed();
        if (courseChanged) courseChanges++;
        if (stageAnchor == previous) stageAnchor = replacement;
        for (SceneLine sibling : LINES.values()) if (sibling.base == previous) {
            sibling.from = animate && !courseChanged ? sibling.display(now, true) : null;
            sibling.handoffAt = courseChanged ? System.nanoTime() : 0;
            sibling.base = replacement;
            sibling.moveStartedAt = now;
            sibling.moveDuration = duration;
            sibling.moveRise = rise;
            sibling.anchoredAt = now;
            sibling.worldLight = Math.clamp(client.world.getLightLevel(
                    BlockPos.ofFloored(replacement.x, replacement.y, replacement.z)), 0, 15);
        }
    }

    /** A few terrain checks at relocation time keep the moving phrase above intervening ground. */
    private static double relocationRise(MinecraftClient client, Anchor from, Anchor to, double depth) {
        double rise = 0;
        for (double t : new double[]{.25, .5, .75}) {
            Anchor sample = interpolateAnchor(from, to, t, 0);
            Vec3d point = new Vec3d(sample.x, sample.y, sample.z);
            Vec3d right = new Vec3d(sample.rightX, 0, sample.rightZ);
            Vec3d safe = liftAboveGround(client, point, right, sample.distance, sample.height, depth);
            rise = Math.max(rise, (safe.y - point.y) / Math.sin(Math.PI * t));
        }
        return rise;
    }

    private static boolean clearRelocationPath(MinecraftClient client, Anchor from, Anchor to, double rise) {
        // Probe once per attempted move, including both edges. Never move the text through a wall.
        for (double side : new double[]{-.35, 0, .35}) {
            Vec3d previous = null;
            for (int step = 0; step <= 6; step++) {
                double t = step / 6.0;
                Anchor sample = interpolateAnchor(from, to, t, rise);
                Vec3d point = new Vec3d(sample.x + sample.rightX * sample.width * side + sample.normalX * .25,
                        sample.y + sample.normalY * .25,
                        sample.z + sample.rightZ * sample.width * side + sample.normalZ * .25);
                if (previous != null && ray(client, previous, point).getType() == HitResult.Type.BLOCK) return false;
                previous = point;
            }
        }
        return true;
    }

    private static WorldLyricsDirector.Composition composition(LyricLine line, boolean backing, boolean wall,
                                                                WorldLyricsDirector.Settings settings,
                                                                WorldLyricsDirector.Preset previous) {
        ClientPreferences p = RelayLyricsClient.preferences();
        return WorldLyricsExperience.composition(p.getWorldLyricsStyle(), wall, p.getWorldLyricsQuality(), p.getWorldLyricsDepth());
    }

    private static WorldLyricsDirector.Composition compatibleComposition(Anchor anchor, Vec3d camera,
                                                                          WorldLyricsDirector.Composition selected) {
        return selected;
    }

    private static Layout layout(LyricLine line, ClientPreferences preferences, double distance, WorldLyricsPresentation.Cue cue) {
        return layout(line, preferences, distance, cue, false);
    }

    private static Layout layout(LyricLine line, ClientPreferences preferences, double distance, WorldLyricsPresentation.Cue cue, boolean compact) {
        return layout(line, preferences, distance, cue, compact, context, List.of(), ReadingFit.FULL, false);
    }

    private static Layout layout(LyricLine line, ClientPreferences preferences, double distance, WorldLyricsPresentation.Cue cue,
                                 boolean compact, WorldLyricsContext.Snapshot grouping, List<WorldLyricsStage.Group> frozen, ReadingFit fit,
                                 boolean openSky) {
        TextRenderer renderer = MinecraftClient.getInstance().textRenderer;
        boolean romanized = preferences.isLyricsRomanization() && LyricsRenderText.hasRomanization(line);
        boolean wordOnly = fit == ReadingFit.WORD;
        boolean limited = fit != ReadingFit.FULL;
        var sceneSettings = activeScene(preferences);
        var revealMode = sceneSettings.studioReveal();
        if (revealMode == null && studioReveal(preferences, sceneSettings) == WorldLyricsPresentation.Reveal.WHOLE_LINE) {
            revealMode = dev.relaylyrics.client.studio.StudioReveal.FULL;
        }
        boolean timed = limited || WorldLyricsPlan.hasWordTiming(line, romanized);
        var tokens = limited
                ? WorldLyricsPlan.wordTokens(line, romanized) : WorldLyricsPlan.tokens(line, romanized);
        var studioTimeline = revealMode == null || limited && sceneSettings.grouping() != null ? null : revealMode.schedule(tokens, line.startMillis());
        if (wordOnly) cue = WorldLyricsPresentation.withReveal(cue, WorldLyricsPresentation.Reveal.WORD_BY_WORD);
        // Only use token-index directives if romanization preserved the original timed segments.
        if (romanized && !wordOnly && !cue.accents().isEmpty()) {
            var original = WorldLyricsPlan.tokens(line, false);
            boolean mapped = original.size() == tokens.size();
            for (int index = 0; mapped && index < tokens.size(); index++) {
                var before = original.get(index);
                var after = tokens.get(index);
                mapped = before.startMillis() == after.startMillis() && before.endMillis() == after.endMillis()
                        && before.startsWord() == after.startsWord();
            }
            if (!mapped)
                cue = new WorldLyricsPresentation.Cue(cue.id(), cue.source(), WorldLyricsPresentation.Composition.COEXIST,
                        cue.region(), cue.entrance(), cue.volumetric(), cue.holdMillis(), List.of(), List.of()).withLook(cue.look());
        }
        final var styleCue = cue;
        double prefScale = .052 * effectiveWorldSize(preferences) * Math.clamp(distance / 6, .35, 43);
        var fitEnds = limited && !wordOnly
                ? fit.groupEnds(tokens, openSky ? Double.POSITIVE_INFINITY : Math.clamp(distance * .43 / prefScale, 42, 130),
                        text -> renderer.getWidth(styled(text, preferences, styleCue))) : List.<Integer>of();
        var tokenIndices = new IdentityHashMap<WorldLyricsPlan.Token, Integer>();
        for (int index = 0; index < tokens.size(); index++) tokenIndices.put(tokens.get(index), index);
        String displayed = tokens.stream().map(WorldLyricsPlan.Token::text).reduce("", (a,b) -> a+" "+b);
        double desiredScale = .052 * effectiveWorldSize(preferences) * Math.clamp(distance / 6, .35, 43);
        double wrapWidth = Math.clamp(distance * .65 / (desiredScale * 1.16), 80, 240);
        List<WorldLyricsStage.Group> groups;
        List<WorldLyricsLayout.Page> pages;
        if (compact && !wordOnly && cue.composition() != WorldLyricsPresentation.Composition.COEXIST) {
            pages = WorldLyricsLayout.readingPages(tokens, timed, LyricsAnimation.isRightToLeft(displayed), 190,
                    value -> renderer.getWidth(styled(value, preferences, styleCue)));
            var compactGroups = new ArrayList<WorldLyricsStage.Group>();
            for (int pageIndex = 0; pageIndex < pages.size(); pageIndex++) {
                int first = tokens.size(), last = 0;
                for (var row : pages.get(pageIndex).rows()) for (var span : row.spans()) {
                    int tokenIndex = tokenIndices.get(span.token());
                    first = Math.min(first, tokenIndex); last = Math.max(last, tokenIndex + 1);
                }
                compactGroups.add(new WorldLyricsStage.Group(pageIndex, Math.min(first, last), last,
                        WorldLyricsPresentation.Region.BOTTOM, 0, 1));
            }
            groups = List.copyOf(compactGroups);
        } else {
            groups = fitEnds.isEmpty() ? WorldLyricsStage.groups(cue, tokens, preferences.getWorldLyricsPresentationIntensity(), grouping)
                    : WorldLyricsStage.readingGroups(cue, fitEnds);
            if (!wordOnly && !frozen.isEmpty()) {
                var combined = new ArrayList<>(frozen);
                int cutoff = frozen.getLast().endToken();
                for (var group : groups) if (group.endToken() > cutoff) combined.add(new WorldLyricsStage.Group(combined.size(),
                        Math.max(cutoff, group.firstToken()), group.endToken(), group.region(), group.rotationDegrees(), group.scale()));
                groups = List.copyOf(combined);
            }
            pages = new ArrayList<>();
            for (var group : groups) {
                var subset = tokens.subList(group.firstToken(), group.endToken());
                var wrapped = WorldLyricsLayout.plan(subset, timed, LyricsAnimation.isRightToLeft(displayed), wrapWidth,
                        value -> renderer.getWidth(styled(value, preferences, styleCue)));
                var rows = wrapped.stream().flatMap(page -> page.rows().stream()).toList();
                pages.add(new WorldLyricsLayout.Page(rows, rows.stream().mapToDouble(WorldLyricsLayout.Row::width).max().orElse(0),
                        rows.stream().mapToLong(WorldLyricsLayout.Row::startMillis).min().orElse(line.startMillis()),
                        rows.stream().mapToLong(WorldLyricsLayout.Row::endMillis).max().orElse(line.endMillis())));
            }
        }
        double[] phraseOffsets = new double[tokens.size()];
        GradientRange[] wordRanges = new GradientRange[tokens.size()];
        double phraseWidth = 0;
        int wordStart = 0;
        double separator = renderer.getWidth(styled(" ", preferences, styleCue));
        for (int index = 0; index < tokens.size(); index++) {
            var token = tokens.get(index);
            if (index > 0 && token.startsWord()) {
                var range = new GradientRange(phraseOffsets[wordStart], phraseWidth - phraseOffsets[wordStart]);
                Arrays.fill(wordRanges, wordStart, index, range);
                wordStart = index;
                phraseWidth += separator;
            }
            phraseOffsets[index] = phraseWidth;
            phraseWidth += renderer.getWidth(styled(token.text(), preferences, styleCue));
        }
        if (!tokens.isEmpty())
            Arrays.fill(wordRanges, wordStart, tokens.size(),
                    new GradientRange(phraseOffsets[wordStart], phraseWidth - phraseOffsets[wordStart]));
        List<DrawPage> drawn = new ArrayList<>();
        int wordOrdinal = 0;
        for (var page : pages) {
            List<DrawRow> rows = new ArrayList<>();
            for (var row : page.rows()) {
                List<Piece> pieces = new ArrayList<>();
                for (var span : row.spans()) {
                    int ordinal = wordOrdinal++;
                    var token = span.token();
                    var segment = new WorldLyricsExperience.Motion(false);
                    double motionCenter=span.x()+span.width()/2;
                    boolean glyphMotion = timed && LyricsAnimation.usesPerGlyphMotion(token.durationMillis());
                    if (!span.rtl()) {
                        for (var glyph : LyricsRenderText.timedGraphemes(span.text(),token.startMillis(),token.endMillis())) {
                            if (glyph.text().isBlank()) continue;
                            double begin = renderer.getWidth(styled(span.text().substring(0,glyph.startIndex()),preferences,styleCue));
                            double end = renderer.getWidth(styled(span.text().substring(0,glyph.endIndex()),preferences,styleCue));
                            double lineFraction = (span.sourceX() + begin) / Math.max(1, span.sourceWidth());
                            long entry = WorldLyricsPresentation.letterStart(token, glyph.startMillis(), timed, lineFraction);
                            pieces.add(new Piece(styled(glyph.text(),preferences,styleCue),token,tokenIndices.get(token),ordinal,span.x()+begin,end-begin,
                                    span.sourceX()+begin,span.sourceWidth(),span.sourceX(),span.width(),(begin+end)/2/Math.max(1,span.width()),false,
                                    motionCenter,segment,glyphMotion ? new WorldLyricsExperience.Motion(true) : null,
                                    glyph.startMillis(),glyph.endMillis(),entry));
                        }
                    } else {
                        // Keep contextual shaping and bidirectional ordering inside the word.
                        long entry = WorldLyricsPresentation.letterStart(token, token.startMillis(), timed,
                                span.sourceX() / Math.max(1, span.sourceWidth()));
                        pieces.add(new Piece(styled(span.text(),preferences,styleCue),token,tokenIndices.get(token),ordinal,span.x(),span.width(),
                            span.sourceX(),span.sourceWidth(),span.sourceX(),span.width(),.5,span.rtl(),motionCenter,segment,null,
                            token.startMillis(),token.endMillis(),entry));
                    }
                }
                rows.add(new DrawRow(List.copyOf(pieces),row.width(),null,0));
            }
            drawn.add(new DrawPage(List.copyOf(rows)));
        }
        return new Layout(List.copyOf(pages),List.copyOf(drawn),timed,List.copyOf(tokens),cue,groups,phraseOffsets,wordRanges,phraseWidth,fit,fitEnds,studioTimeline);
    }

    /** Measure the shaped words before probing the terrain. The drawing layout uses the same planner. */
    private static PhraseBounds measure(LyricLine line, ClientPreferences preferences, double distance, int bands) {
        TextRenderer renderer = MinecraftClient.getInstance().textRenderer;
        boolean romanized = preferences.isLyricsRomanization() && LyricsRenderText.hasRomanization(line);
        var tokens = WorldLyricsPlan.tokens(line, romanized);
        String displayed = tokens.stream().map(WorldLyricsPlan.Token::text).reduce("", (a, b) -> a + " " + b);
        double scale = .052 * effectiveWorldSize(preferences) * Math.clamp(distance / 6, .8, 43);
        double available = Math.clamp(distance * .92 / (scale * 1.16), 100, 220);
        var pages = WorldLyricsLayout.scenePages(tokens, WorldLyricsPlan.hasWordTiming(line, romanized),
                LyricsAnimation.isRightToLeft(displayed), available,
                value -> renderer.getWidth(styled(value, preferences)));
        double width = 1.5, height = 1;
        for (var page : pages) {
            width = Math.max(width, page.width() * scale * 1.08);
            height = Math.max(height, page.rows().size() * (renderer.fontHeight + 6) * scale);
        }
        return new PhraseBounds(Math.min(width, distance * .95), height * bands + .45);
    }

    private static PhraseBounds measureGroup(List<LyricLine> lines, LyricLine focus,
                                             ClientPreferences preferences, double distance, int bands) {
        PhraseBounds result = measure(focus, preferences, distance, bands);
        for (LyricLine other : lines) {
            if (other == focus || other.startMillis() >= focus.endMillis()
                    || focus.startMillis() >= other.endMillis()) continue;
            PhraseBounds candidate = measure(other, preferences, distance, bands);
            result = new PhraseBounds(Math.max(result.width, candidate.width),
                    Math.max(result.height, candidate.height));
        }
        return result;
    }

    private static void adaptFutureGroups(SceneLine scene, long now, ClientPreferences preferences) {
        if (scene.compact || scene.layout == null || scene.fit != ReadingFit.FULL
                || scene.cue.composition() == WorldLyricsPresentation.Composition.COEXIST
                || scene.layoutContext.shortGroups() == context.shortGroups()) return;
        var frozen = new ArrayList<WorldLyricsStage.Group>();
        int protectedEnd = 0;
        for (var group : scene.layout.groups) {
            if (scene.groupAnchors.containsKey(group.index()) || scene.layout.tokens.get(group.firstToken()).startMillis() <= now)
                protectedEnd = Math.max(protectedEnd, group.endToken());
        }
        for (var group : scene.layout.groups) if (group.firstToken() < protectedEnd) frozen.add(group);
        if (protectedEnd >= scene.layout.tokens.size()) return;
        scene.layout = layout(scene.cue.source().line(), preferences, scene.requestedDistance, scene.cue, false, context, frozen, scene.fit, scene.openSky);
        scene.layoutContext = context; scene.frozenGroups = List.copyOf(frozen); scene.nextVisibilityCheck = 0;
    }

    /** Revalidate a whole phrase on the real clock, and commit replacements as one transaction. */
    private static boolean preparePlacement(MinecraftClient client, Vec3d camera, SceneLine scene, long songTime,
                                            ClientPreferences preferences) {
        var saved = new LinkedHashMap<>(scene.groupAnchors);
        Anchor base = scene.base, compact = scene.compactAnchor;
        boolean wasCompact = scene.compact, wasReadable = scene.readable;
        var observed = scene.observedGroups;
        double requestedDistance = scene.requestedDistance;
        long repairFadeAt = scene.repairFadeAt;
        try { return preparePlacementNow(client, camera, scene, songTime, preferences); }
        catch (DeferredSearch deferred) {
            scene.groupAnchors.clear(); scene.groupAnchors.putAll(saved);
            scene.base = base; scene.compactAnchor = compact; scene.compact = wasCompact;
            scene.readable = wasReadable; scene.placementFailed = false;
            scene.nextVisibilityCheck = 0; scene.observedGroups = observed;
            scene.requestedDistance = requestedDistance; scene.repairFadeAt = repairFadeAt;
            scene.recovery.reset();
            return base != null && !saved.isEmpty();
        }
    }

    private static boolean safeRunway(SceneLine scene, int index, Vec3d camera, Anchor anchor, long songTime) {
        long end = scene.cue.source().line().endMillis();
        if (!scene.compact) for (int page = 0; page < scene.layout.groups.size(); page++)
            if (scene.layout.groups.get(page).index() == index) { end = scene.layout.pages.get(page).endMillis(); break; }
        // Retained verses stay in the world; only a currently read chunk needs an approach horizon.
        if (end <= songTime) return true;
        Vec3d to = new Vec3d(anchor.x, anchor.y, anchor.z).subtract(camera);
        double distance = to.length();
        double closing = context.speed() * (context.dirX() * to.x + context.dirY() * to.y + context.dirZ() * to.z) / Math.max(.001, distance);
        double horizon = Math.clamp((end - songTime) / 1000.0 * .55 + .1, .2, .85);
        boolean isolated = scene.fit != ReadingFit.FULL;
        double clearance = isolated ? Math.min(2.0, anchor.distance * .65) : Math.clamp(anchor.distance * .8, .12, .8);
        if (isolated) {
            double warning = .18 + .18 * Math.clamp((anchor.distance - 2) / 4, 0, 1);
            return distance >= clearance && !(closing > .85 && (distance - clearance) / closing < warning);
        }
        return distance >= Math.max(clearance, anchor.distance * .18) && !(closing > 4 && distance / closing < horizon);
    }

    private static boolean preparePlacementNow(MinecraftClient client, Vec3d camera, SceneLine scene, long songTime,
                                            ClientPreferences preferences) {
        if (scene.fit != ReadingFit.FULL)
            return prepareReadingPlacement(client, camera, scene, songTime, preferences);
        if (scene.compact && scene.compactLayout == null)
            scene.compactLayout = layout(scene.cue.source().line(), preferences, scene.requestedDistance, scene.cue, true);
        if (scene.yieldedAt != Long.MIN_VALUE && songTime >= scene.yieldedAt) {
            scene.readable = true;
            return songTime - scene.yieldedAt < studioYieldWindowMs(preferences) && !scene.groupAnchors.isEmpty();
        }
        boolean fullPhrase = scene.cue.composition() == WorldLyricsPresentation.Composition.COEXIST;
        var window = fullPhrase || scene.layout.studioTimeline != null ? WorldLyricsPresentation.fullPhraseWindow(scene.layout.tokens)
                : WorldLyricsPresentation.window(scene.layout.cue, scene.layout.tokens, songTime,
                        preferences.isLyricsAnimations(), scene.wordsStopAt);
        var active = new LinkedHashSet<Integer>();
        for (var group : scene.layout.groups)
            if (groupVisible(scene.layout, group, window, songTime, preferences.isLyricsAnimations()
                    && !(LyricaStudioRuntime.renderEnabled(preferences) && LyricaStudioRuntime.renderEngine().hasEnterAnimations(true)))) active.add(group.index());
        if (active.isEmpty()) { scene.readable = true; return false; }
        boolean reposition = repositionEnabled(preferences, activeScene(preferences));
        boolean changed = !active.equals(scene.observedGroups);
        if (changed) scene.observedGroups = Set.copyOf(active);
        boolean complete = scene.compact ? scene.compactAnchor != null : scene.groupAnchors.keySet().containsAll(active);
        if (!reposition && complete) {
            if (frameClock >= scene.nextVisibilityCheck) { updatePerspective(client, camera, scene, songTime); scene.nextVisibilityCheck = frameClock + 120_000_000L; }
            scene.readable = true; return true;
        }
        if (!reposition && !changed && !scene.groupAnchors.isEmpty()) return true;
        if (!changed && frameClock < scene.nextVisibilityCheck) return complete && !scene.placementFailed;
        scene.nextVisibilityCheck = frameClock + 120_000_000L;
        boolean clear = complete, onScreen = complete;
        if (complete) for (Anchor anchor : scene.groupAnchors.values()) {
            boolean inView = withinView(client, camera, anchor, scene.compact);
            clear &= physicallyFreePanel(client, anchor) && (!inView || visuallyClearPanel(client, camera, anchor));
            onScreen &= inView;
        }
        scene.readable = complete && clear && onScreen;
        updatePerspective(client, camera, scene, songTime);
        // Looking away never pulls an existing phrase back to the crosshair.
        boolean healthy = complete && clear;
        if (healthy) for (var entry : scene.groupAnchors.entrySet())
            healthy &= safeRunway(scene, entry.getKey(), camera, entry.getValue(), songTime);
        boolean readable = healthy && (!fullPhrase || onScreen);
        boolean repair = !complete && scene.recovery.evaluate(frameClock, healthy, readable);
        if (readable && !changed) {
            scene.placementFailed = false; scene.repairFadeAt = 0;
            return true;
        }
        if ((!changed || scene.placementFailed) && !repair)
            return complete && !scene.placementFailed;
        if (complete && repair && preferences.isLyricsAnimations()) {
            if (scene.repairFadeAt == 0) scene.repairFadeAt = frameClock;
            if (frameClock - scene.repairFadeAt < 180_000_000L) return true;
        }
        scene.recovery.attempted(frameClock);
        var previous = new LinkedHashMap<>(scene.groupAnchors);
        scene.groupAnchors.clear();
        Vec3d liveCamera = camera;
        var liveContext = context;
        if (scene.searchCamera == null || frameClock - scene.searchAt > 750_000_000L) {
            scene.searchCamera = camera; scene.searchView = cameraDirection(client); scene.searchUp = WorldLyricsRenderHook.cameraUp(client); scene.searchContext = context;
            scene.searchAt = frameClock; scene.searchRays.clear();
        }
        camera = scene.searchCamera; searchView = scene.searchView; context = scene.searchContext;
        placementOwner = scene; placementSongTime = songTime;
        try {
            if (!scene.compact) {
                // Reserve already-placed anchors so newly revealed words cannot move or flicker existing words.
                for (var entry : previous.entrySet()) {
                    if (active.contains(entry.getKey())) {
                        scene.groupAnchors.put(entry.getKey(), entry.getValue());
                    }
                }
                boolean success = true;
                for (int index = 0; index < scene.layout.groups.size(); index++) {
                    var group = scene.layout.groups.get(index);
                    if (!active.contains(group.index()) || scene.groupAnchors.containsKey(group.index())) continue;
                    var page = scene.layout.pages.get(index);
                    double chunkDistance = context.readingDistance(Math.max(.35, (page.endMillis() - page.startMillis()) / 1000.0), distanceRange(client, preferences), preferences.getWorldLyricsDistanceSensitivity());
                    // Smooth the next placement; the currently sung group retains its original scale and anchor.
                    boolean scriptedSky = groundPolicy == null && scene.openSky && LyricaStudioRuntime.renderEnabled(preferences);
                    double groupDistance = scriptedSky ? distanceRange(client, preferences).maximum()
                            : distanceRange(client, preferences).clamp(scene.requestedDistance * .65 + chunkDistance * .35);
                    double desired = .052 * effectiveWorldSize(preferences) * Math.clamp(groupDistance / 6, .35, 43);
                    double width = (page.width() + 6) * desired * 1.35;
                    double height = (page.rows().size() * (client.textRenderer.fontHeight + 2) + 4) * desired * 1.35;
                    double angle = Math.toRadians(group.rotationDegrees());
                    var bounds = new PhraseBounds(width * Math.abs(Math.cos(angle)) + height * Math.abs(Math.sin(angle)),
                            height * Math.abs(Math.cos(angle)) + width * Math.abs(Math.sin(angle)));
                    Anchor anchor = scriptedSky
                            ? findOpenSkyAnchor(client, scene, group, liveCamera, viewpoint(client, liveCamera), preferences)
                            : findBackingAnchor(client, camera, scene, bounds, false);
                    if (anchor == null)
                        anchor = createDirectedAnchor(client, camera, preferences, scene.composition,
                                groupDistance, bounds, scene.cue, group, presentation.hasBacking(scene.cue.source()),
                                scene.lead != null);
                    if (anchor == null) { success = false; break; }
                    scene.groupAnchors.put(group.index(), anchor);
                    scene.requestedDistance = groupDistance;
                }
                if (success) {
                    validateNewAnchors(client, liveCamera, liveContext, scene, previous);
                    scene.searchCamera = null;
                    scene.base = scene.groupAnchors.values().iterator().next();
                    scene.placementFailed = false; scene.readable = true; recoveryCount++;
                    if (scene.repairFadeAt != 0) scene.handoffAt = frameClock; scene.repairFadeAt = 0;
                    yieldRetainedPhrases(scene, songTime);
                    return true;
                }
                if (!reposition && !previous.isEmpty()) {
                    scene.searchCamera = null;
                    scene.readable = false;
                    return !scene.groupAnchors.isEmpty();
                }
                scene.groupAnchors.clear();
            }
            if (scene.compactLayout == null)
                scene.compactLayout = layout(scene.cue.source().line(), preferences, scene.requestedDistance, scene.cue, true);
            Anchor compact = findCompactAnchor(client, camera, scene, preferences);
            if (compact != null) {
                tracePlacement("compact", compact);
                scene.compact = true;
                scene.groupAnchors.put(0, compact);
                validateNewAnchors(client, liveCamera, liveContext, scene, Map.of());
                scene.searchCamera = null;
                scene.compactAnchor = compact; scene.base = compact;
                scene.placementFailed = false; scene.readable = true; recoveryCount++;
                if (scene.repairFadeAt != 0) scene.handoffAt = frameClock;
                scene.repairFadeAt = 0;
                yieldRetainedPhrases(scene, songTime);
                return true;
            }
            scene.groupAnchors.putAll(previous);
            scene.readable = false;
            scene.placementFailed = !scene.readable;
            scene.searchCamera = null;
            return scene.readable;
        } finally {
            placementOwner = null; searchView = null; context = liveContext;
            if (scene.searchCamera == null) scene.searchRays.clear();
        }
    }

    private static void validateNewAnchors(MinecraftClient client, Vec3d camera, WorldLyricsContext.Snapshot liveContext, SceneLine scene, Map<Integer, Anchor> previous) {
        var owner = placementOwner; var frozenView = searchView; var frozenContext = context;
        placementOwner = null; searchView = null; context = liveContext;
        try {
            for (var entry : scene.groupAnchors.entrySet()) if (previous.get(entry.getKey()) != entry.getValue()) {
                if (!withinView(client, camera, entry.getValue(), scene.compact)
                        || !safeRunway(scene, entry.getKey(), camera, entry.getValue(), placementSongTime)
                        || !freePanel(client, camera, entry.getValue())) {
                    scene.searchCamera = null; scene.searchRays.clear(); throw DeferredSearch.INSTANCE;
                }
            }
        } finally { placementOwner = owner; searchView = frozenView; context = frozenContext; }
    }

    private static void yieldRetainedPhrases(SceneLine owner, long songTime) {
        if (owner.cue.source().line().endMillis() <= songTime) return;
        for (var other : LINES.values()) {
            if (other == owner || other.fit != ReadingFit.FULL || other.cue.source().line().endMillis() > songTime) continue;
            boolean overlaps = owner.compact;
            for (var a : owner.groupAnchors.values()) for (var b : other.groupAnchors.values())
                overlaps |= Math.hypot(a.x - b.x, a.z - b.z) < (a.width + b.width) * .55
                        && Math.abs(a.y - b.y) < (a.height + b.height) * .55;
            if (overlaps && other.yieldedAt == Long.MIN_VALUE) other.yieldedAt = songTime;
        }
    }

    private static boolean prepareReadingPlacement(MinecraftClient client, Vec3d camera, SceneLine scene, long songTime,
                                                   ClientPreferences preferences) {
        var window = readingWindow(scene, songTime, preferences.isLyricsAnimations(), preferences.getWorldLyricsAnimationSpeed());
        int index = window.newestGroup();
        if (window.firstToken() > window.lastStartedToken() || index >= scene.layout.groups.size()
                || songTime >= scene.wordsStopAt) return !scene.groupAnchors.isEmpty();

        var group = scene.layout.groups.get(index);
        if (group.firstToken() > window.lastStartedToken()) return !scene.groupAnchors.isEmpty();
        var page = scene.layout.pages.get(index);
        if (!scene.groupAnchors.containsKey(index) && songTime < page.endMillis() + 160) {
            Anchor anchor = scene.preparedIndex == index ? scene.preparedAnchor : null;
            if (anchor != null && !reusableReadingAnchor(client, camera, anchor))
                anchor = null;
            if (anchor == null) {
                try { anchor = searchReadingAnchor(client, camera, scene, group, songTime, preferences); }
                catch (DeferredSearch deferred) { /* An occupied scene can still reuse a readable panel. */ }
            }
            if (anchor == null) anchor = reuseReadingAnchor(client, camera, scene);
            if (anchor != null) {
                scene.groupAnchors.put(index, anchor);
                scene.base = anchor;
                scene.readable = true;
                recoveryCount++;
            }
            if (scene.preparedIndex == index) {
                scene.preparedIndex = -1;
                scene.preparedAnchor = null;
            }
        }

        int next = index + 1;
        if (scene.groupAnchors.containsKey(index) && next < scene.layout.groups.size() && scene.preparedIndex != next) {
            var upcoming = scene.layout.groups.get(next);
            long starts = scene.layout.tokens.get(upcoming.firstToken()).startMillis();
            if (starts < scene.wordsStopAt && starts - songTime <= 190) {
                try {
                    Anchor anchor = searchReadingAnchor(client, camera, scene, upcoming, songTime, preferences);
                    if (anchor != null) {
                        scene.preparedIndex = next;
                        scene.preparedAnchor = anchor;
                    }
                } catch (DeferredSearch deferred) { /* Try again while the current group is still readable. */ }
            }
        }
        return !scene.groupAnchors.isEmpty();
    }

    private static Anchor reuseReadingAnchor(MinecraftClient client, Vec3d camera, SceneLine scene) {
        if (scene.openSky || groundPolicy != null) return null;
        if (reusableReadingAnchor(client, camera, scene.base)) return scene.base;
        for (var other : LINES.reversed().values()) {
            if (other != scene && other.fit != ReadingFit.FULL && reusableReadingAnchor(client, camera, other.base))
                return other.base;
        }
        return null;
    }

    private static boolean reusableReadingAnchor(MinecraftClient client, Vec3d camera, Anchor anchor) {
        if (anchor == null || !withinView(client, camera, anchor, true) || !physicallyFreePanel(client, anchor)) return false;
        try { return visuallyClearPanel(client, camera, anchor); }
        catch (DeferredSearch deferred) { return false; }
    }

    private static Anchor searchReadingAnchor(MinecraftClient client, Vec3d camera, SceneLine scene, WorldLyricsStage.Group group,
                                              long songTime, ClientPreferences preferences) {
        if (scene.searchWord != group.index()) {
            scene.searchWord = group.index();
            scene.searchCamera = null;
            scene.nextVisibilityCheck = 0;
        }
        if (frameClock < scene.nextVisibilityCheck) return null;
        var liveContext = context;
        if (scene.searchCamera == null || frameClock - scene.searchAt > 250_000_000L
                || scene.searchCamera.distanceTo(camera) > .75 || scene.searchView.dotProduct(cameraDirection(client)) < .985) {
            scene.searchCamera = camera;
            scene.searchView = cameraDirection(client);
            scene.searchUp = WorldLyricsRenderHook.cameraUp(client);
            scene.searchContext = context;
            scene.searchAt = frameClock;
            scene.searchRays.clear();
        }
        var view = viewpoint(client, camera);
        placementOwner = scene;
        placementSongTime = songTime;
        searchView = scene.searchView;
        context = scene.searchContext;
        try {
            Anchor anchor = findReadingAnchor(client, scene, group, camera, view, preferences);
            scene.nextVisibilityCheck = frameClock + 25_000_000L;
            if (anchor != null) scene.searchCamera = null;
            return anchor;
        } finally {
            placementOwner = null;
            searchView = null;
            context = liveContext;
            if (scene.searchCamera == null) scene.searchRays.clear();
        }
    }

    private static boolean openSkyView(MinecraftClient client, Vec3d camera, ClientPreferences preferences) {
        Vec3d aim = cameraDirection(client);
        boolean skyPosition = effectivePosition(preferences) == WorldLyricsSpace.Position.SKY;
        boolean flying = gliding(client) || context.mode() == WorldLyricsContext.Mode.FLIGHT && context.speed() >= 1.75;
        boolean seesSky = client.world.isSkyVisible(BlockPos.ofFloored(camera));
        if (!skyPosition && !flying && aim.y < -.10) return false;
        try {
            Vec3d ahead = camera.add(aim.multiply(22));
            if (!clearSight(client, camera, ahead)) return false;
            Vec3d forward = new Vec3d(aim.x, 0, aim.z).normalize();
            Vec3d side = new Vec3d(-forward.z, 0, forward.x);
            boolean lookingUp = aim.y >= .12 && (seesSky || client.world.isSkyVisible(BlockPos.ofFloored(ahead)));
            if (skyPosition || flying || lookingUp) {
                if (roomFit == ReadingFit.FULL) return true;
                // The room estimate settles slowly after leaving a corridor. Check the actual opening.
                Vec3d opening = camera.add(aim.multiply(9));
                Vec3d edge = side.multiply(3);
                return clearSight(client, camera, opening.add(edge))
                        && clearSight(client, camera, opening.subtract(edge));
            }
            if (!seesSky || aim.y >= .12) return false;

            // A broad horizon can be open even when the player is standing on solid ground.
            side = side.multiply(19);
            Vec3d horizon = camera.add(forward.multiply(42));
            return clearSight(client, camera, horizon.add(side))
                    && clearSight(client, camera, horizon.subtract(side));
        } catch (DeferredSearch deferred) {
            return false;
        }
    }

    private static boolean isSkyFinalGroup(SceneLine scene, int index) {
        return scene.openSky && scene.layout.groups.size() > 1 && index == scene.layout.groups.size() - 1;
    }

    private static double skyTextSize(SceneLine scene, int index) {
        return !scene.openSky ? 1 : isSkyFinalGroup(scene, index) ? .91 : .82;
    }

    private static Anchor findOpenSkyAnchor(MinecraftClient client, SceneLine scene, WorldLyricsStage.Group group,
                                            Vec3d liveCamera, WorldLyricsSpatial.Camera view, ClientPreferences preferences) {
        var page = scene.layout.pages.get(group.index());
        var range = distanceRange(client, preferences);
        double textSize = skyTextSize(scene, group.index());
        double desired = .052 * effectiveWorldSize(preferences) * textSize * Math.clamp(range.maximum() / 6, .35, 24);
        double width = (page.width() + 8) * desired * 1.25;
        double height = page.rows().size() * (client.textRenderer.fontHeight + 5) * desired * 1.25;
        int side = isSkyFinalGroup(scene, group.index()) ? 0 : WorldLyricsStage.readingSide(scene.cue, group.index(), true);

        Vec3d camera = scene.searchCamera;
        Vec3d forward = readingDirection(scene, searchDirection(client));
        Vec3d right = forward.crossProduct(scene.searchUp).normalize();
        if (right.lengthSquared() < .001) return null;
        Vec3d up = right.crossProduct(forward).normalize();
        Anchor fallback = null;
        try {
            for (var probe : WorldLyricsRecovery.skyProbes(range, width, height, side)) {
                Anchor anchor = floatingProbeAnchor(camera, forward, right, up, probe);
                if (anchor.distance < range.minimum() - .05 || anchor.distance > range.maximum() + .05
                        || !withinView(client, anchor, true, view)
                        || WorldLyricsSpatial.project(panel(anchor), view).textHeight() < .028
                        || !safeRunway(scene, group.index(), liveCamera, anchor, placementSongTime)) continue;
                boolean separated = separatedWord(scene, group.index(), anchor, view, true);
                if ((!separated && fallback != null) || !freePanel(client, liveCamera, anchor)) continue;
                if (separated) return anchor;
                fallback = anchor;
            }
        } catch (DeferredSearch deferred) {
            if (fallback == null) throw deferred;
        }
        return fallback;
    }

    private static Anchor findReadingAnchor(MinecraftClient client, SceneLine scene, WorldLyricsStage.Group group,
                                         Vec3d liveCamera, WorldLyricsSpatial.Camera view,
                                         ClientPreferences preferences) {
        if (scene.openSky && groundPolicy == null) return findOpenSkyAnchor(client, scene, group, liveCamera, view, preferences);
        var page = scene.layout.pages.get(group.index());
        var range = distanceRange(client, preferences);
        double speed = scene.layoutContext.speed();
        // Use one distance for the line. A different word changes the slot, not the depth of the composition.
        double distance = range.clamp(Math.max(scene.requestedDistance, 3.8 + speed * .65));
        double desired = .052 * effectiveWorldSize(preferences) * Math.clamp(distance / 6, .35, 43);
        double width = (page.width() + 8) * desired * 1.25;
        double height = page.rows().size() * (client.textRenderer.fontHeight + 5) * desired * 1.25;
        if (groundPolicy != null)
            return findPolicyAnchor(client, liveCamera, preferences, new PhraseBounds(width, height), distance, 1);
        var probes = WorldLyricsRecovery.readingProbes(distance, width, height,
                WorldLyricsStage.readingSide(scene.cue, group.index(), false));

        Vec3d camera = scene.searchCamera;
        Vec3d forward = readingDirection(scene, searchDirection(client));
        Vec3d right = new Vec3d(-forward.z, 0, forward.x).normalize();
        if (right.lengthSquared() < .001) right = new Vec3d(-1, 0, 0);
        Vec3d up = right.crossProduct(forward).normalize();
        Anchor fallback = null, shortRunway = null;
        boolean shortRunwaySeparated = false;
        int remainingAfterFallback = 20;
        try {
            for (var probe : probes) {
                if (fallback != null && remainingAfterFallback-- == 0) break;
                Anchor candidate = floatingProbeAnchor(camera, forward, right, up, probe);
                if (!withinView(client, candidate, true, view)) continue;
                boolean separated = separatedWord(scene, group.index(), candidate, view, true);
                if (!separated && (fallback != null || shortRunwaySeparated)) continue;
                if (!freePanel(client, liveCamera, candidate)) continue;
                if (safeRunway(scene, group.index(), liveCamera, candidate, placementSongTime)) {
                    if (separated) return candidate;
                    if (fallback == null) fallback = candidate;
                } else if ((shortRunway == null || separated && !shortRunwaySeparated) && liveCamera.distanceTo(new Vec3d(candidate.x, candidate.y, candidate.z)) >= 1.4) {
                    shortRunway = candidate;
                    shortRunwaySeparated = separated;
                }
            }
        } catch (DeferredSearch deferred) {
            if (fallback == null && shortRunway == null) throw deferred;
        }
        if (wallPlacementAllowed(preferences)) {
            try {
                Anchor wall = findSurface(client, camera, 1, new PhraseBounds(width, height), distance,
                        preferences.isWorldLyricsCinematic(), Math.max(2.1, Math.min(range.minimum(), distance * .65)), group.index());
                if (wall != null && withinView(client, wall, true, view)
                        && safeRunway(scene, group.index(), liveCamera, wall, placementSongTime)
                        && freePanel(client, liveCamera, wall)
                        && (fallback == null && shortRunway == null
                                || separatedWord(scene, group.index(), wall, view, true))) return wall;
            } catch (DeferredSearch deferred) {
                if (fallback == null && shortRunway == null) throw deferred;
            }
        }
        return shortRunwaySeparated || fallback == null ? shortRunway : fallback;
    }

    private static Vec3d readingDirection(SceneLine scene, Vec3d aim) {
        if (scene.readingHeading == null || !WorldLyricsStage.keepReadingHeading(scene.readingHeading.dotProduct(aim)))
            scene.readingHeading = aim;
        return scene.readingHeading;
    }

    private static boolean separatedWord(SceneLine owner, int index, Anchor candidate, WorldLyricsSpatial.Camera view,
                                         boolean avoidAim) {
        var candidatePanel = panel(candidate);
        var projected = WorldLyricsSpatial.project(candidatePanel, view);
        if (avoidAim && !projected.clearsAim()) return false;
        for (var scene : LINES.values()) for (var entry : scene.groupAnchors.entrySet()) {
            if (scene == owner && entry.getKey() == index) continue;
            var otherPanel = panel(entry.getValue());
            if (WorldLyricsSpatial.worldOverlap(candidatePanel, otherPanel, .12)
                    || WorldLyricsSpatial.overlap(projected, WorldLyricsSpatial.project(otherPanel, view), .18)) return false;
        }
        return true;
    }

    private static boolean wordCovered(SceneLine owner, int index, Anchor anchor, WorldLyricsSpatial.Camera view) {
        var projected = WorldLyricsSpatial.project(panel(anchor), view);
        for (var scene : LINES.values()) {
            if (scene != owner && !takesWordPriority(scene, owner)) continue;
            for (var entry : scene.groupAnchors.entrySet()) {
                if (scene == owner && entry.getKey() <= index) continue;
                if (WorldLyricsSpatial.overlap(projected, WorldLyricsSpatial.project(panel(entry.getValue()), view), .12))
                    return true;
            }
        }
        return false;
    }

    private static double wordCoverageAlpha(SceneLine scene, int index, boolean covered) {
        var previous = scene.wordCoverage.get(index);
        if (previous == null && !covered) return 1;
        double alpha = previous == null ? 1 : previous.alpha();
        if (previous != null) {
            double step = Math.clamp((frameClock - previous.at()) / 160_000_000.0, 0, 1);
            alpha = Math.clamp(alpha + (covered ? -step : step), 0, 1);
        }
        if (alpha == 1 && !covered) scene.wordCoverage.remove(index);
        else scene.wordCoverage.put(index, new WordCoverage(alpha, frameClock));
        return alpha;
    }

    private static boolean takesWordPriority(SceneLine candidate, SceneLine current) {
        long candidateStart = candidate.cue.source().line().startMillis();
        long currentStart = current.cue.source().line().startMillis();
        if (candidateStart != currentStart) return candidateStart > currentStart;
        if (candidate.cue.source().backing() != current.cue.source().backing())
            return !candidate.cue.source().backing();
        return earlierScene(candidate, current);
    }

    /** Find a smaller, ordered world-space phrase inside the visible free space near the camera. */
    private static Anchor findCompactAnchor(MinecraftClient client, Vec3d camera,
                                            SceneLine scene, ClientPreferences preferences) {
        var pages = scene.compactLayout.pages;
        double desired = .052 * effectiveWorldSize(preferences) * Math.clamp(scene.requestedDistance / 6, .35, 43);
        double width = pages.stream().mapToDouble(page -> page.width() + 8).max().orElse(80) * desired * 1.25;
        double height = pages.stream().mapToInt(page -> page.rows().size()).max().orElse(1)
                * (client.textRenderer.fontHeight + 5) * desired * 1.25;
        if (groundPolicy != null)
            return findPolicyAnchor(client, camera, preferences, new PhraseBounds(width, height), scene.requestedDistance, 1);
        Anchor backing = findBackingAnchor(client, camera, scene, new PhraseBounds(width, height), true);
        if (backing != null) return backing;
        var range = distanceRange(client, preferences);
        double desiredDistance = range.clamp(Math.max(scene.requestedDistance, context.speed() * .95));
        var probes = new ArrayList<>(WorldLyricsRecovery.compactProbes(desiredDistance, width, height, range.minimum()));
        for (var emergency : WorldLyricsRecovery.compactProbes(desiredDistance, width, height))
            if (emergency.distance() < range.minimum() - .05) probes.add(emergency);
        Vec3d forward = searchDirection(client);
        Vec3d right = new Vec3d(-forward.z, 0, forward.x).normalize();
        if (right.lengthSquared() < .001) right = new Vec3d(-1, 0, 0);
        Vec3d up = right.crossProduct(forward).normalize();
        for (var probe : probes) {
            Anchor anchor = floatingProbeAnchor(camera, forward, right, up, probe);
            if (withinView(client, camera, anchor, true) && separated(anchor) && freePanel(client, camera, anchor)) return anchor;
        }
        return null;
    }

    private static Anchor floatingProbeAnchor(Vec3d camera, Vec3d forward, Vec3d right, Vec3d up,
                                             WorldLyricsRecovery.Probe probe) {
        Vec3d center = camera.add(forward.multiply(probe.distance())).add(right.multiply(probe.side())).add(up.multiply(probe.up()));
        center = atDistance(camera, center, probe.distance());
        Vec3d normal = camera.subtract(center).normalize();
        double rotation = Math.atan2(normal.x, normal.z);
        Vec3d across = new Vec3d(Math.cos(rotation), 0, -Math.sin(rotation));
        return new Anchor(center.x, center.y, center.z, normal.x, normal.y, normal.z, across.x, across.z,
                (float) rotation, false, probe.width(), probe.height(), 1, camera.distanceTo(center));
    }

    private static Anchor findBackingAnchor(MinecraftClient client, Vec3d camera, SceneLine scene,
                                            PhraseBounds bounds, boolean compact) {
        if (groundPolicy != null || scene.lead == null || scene.lead.groupAnchors.isEmpty()) return null;
        var range = distanceRange(client, RelayLyricsClient.preferences());
        Anchor lead = scene.lead.groupAnchors.lastEntry().getValue();
        Vec3d leadCenter = new Vec3d(lead.x, lead.y, lead.z);
        Vec3d forward = searchDirection(client);
        double distance = Math.max(.18, leadCenter.subtract(camera).dotProduct(forward));
        double ratio = distance / Math.max(.8, scene.requestedDistance);
        double width = Math.min(bounds.width * ratio, distance * .58);
        double height = Math.min(bounds.height * ratio, distance * .30);
        Vec3d right = new Vec3d(-forward.z, 0, forward.x).normalize();
        if (right.lengthSquared() < .001) right = new Vec3d(-1, 0, 0);
        Vec3d up = right.crossProduct(forward).normalize();
        for (int attempt = 0; attempt < 3; attempt++) {
            double panelHeight = attempt == 0 ? height : height * .78;
            double gap = attempt < 2 ? .57 : .88;
            Vec3d center = leadCenter.subtract(up.multiply((lead.height + panelHeight) * gap));
            center = atDistance(camera, center, range.clamp(camera.distanceTo(center)));
            Anchor candidate = new Anchor(center.x, center.y, center.z, lead.normalX, lead.normalY, lead.normalZ,
                    lead.rightX, lead.rightZ, lead.rotationYaw, false, width, panelHeight, 1, camera.distanceTo(center));
            if (withinView(client, camera, candidate, compact) && separated(candidate) && freePanel(client, camera, candidate))
                return candidate;
        }
        return null;
    }

    private static Vec3d searchDirection(MinecraftClient client) { return searchView != null ? searchView : cameraDirection(client); }

    private static Vec3d cameraDirection(MinecraftClient client) { return WorldLyricsRenderHook.cameraForward(client); }

    /** Test the actual viewpoint, independently of the flight trajectory used for new placements. */
    private static boolean withinView(MinecraftClient client, Vec3d camera, Anchor anchor) {
        return withinView(client, camera, anchor, false);
    }

    private static boolean withinView(MinecraftClient client, Vec3d camera, Anchor anchor, boolean compact) {
        return withinView(client, anchor, compact, viewpoint(client, camera));
    }

    private static boolean withinView(MinecraftClient client, Anchor anchor, boolean compact, WorldLyricsSpatial.Camera view) {
        var range = distanceRange(client, RelayLyricsClient.preferences());
        if ((!compact && anchor.distance < range.minimum() - .05) || anchor.distance > range.maximum() + .05) return false;
        var geometry = panel(anchor);
        var projection = WorldLyricsSpatial.project(geometry, view);
        if (!(projection.visible() && !projection.nearClipped() && projection.depth() < 384
                && projection.minX() >= -.98 && projection.maxX() <= .98
                && projection.minY() >= -.98 && projection.maxY() <= .98
                && WorldLyricsSpatial.facingAlpha(geometry, view) > .55)) return false;
        if (!anchor.wall && !anchor.ground) return true;
        // A floor panel's thickness doesn't make the glyph face easier to read at a grazing angle.
        var face = new WorldLyricsSpatial.Panel(geometry.center(), geometry.basis(), anchor.width * .8, anchor.height * .7, .01, 0);
        return WorldLyricsSpatial.project(face, view).textHeight() >= .022;
    }

    private static WorldLyricsSpatial.Vector vector(Vec3d value) { return new WorldLyricsSpatial.Vector(value.x, value.y, value.z); }
    private static WorldLyricsSpatial.Panel panel(Anchor anchor) {
        var basis = WorldLyricsSpatial.Basis.facing(new WorldLyricsSpatial.Vector(anchor.normalX, anchor.normalY, anchor.normalZ),
                new WorldLyricsSpatial.Vector(anchor.rightX, anchor.rightY, anchor.rightZ));
        return new WorldLyricsSpatial.Panel(new WorldLyricsSpatial.Vector(anchor.x, anchor.y, anchor.z), basis,
                anchor.width, anchor.height, Math.clamp(RelayLyricsClient.preferences().getWorldLyricsDepth() * Math.max(.5, anchor.distance / 6), .025, .65) * 2 + .04, Math.min(anchor.height * .10, .16));
    }
    private static WorldLyricsSpatial.Camera viewpoint(MinecraftClient client, Vec3d camera) {
        return new WorldLyricsSpatial.Camera(vector(camera), vector(placementOwner == null ? cameraDirection(client) : searchDirection(client)),
                vector(placementOwner != null && placementOwner.searchUp != null ? placementOwner.searchUp : WorldLyricsRenderHook.cameraUp(client)),
                WorldLyricsRenderHook.cameraFov(client), client.getWindow().getFramebufferWidth() / (double) Math.max(1, client.getWindow().getFramebufferHeight()), .08);
    }
    private static boolean sung(SceneLine scene, int index, long now) {
        if (scene.compact) return scene.cue.source().line().startMillis() <= now && now < scene.cue.source().line().endMillis();
        for (int i = 0; i < scene.layout.groups.size(); i++) if (scene.layout.groups.get(i).index() == index) {
            var page = scene.layout.pages.get(i); return page.startMillis() <= now && now < page.endMillis();
        }
        return false;
    }
    private static int perspectivePriority(SceneLine scene, int index, long now) {
        return (sung(scene, index, now) ? 0 : 2) + (scene.cue.source().backing() ? 1 : 0);
    }

    private static boolean earlierScene(SceneLine first, SceneLine second) {
        for (var scene : LINES.values()) {
            if (scene == first) return true;
            if (scene == second) return false;
        }
        return false;
    }

    /** On a camera turn, fade lower-priority conflicting groups instead of dragging the sung words. */
    private static void updatePerspective(MinecraftClient client, Vec3d camera, SceneLine scene, long now) {
        var view = viewpoint(client, camera);
        for (var entry : scene.groupAnchors.entrySet()) {
            int rank = perspectivePriority(scene, entry.getKey(), now);
            var projected = WorldLyricsSpatial.project(panel(entry.getValue()), view);
            boolean conflict = false;
            for (var other : LINES.values()) for (var target : other.groupAnchors.entrySet()) {
                if (other == scene && target.getKey().equals(entry.getKey())) continue;
                int otherRank = perspectivePriority(other, target.getKey(), now);
                boolean before = other == scene ? target.getKey() < entry.getKey() : earlierScene(other, scene);
                if ((otherRank < rank || otherRank == rank && before) && WorldLyricsSpatial.overlap(projected,
                        WorldLyricsSpatial.project(panel(target.getValue()), view), .18)) conflict = true;
            }
            if (conflict) {
                if (!Objects.equals(scene.conflictRanks.put(entry.getKey(), rank), rank))
                    scene.conflictSince.remove(entry.getKey());
                scene.conflictSince.putIfAbsent(entry.getKey(), frameClock); scene.conflictRecoverySince.remove(entry.getKey()); perspectiveConflicts++;
            } else if (scene.conflictSince.remove(entry.getKey()) != null) {
                if (Objects.equals(scene.conflictRanks.remove(entry.getKey()), rank))
                    scene.conflictRecoverySince.put(entry.getKey(), frameClock);
            }
        }
    }

    private static WorldLyricsPresentation.Window readingWindow(SceneLine scene, long now, boolean animate, double speed) {
        return WorldLyricsPresentation.readingWindow(scene.layout.tokens, scene.layout.fitEnds, now, animate, scene.wordsStopAt, speed);
    }

    /** Fit the line to its first usable position before drawing it. */
    private static boolean limitSceneFit(SceneLine scene, ReadingFit limit, double distance, ClientPreferences preferences) {
        ReadingFit fit = scene.fit.limitTo(limit);
        if (fit == scene.fit) return false;
        scene.fit = fit;
        scene.requestedDistance = distance;
        scene.groupAnchors.clear();
        scene.conflictSince.clear();
        scene.conflictRanks.clear();
        scene.conflictRecoverySince.clear();
        scene.wordCoverage.clear();
        scene.base = null;
        scene.compact = false;
        scene.compactAnchor = null;
        scene.compactLayout = null;
        scene.searchCamera = null;
        scene.searchWord = -1;
        scene.preparedIndex = -1;
        scene.preparedAnchor = null;
        scene.nextVisibilityCheck = 0;
        scene.handoffAt = scene.repairFadeAt = 0;
        scene.layout = layout(scene.cue.source().line(), preferences, distance, scene.cue, false,
                scene.layoutContext, List.of(), fit, scene.openSky);
        return true;
    }

    private static void renderLine(MatrixStack matrices, VertexConsumerProvider consumers, Vec3d cameraPos,
                                   SceneLine scene, long now,
                                   ClientPreferences preferences, WorldLyricsPlan.PlayerReaction reaction, boolean allowPlacement) {
        var previous = renderingSceneSettings;
        renderingSceneSettings = scene.studioSettings;
        try {
            renderLineScoped(matrices, consumers, cameraPos, scene, now, preferences, reaction, allowPlacement);
        } finally {
            renderingSceneSettings = previous;
        }
    }

    private static void renderLineScoped(MatrixStack matrices, VertexConsumerProvider consumers, Vec3d cameraPos,
                                   SceneLine scene, long now,
                                   ClientPreferences preferences, WorldLyricsPlan.PlayerReaction reaction, boolean allowPlacement) {
        MinecraftClient client = MinecraftClient.getInstance();
        TextRenderer renderer = client.textRenderer;
        var sceneOverride = activeScene(preferences);
        var motion = groundPolicy == null ? sceneOverride.playerMotion() : null;
        boolean cameraFollowing = motion != null && motion.cameraFollowing();
        boolean attached = motion != null && motion.attached() && client.player != null;
        if (!attached) playerMotionHeading = Double.NaN;
        var cameraPose = cameraFollowing ? cameraFollowPose(client, cameraPos, motion) : null;
        boolean scriptedTail = scriptExitRunning(scene, now, preferences);
        if (preferences.isLyricsAnimations() && scene.scriptExitUntil != Long.MIN_VALUE && now >= scene.scriptExitUntil) return;
        if (!attached && !leavingForPause && allowPlacement && !scriptedTail) {
            adaptFutureGroups(scene, now, preferences);
            if (!scene.fitLocked && scene.cue.composition() == WorldLyricsPresentation.Composition.COEXIST)
                limitSceneFit(scene, roomFit, scene.requestedDistance, preferences);
            if (!preparePlacement(client, cameraPos, scene, now, preferences)) return;
            if (!scene.fitLocked && scene.cue.composition() == WorldLyricsPresentation.Composition.COEXIST
                    && scene.base != null && now < scene.cue.source().line().endMillis()) {
                double actual = cameraPos.distanceTo(new Vec3d(scene.base.x, scene.base.y, scene.base.z));
                if (limitSceneFit(scene, ReadingFit.atDistance(actual, scene.fit), actual, preferences)
                        && !preparePlacement(client, cameraPos, scene, now, preferences)) return;
                scene.fitLocked = scene.base != null;
            }
        }
        Layout layout = scene.compact ? scene.compactLayout : scene.layout;
        boolean seeThrough = sceneSeeThrough(sceneOverride);
        boolean animate = preferences.isLyricsAnimations();
        double yieldProgress = scene.yieldedAt == Long.MIN_VALUE ? 0 : Math.clamp((now - scene.yieldedAt) / 150.0, 0, 1);
        double lineExit = layout.fit != ReadingFit.FULL ? 0 : WorldLyricsPresentation.exitProgress(layout.cue, now);
        boolean scriptedExit = animate && LyricaStudioRuntime.renderEnabled(preferences) && LyricaStudioRuntime.renderEngine().hasExitAnimations(true);
        boolean scriptedEnter = animate && LyricaStudioRuntime.renderEnabled(preferences) && LyricaStudioRuntime.renderEngine().hasEnterAnimations(true);
        long appearanceClock = scriptedTail ? Math.max(scene.cue.source().line().startMillis(), scene.cue.source().line().endMillis() - 1) : now;
        boolean nativeEntrance = animate && !scriptedEnter;
        double exitProgress = animate
                ? (scriptedExit ? pauseProgress : Math.max(pauseProgress, Math.max(yieldProgress, lineExit))) : 0;
        boolean pairedBacking = scene.lead != null;
        double lineHeight = renderer.fontHeight + 5;
        var effectiveStyle = sceneOverride.style() != null ? sceneOverride.style() : preferences.getWorldLyricsStyle();
        var effectiveIntensity = sceneOverride.intensity() != null ? sceneOverride.intensity() : preferences.getWorldLyricsPresentationIntensity();
        double effectiveAnimStrength = sceneOverride.animationStrength() != null ? sceneOverride.animationStrength() : preferences.getWorldLyricsAnimationIntensity();
        double strength = scriptedEnter ? 0.0 : WorldLyricsExperience.spicyStrength(effectiveStyle,
                effectiveIntensity, effectiveAnimStrength, animate);
        boolean limited = layout.fit != ReadingFit.FULL;
        boolean wordOnly = layout.fit == ReadingFit.WORD;
        boolean squareOutline = preferences.getLyricsFont() == LyricsFont.MINECRAFT
                && (sceneOverride.fontFamily() == null || "minecraft".equalsIgnoreCase(sceneOverride.fontFamily()) || "default".equalsIgnoreCase(sceneOverride.fontFamily()))
                && (!preferences.isWorldLyricsGeminiFont() || layout.cue.look().font() == WorldLyricsPresentation.SongFont.DEFAULT);
        boolean shaderActive = CompatibilityManager.worldShaderActive();
        boolean fullPhrase = layout.cue.composition() == WorldLyricsPresentation.Composition.COEXIST;
        double effectiveSpeed = sceneOverride.transitionSpeed() != null ? sceneOverride.transitionSpeed() : preferences.getWorldLyricsAnimationSpeed();
        var window = limited ? readingWindow(scene, appearanceClock, animate, effectiveSpeed)
                : fullPhrase || layout.studioTimeline != null ? WorldLyricsPresentation.fullPhraseWindow(layout.tokens)
                : scene.compact && !wordOnly ? WorldLyricsRecovery.compactWindow(layout.cue, layout.tokens, appearanceClock)
                : WorldLyricsPresentation.window(layout.cue, layout.tokens, appearanceClock, animate, scene.wordsStopAt);
        Set<Integer> emittedWords = new HashSet<>();
        WorldLyricsLights.Point activeLight = null;
        var wordView = limited ? viewpoint(client, cameraPos) : null;
        int maxGroups = wordOnly ? WorldLyricsPresentation.MAX_VISIBLE_WORD_GROUPS : WorldLyricsPresentation.MAX_VISIBLE_CHUNKS;
        int firstPage = limited ? Math.max(0, window.newestGroup() - maxGroups + 1)
                : scene.compact ? WorldLyricsPlacement.sungPageIndex(layout.pages, now) : 0;
        // Timed page selection has a crossfade lead. Keep the old compact page until the next can draw.
        while (!limited && firstPage > 0 && !groupVisible(layout, layout.groups.get(firstPage), window, appearanceClock, nativeEntrance)) firstPage--;
        int lastPage = limited ? Math.min(window.newestGroup() + 1, layout.pages.size())
                : scene.compact ? Math.min(firstPage + 1, layout.pages.size()) : layout.pages.size();
        boolean billboard = groundPolicy == null && Boolean.TRUE.equals(scene.studioSettings.billboard());
        double wiggle = groundPolicy != null || scene.studioSettings.wiggleAmplitude() == null ? 0 : scene.studioSettings.wiggleAmplitude();
        double wiggleHz = scene.studioSettings.wiggleFrequency() == null ? 1 : scene.studioSettings.wiggleFrequency();
        int seed = scene.cue.id().hashCode();
        double wiggleX = wiggle == 0 ? 0 : ProceduralMath.wiggle(wiggleHz, wiggle, now / 1000.0, seed, 2);
        double wiggleY = wiggle == 0 ? 0 : ProceduralMath.wiggle(wiggleHz, wiggle, now / 1000.0, seed + 1L, 2);
        StudioBillboard.Rotation billboardRotation = null;
        if (billboard && !limited && !cameraFollowing && !layout.pages.isEmpty()) {
            Anchor pivot = scene.compact ? scene.compactAnchor : scene.base;
            if (cameraPose != null) {
                pivot = cameraFollowAnchor(cameraPose, scene, layout.pages.getFirst(), layout.groups.getFirst(), false);
            } else if (attached) {
                pivot = playerMotionAnchor(client, cameraPos, scene, motion, layout.pages.getFirst(), 0, now);
            }
            if (pivot != null) {
                var geometry = panel(pivot);
                var center = geometry.center();
                if (!attached && !scene.compact) {
                    if (scene.billboardCenterOffset == null) {
                        // Lock the pivot on first placement so later reveals cannot move existing words.
                        scene.billboardCenterOffset = scene.groupAnchors.size() > 1
                                && scene.groupAnchors.size() == layout.groups.size()
                                ? compositionCenter(pivot, scene.groupAnchors.values()).subtract(center)
                                : new WorldLyricsSpatial.Vector(0, 0, 0);
                    }
                    center = center.add(scene.billboardCenterOffset);
                }
                var cameraUp = WorldLyricsRenderHook.cameraUp(client);
                var destination = scene.billboard.facing(frameClock, center,
                        new WorldLyricsSpatial.Vector(cameraPos.x, cameraPos.y, cameraPos.z),
                        new WorldLyricsSpatial.Vector(cameraUp.x, cameraUp.y, cameraUp.z), geometry.basis());
                billboardRotation = new StudioBillboard.Rotation(center, geometry.basis(), destination);
            }
        }
        for (int pageOffset = 0; pageOffset < lastPage - firstPage; pageOffset++) {
            int pageIndex = limited ? lastPage - 1 - pageOffset : firstPage + pageOffset;
            var group = layout.groups.get(pageIndex);
            if (!groupVisible(layout, group, window, appearanceClock, nativeEntrance)) continue;
            var page = layout.pages.get(pageIndex);
            Anchor anchor;
            if (cameraPose != null) {
                anchor = cameraFollowAnchor(cameraPose, scene, page, group, layout.pages.size() > 1);
            } else if (attached) {
                anchor = playerMotionAnchor(client, cameraPos, scene, motion, page, pageIndex, now);
            } else {
                anchor = scene.compact ? scene.compactAnchor : scene.groupAnchors.get(group.index());
            }
            if (anchor == null) continue;
            boolean spatialHandoff = false;
            if (animate && groundHandoffAt != 0) {
                var key = new HandoffKey(scene.cue.id(), page.startMillis(), page.endMillis());
                Anchor old = HANDOFF_FROM.get(key);
                if (old != null) {
                    Anchor target = anchor;
                    boolean safe = HANDOFF_SAFE.computeIfAbsent(new HandoffSweepKey(key,old,target), k -> clearSweep(client, old, target, 0, 0));
                    if (safe) {
                        double t = StudioGroundPhysics.handoff((frameClock-groundHandoffAt)/1_000_000.0);
                        Anchor intermediate = interpolateAnchor(old,target,t,0);
                        if (physicallyFreePanel(client,intermediate)) { anchor = intermediate; spatialHandoff = true; }
                    }
                }
            }
            boolean fixed2dMode = groundPolicy == null && "2d_fixed".equals(sceneOverride.renderMode());
            if (billboardRotation != null) {
                anchor = rotateCompositionAnchor(anchor, billboardRotation);
            } else if ((fixed2dMode || billboard) && !cameraFollowing) {
                var cameraUp = WorldLyricsRenderHook.cameraUp(client);
                anchor = billboardFacingCamera(anchor, cameraPos.x, cameraPos.y, cameraPos.z,
                        new WorldLyricsSpatial.Vector(cameraUp.x, cameraUp.y, cameraUp.z));
            }
            if (wiggle != 0) {
                anchor = new Anchor(anchor.x + wiggleX, anchor.y + wiggleY, anchor.z, anchor.normalX,
                        anchor.normalY, anchor.normalZ, anchor.rightX, anchor.rightZ, anchor.rotationYaw,
                        anchor.wall, anchor.width, anchor.height, anchor.bands, anchor.distance, anchor.ground, anchor.rightY);
            }
            if (attached && Boolean.getBoolean("lyrica.studioMotionSelfTest")) probeMotionAnchor = anchor;
            boolean covered = !attached && limited && wordCovered(scene, group.index(), anchor, wordView);
            if (covered && !animate) continue;
            double distance = cameraPos.distanceTo(new Vec3d(anchor.x, anchor.y, anchor.z));
            if (distance > 384 || distance < (limited ? 1.05 : .08)) continue;
            double visibility = (pairedBacking ? .94 : 1)
                    * (scene.compact ? 1 : Math.clamp(distance / Math.max(1, anchor.distance * .35), 0, 1));
            if (limited && animate) visibility *= wordCoverageAlpha(scene, group.index(), covered);
            visibility *= 1 - LyricsAnimation.smoother(Math.max(scriptedExit ? 0.0 : yieldProgress, pauseProgress));
            if (billboardRotation == null) {
                visibility *= WorldLyricsSpatial.facingAlpha(panel(anchor), viewpoint(client, cameraPos));
            }
            int rank = attached ? 0 : perspectivePriority(scene, scene.compact ? 0 : group.index(), now);
            if (animate && scene.repairFadeAt > 0 && rank >= 2)
                visibility *= 1 - LyricsAnimation.smoother((frameClock - scene.repairFadeAt) / 180_000_000.0);
            if (animate && scene.handoffAt > 0) visibility *= LyricsAnimation.smoother((frameClock - scene.handoffAt) / 240_000_000.0);
            int anchorIndex = scene.compact ? 0 : group.index();
            long conflictAt = Objects.equals(scene.conflictRanks.get(anchorIndex), rank)
                    ? scene.conflictSince.getOrDefault(anchorIndex, Long.MIN_VALUE) : Long.MIN_VALUE;
            if (conflictAt != Long.MIN_VALUE) visibility *= 1 - LyricsAnimation.smoother((frameClock - conflictAt) / 180_000_000.0);
            long recoveredAt = rank == 0 ? Long.MIN_VALUE : scene.conflictRecoverySince.getOrDefault(anchorIndex, Long.MIN_VALUE);
            if (recoveredAt != Long.MIN_VALUE) visibility *= LyricsAnimation.smoother((frameClock - recoveredAt) / 180_000_000.0);
            if (visibility < .005) continue;
            int piecesBefore = drawnPieces;
            if (animate && cinematicHandoffAt > 0 && !spatialHandoff)
                visibility *= LyricsAnimation.smoother((frameClock - cinematicHandoffAt) / 240_000_000.0);
            double panelTextWidth = page.width();
            double effectiveWorldSize = effectiveWorldSize(preferences);
            double pixelScale = scene.compact
                    ? Math.min(anchor.width * .88 / Math.max(1, (panelTextWidth + 8) * 1.22),
                            anchor.height * .88 / Math.max(1, page.rows().size() * lineHeight * 1.22))
                    : contextualPixelScale(page, anchor, effectiveWorldSize * skyTextSize(scene, group.index()),
                            pairedBacking, lineHeight);
            if (!limited) {
                double accentFit = layout.cue.accents().stream().filter(accent -> accent.tokenIndex() >= group.firstToken()
                        && accent.tokenIndex() < group.endToken()).mapToDouble(WorldLyricsPresentation.Accent::scale).max().orElse(1);
                pixelScale *= group.scale() / Math.max(1, accentFit / (scene.compact ? 1 : 1.18));
            }
            if (cameraPose != null) {
                pixelScale *= cameraPose.screenScaleFactor();
            }
            double angle = limited ? 0 : Math.toRadians(group.rotationDegrees()), cos = Math.cos(angle), sin = Math.sin(angle);
            double effectiveDepth = sceneOverride.extrudeDepth() != null ? sceneOverride.extrudeDepth() : scene.composition.depth();
            int light = Math.clamp(client.world.getLightLevel(BlockPos.ofFloored(anchor.x, anchor.y, anchor.z)), 0, 15);
            int sideColor = sceneOverride.sideColor() != null ? sceneOverride.sideColor() : materialSideColor(preferences, scene.composition, light);
            var drawPage = layout.drawn.get(pageIndex);
            boolean studioPhraseActive = LyricaStudioRuntime.renderEnabled(preferences) && LyricaStudioRuntime.renderEngine().hasPhraseRules(true);
            boolean studioPieceActive = LyricaStudioRuntime.renderEnabled(preferences) && LyricaStudioRuntime.renderEngine().hasPieceRules(true);
            String studioSyncType = !layout.timed ? "line"
                    : (layout.tokens.stream().anyMatch(t -> !t.startsWord()) ? "syllable" : "word");
            StudioContext.LineContext studioLineCtx = (studioPhraseActive || studioPieceActive)
                    ? new StudioContext.LineContext(layout.cue.id(), layout.cue.source().line().text(),
                            layout.cue.source().line().startMillis(), layout.cue.source().line().endMillis(), now,
                            layout.cue.source().backing(), layout.tokens.size(), anchor.distance, scene.openSky,
                            preferences.isWorldLyricsCinematic(), studioSyncType, groundContext(client, anchor, sceneOverride))
                    : null;
            List<StudioOverrides.PieceOverride> studioPhraseOverrides = List.of();
            Map<Integer, StudioWordLayout> studioWordsByKey = Map.of();
            dev.relaylyrics.client.studio.sync.SyncHierarchy.LineNode studioSyncLine = null;
            var studioMusic = studioPhraseActive
                    ? dev.relaylyrics.client.rhythm.MusicRhythm.studioTelemetry(frameClock)
                    : dev.relaylyrics.client.studio.expression.MusicTelemetry.UNAVAILABLE;
            var phraseTransform = StudioOverrides.PieceOverride.EMPTY;
            double chromatic = 0;
            if (studioPhraseActive) {
                long start = studioLineCtx.startMillis();
                long end = studioLineCtx.endMillis();
                var phraseTiming = new dev.relaylyrics.client.studio.animation.AnimationEvaluator.ElementTiming(
                        now, start, end, start, end, 0, 1,
                        LyricaStudioRuntime.renderEngine().transitionOverlapMillis(true) / 1000.0, studioMusic);
                var engine = LyricaStudioRuntime.renderEngine();
                phraseTransform = engine.evaluatePhraseTransform(phraseTiming);
                effectiveDepth = Math.clamp(engine.evaluatePhraseEffect(
                        dev.relaylyrics.client.studio.animation.AnimationModels.AnimProperty.EXTRUDE_DEPTH,
                        phraseTiming, effectiveDepth), 0, 1);
                chromatic = Math.clamp(engine.evaluatePhraseEffect(
                        dev.relaylyrics.client.studio.animation.AnimationModels.AnimProperty.CHROMATIC_ABERRATION,
                        phraseTiming, 0), 0, 1);
                record WordBucket(int key, int rowIndex, double rowWidth, Piece firstPiece,
                                  StringBuilder text, double minX, double maxX, long minStart, long maxEnd,
                                  List<StudioContext.SegmentSnapshot> segments, Set<Integer> tokenIndices) { }
                Map<Integer, WordBucket> buckets = new LinkedHashMap<>();
                for (int r = 0; r < drawPage.rows.size(); r++) {
                    DrawRow measureRow = drawPage.rows.get(r);
                    for (Piece p : measureRow.pieces) {
                        int key = logicalWordKey(layout, p);
                        WordBucket existing = buckets.get(key);
                        if (existing == null) {
                            StringBuilder sb = new StringBuilder(p.text.getString());
                            List<StudioContext.SegmentSnapshot> segs = new ArrayList<>();
                            if (layout.timed) {
                                segs.add(new StudioContext.SegmentSnapshot(0, p.token.text(), p.token.startMillis(), p.token.endMillis(), true));
                            }
                            buckets.put(key, new WordBucket(key, r, measureRow.width, p, sb,
                                    p.x, p.x + p.width, p.token.startMillis(), p.token.endMillis(), segs, new HashSet<>(Set.of(p.tokenIndex))));
                        } else {
                            existing.text.append(p.text.getString());
                            if (layout.timed && existing.tokenIndices.add(p.tokenIndex)) {
                                existing.segments.add(new StudioContext.SegmentSnapshot(existing.segments.size(), p.token.text(), p.token.startMillis(), p.token.endMillis(), true));
                            }
                            buckets.put(key, new WordBucket(key, existing.rowIndex, existing.rowWidth, existing.firstPiece,
                                    existing.text, Math.min(existing.minX, p.x), Math.max(existing.maxX, p.x + p.width),
                                    Math.min(existing.minStart, p.token.startMillis()), Math.max(existing.maxEnd, p.token.endMillis()), existing.segments, existing.tokenIndices));
                        }
                    }
                }
                List<StudioContext.MeasuredWord> measuredWords = new ArrayList<>(buckets.size());
                List<WordBucket> bucketList = new ArrayList<>(buckets.values());
                for (int i = 0; i < bucketList.size(); i++) {
                    WordBucket b = bucketList.get(i);
                    double wordCenterX = (b.minX + b.maxX) * 0.5;
                    double wordWidthPx = Math.max(1.0, b.maxX - b.minX);
                    double lx = layout.phraseOffsets[b.firstPiece.tokenIndex] + b.firstPiece.fragmentX;
                    double lPos = Math.clamp(lx / Math.max(1, layout.phraseWidth), 0, 1);
                    double bx = (wordCenterX - b.rowWidth * 0.5) / Math.max(1.0, lineHeight);
                    double by = (drawPage.rows.size() - 1) / 2.0 - b.rowIndex;
                    double bw = wordWidthPx / Math.max(1.0, lineHeight);
                    measuredWords.add(new StudioContext.MeasuredWord(
                            i, b.firstPiece.tokenIndex, b.firstPiece.wordIndex, group.index(),
                            b.text.toString(), b.minStart, b.maxEnd, bw, 1.0, bx, by, lPos, b.firstPiece.rtl,
                            layout.timed, b.segments));
                }
                var studioPhraseCtx = new StudioContext.PhraseContext(studioLineCtx, activeSongContext, pageIndex, measuredWords, now,
                        new MinecraftWorldView(client, cameraPos, anchor, lineHeight * pixelScale),
                        studioMusic);
                studioSyncLine = dev.relaylyrics.client.studio.sync.SyncHierarchy.fromPhrase(studioPhraseCtx);
                studioPhraseOverrides = LyricaStudioRuntime.renderEngine().evaluatePhrase(true, studioPhraseCtx, true);
                if (Boolean.getBoolean("lyrica.studioSmartLayoutSelfTest") && !studioPhraseOverrides.isEmpty()
                        && SMART_LAYOUT_CUES.add(trackCache + "|" + studioLineCtx.cueId())) {
                    for (int i = 0; i < Math.min(measuredWords.size(), studioPhraseOverrides.size()); i++) {
                        var measured = measuredWords.get(i);
                        var override = studioPhraseOverrides.get(i);
                        dev.relaylyrics.FanDroidMod.LOGGER.info(
                                "Smart layout word [{}] {} '{}' width={} height={} x={} y={} scale={} rotation={}",
                                trackCache, i, measured.text(), measured.baseWidth(), measured.baseHeight(),
                                measured.baseX() + (override.offsetX() == null ? 0 : override.offsetX()),
                                measured.baseY() + (override.offsetY() == null ? 0 : override.offsetY()),
                                override.scaleMultiplier(), override.rotationDegrees());
                    }
                }
                if (!studioPhraseOverrides.isEmpty() && !attached && !limited) {
                    double fit = dev.relaylyrics.client.studio.composition.StudioAdaptiveFit.factor(
                            measuredWords, studioPhraseOverrides, phraseTransform, lineHeight * pixelScale,
                            anchor.width, anchor.height, group.rotationDegrees());
                    int fitKey = scene.compact ? -1 : group.index();
                    var fitState = scene.studioFit.computeIfAbsent(fitKey,
                            ignored -> new dev.relaylyrics.client.studio.composition.StudioAdaptiveFit.State());
                    pixelScale *= fitState.update(fit, frameClock);
                }
                if (!studioPhraseOverrides.isEmpty()) {
                    studioWordsByKey = new HashMap<>(bucketList.size());
                    for (int i = 0; i < bucketList.size() && i < studioPhraseOverrides.size(); i++) {
                        WordBucket b = bucketList.get(i);
                        double wordCenterX = (b.minX + b.maxX) * 0.5;
                        studioWordsByKey.put(b.key, new StudioWordLayout(
                                i, wordCenterX, Math.max(1.0, b.maxX - b.minX), b.rowWidth, studioPhraseOverrides.get(i)));
                    }
                }
            }
            boolean studioCharActive = LyricaStudioRuntime.renderEnabled(preferences) && LyricaStudioRuntime.renderEngine().hasCharAnimations(true);
            double extrude = Math.clamp(effectiveDepth * Math.clamp(anchor.distance / 6, .5, 43), 0, .65);
            boolean circle = motion != null && motion.mode() == StudioPlayerMotion.Mode.CIRCLE;
            Map<Integer, Anchor> circleAnchors = circle ? new HashMap<>() : Map.of();
            int[] circleSlots = circle ? new int[layout.tokens.size()] : null;
            int circleWordCount = 0;
            if (circle) {
                for (int i = 0; i < circleSlots.length; i++) {
                    if (i == 0 || layout.tokens.get(i).startsWord()) circleWordCount++;
                    circleSlots[i] = circleWordCount - 1;
                }
            }
            float phraseUnit = (float) (lineHeight * pixelScale);
            var phrasePose = dev.relaylyrics.client.studio.StudioRenderTransform.phrase(phraseTransform, phraseUnit);
            var phraseBasis = phrasePose == null ? null : new org.joml.Matrix4f(phrasePose).setTranslation(0, 0, 0);
            var phrasePosition = SCRATCH_PHRASE_POSITION.zero();
            int ringSize = circleWordCount;
            var physics = sceneOverride.groundPhysics();
            boolean landingMotion = animate && !spatialHandoff && groundPolicy != null && !groundFlight && anchor.ground
                    && physics != null && physics.active();
            var impactQuality = ADAPTIVE_QUALITY.effects(distance,shaderActive);
            // Always-visible glyphs use a separate late pass. Ground decorations must remain depth-tested.
            // Until separate decoration submissions exist, omit them in this mode instead of leaking through terrain.
            boolean drawImpactShadow = landingMotion && !seeThrough && physics.contactShadow() && impactQuality.shadows();
            int impactParticles = landingMotion && !seeThrough && physics.impactParticles() ? impactQuality.particles() : 0;
            int impactSegments = landingMotion && !seeThrough && physics.impactWave() ? impactQuality.waveSegments() : 0;
            // A page shares one collision envelope and one musical sample per falling unit.
            double permittedHeightRatio = -1;
            Map<Integer, StudioGroundPhysics.Sample> landingSamples = landingMotion
                    && physics.effectiveUnit() != StudioGroundPhysics.Unit.CHARACTER ? new HashMap<>() : null;
            int totalPagePieces = 0;
            for (DrawRow r : drawPage.rows) totalPagePieces += r.pieces.size();
            int pagePieceIdx = 0;
            SCRATCH_DECORATED_WORDS.clear();
            SCRATCH_IMPACTED_UNITS.clear();
            Set<Integer> decoratedWords = SCRATCH_DECORATED_WORDS;
            Set<Integer> impactedUnits = SCRATCH_IMPACTED_UNITS;
            Map<Integer, Integer> nextCharByWord = Map.of();
            if (studioSyncLine != null) {
                SCRATCH_NEXT_CHAR_BY_WORD.clear();
                nextCharByWord = SCRATCH_NEXT_CHAR_BY_WORD;
            }
            for (int rowIndex = 0; rowIndex < drawPage.rows.size(); rowIndex++) {
                DrawRow row = drawPage.rows.get(rowIndex);
                double rowY = ((drawPage.rows.size() - 1) / 2.0 - rowIndex) * lineHeight * pixelScale;
                for (Piece piece : row.pieces) {
                    int currentPieceIdx = pagePieceIdx++;
                    int logicalWord = logicalWordKey(layout, piece);
                    int wordCharIndex = studioSyncLine == null ? 0 : nextCharByWord.merge(logicalWord, 1, Integer::sum) - 1;
                    boolean sungOnly = layout.studioTimeline == null && (sceneOverride.sungOnly() != null
                            ? sceneOverride.sungOnly() : preferences.isWorldLyricsSungOnly());
                    if (sungOnly && now < piece.token.startMillis()) continue;
                    long entry = animate ? piece.entryStart : piece.token.startMillis();
                    long appearanceTime = appearanceClock;
                    double letterX = layout.phraseOffsets[piece.tokenIndex] + piece.fragmentX;
                    var appearance = layout.studioTimeline != null
                            ? WorldLyricsPresentation.sampleScriptReveal(layout.cue, window, piece.tokenIndex,
                                    appearanceTime, layout.studioTimeline.startsAt(piece.tokenIndex), nativeEntrance)
                            : sungOnly
                            ? WorldLyricsPresentation.revealSungToken(layout.cue, piece.token,
                                    limited ? WorldLyricsPresentation.sampleReading(layout.cue, window, piece.tokenIndex, appearanceTime, nativeEntrance, shaderActive)
                                            : WorldLyricsPresentation.sample(layout.cue, layout.tokens, window, piece.tokenIndex, appearanceTime, nativeEntrance),
                                    now, nativeEntrance)
                            : limited
                            ? WorldLyricsPresentation.sampleReadingLetter(layout.cue, window, piece.tokenIndex, appearanceTime, nativeEntrance,
                                    shaderActive, layout.phraseOffsets, layout.phraseWidth, letterX)
                            : fullPhrase ? WorldLyricsPresentation.samplePhraseLetter(layout.cue, layout.tokens, window,
                                    piece.tokenIndex, appearanceTime, nativeEntrance, letterX / Math.max(1, layout.phraseWidth))
                            : WorldLyricsPresentation.sampleLetter(layout.cue, window, piece.tokenIndex,
                                    appearanceTime, entry, piece.token.endMillis(), nativeEntrance);
                    double progress = LyricsAnimation.timedProgress(now, piece.token.startMillis(), piece.token.endMillis());
                    StudioWordLayout studioWord = studioWordsByKey.get(logicalWord);
                    StudioOverrides.PieceOverride studioPiece = StudioOverrides.PieceOverride.EMPTY;
                    if (studioWord != null) {
                        studioPiece = studioWord.override();
                    } else if (studioPieceActive) {
                        double linePos = Math.clamp(letterX / Math.max(1, layout.phraseWidth), 0, 1);
                        var prevToken = piece.tokenIndex > 0 ? layout.tokens.get(piece.tokenIndex - 1) : null;
                        var nextToken = piece.tokenIndex + 1 < layout.tokens.size() ? layout.tokens.get(piece.tokenIndex + 1) : null;
                        var prevWord = prevToken == null ? StudioContext.NeighborWord.EMPTY
                                : new StudioContext.NeighborWord(prevToken.text(), piece.tokenIndex - 1, prevToken.startMillis(), prevToken.endMillis());
                        var nextWord = nextToken == null ? StudioContext.NeighborWord.EMPTY
                                : new StudioContext.NeighborWord(nextToken.text(), piece.tokenIndex + 1, nextToken.startMillis(), nextToken.endMillis());
                        var tokenCtx = new StudioContext.TokenContext(studioLineCtx, piece.tokenIndex, piece.wordIndex,
                                group.index(), piece.text.getString(), piece.token.startMillis(), piece.token.endMillis(),
                                progress, linePos, piece.rtl, activeSongContext, prevWord, nextWord);
                        studioPiece = LyricaStudioRuntime.renderEngine().evaluatePiece(true, tokenCtx);
                    }
                    if (studioCharActive) {
                        var charTiming = new dev.relaylyrics.client.studio.animation.AnimationEvaluator.ElementTiming(
                                now, layout.cue.source().line().startMillis(), layout.cue.source().line().endMillis(),
                                layout.studioTimeline == null ? piece.glyphStart
                                        : layout.studioTimeline.startsAt(piece.tokenIndex), piece.glyphEnd,
                                currentPieceIdx, Math.max(1, totalPagePieces),
                                LyricaStudioRuntime.renderEngine().transitionOverlapMillis(true) / 1000.0, studioMusic);
                        studioPiece = LyricaStudioRuntime.renderEngine().evaluateCharAnimation(true, studioPiece, charTiming);
                    }
                    if (studioSyncLine != null && studioWord != null && studioWord.index() < studioSyncLine.words().size()) {
                        var syncWord = studioSyncLine.words().get(studioWord.index());
                        studioPiece = LyricaStudioRuntime.renderEngine().evaluateCharSync(true, studioPiece, syncWord, wordCharIndex, now);
                    }
                    var visuals = studioPiece.visuals();
                    double wordFraction = studioWord == null ? 0.5 : Math.clamp(
                            0.5 + (piece.x + piece.width * 0.5 - studioWord.centerX())
                                    / studioWord.widthPx(), 0, 1);
                    double pieceAlpha = visibility * appearance.alpha()
                            * (studioPiece.alphaMultiplier() == null ? 1.0 : studioPiece.alphaMultiplier());
                    if (phraseTransform.alphaMultiplier() != null) pieceAlpha *= phraseTransform.alphaMultiplier();
                    if (pieceAlpha <= .016) continue;
                    int word = logicalWord;
                    if (!emittedWords.contains(word)) {
                        if (!fullPhrase && visibleWords >= WorldLyricsPresentation.MAX_WORDS) continue;
                        emittedWords.add(word); visibleWords++;
                    }
                    piece.segmentMotion.sample(piece.token.startMillis(), piece.token.endMillis(), now, frameClock, nativeEntrance && layout.timed);
                    if (piece.glyphMotion != null) piece.glyphMotion.sample(piece.glyphStart, piece.glyphEnd, now, frameClock, nativeEntrance && layout.timed);
                    double segmentScale = 1 + (piece.segmentMotion.scale() - 1) * strength;
                    double glyphScale = 1 + ((piece.glyphMotion == null ? 1 : piece.glyphMotion.scale()) - 1) * strength;
                    // Timed syllables share one word. Their animation can lift and stretch
                    // vertically, but each fragment must stay inside its measured horizontal slot.
                    boolean splitWord = layout.timed && word + 1 < layout.tokens.size()
                            && !layout.tokens.get(word + 1).startsWord();
                    double center = (splitWord ? piece.x + piece.width / 2 - row.width / 2
                            : piece.segmentCenter - row.width / 2
                                    + (piece.x + piece.width / 2 - piece.segmentCenter) * segmentScale) * pixelScale;
                    double exitScale = 1, exitY = 0, exitDepth = 0;
                    if (exitProgress > 0) {
                        double position = (piece.x + piece.width / 2) / Math.max(1, row.width);
                        var exit = WorldLyricsPresentation.exitMotion(layout.cue, exitProgress, piece.rtl ? 1 - position : position);
                        exitScale = shaderActive ? WorldLyricsPresentation.shaderExitScale(exitProgress) : exit.scale();
                        exitY = exit.offsetY();
                        exitDepth = exit.offsetDepth();
                    }
                    StudioOverrides.PieceOverride wordOverride = studioWord != null ? studioWord.override() : studioPiece;
                    double studioScale = wordOverride.scaleMultiplier() == null ? 1.0 : wordOverride.scaleMultiplier();
                    float scale = (float) (pixelScale * segmentScale * glyphScale * appearance.scale() * exitScale * studioScale);
                    float horizontalScale = splitWord ? (float) (pixelScale * exitScale * appearance.scale() * studioScale) : scale;
                    double elevation = (piece.segmentMotion.elevation()
                            + (piece.glyphMotion == null ? 0 : piece.glyphMotion.elevation())) * renderer.fontHeight * pixelScale * strength;
                    boolean studioTransform = studioWord != null && !studioPiece.isEmpty();
                    double glyphRelX = studioTransform ? (piece.x + piece.width * 0.5) - studioWord.centerX() : 0.0;
                    double wordCenterSide = studioTransform ? (studioWord.centerX() - row.width / 2.0) * pixelScale : center;
                    double localSide = wordCenterSide * (limited ? appearance.scale() : 1)
                            + (appearance.offsetX() + (wordOverride.offsetX() == null ? 0 : wordOverride.offsetX())) * lineHeight * pixelScale;
                    // Independent blocks already express the staircase; retain only its entry movement locally.
                    double localOffset = appearance.offsetY() + exitY + (wordOverride.offsetY() == null ? 0 : wordOverride.offsetY());
                    if (scene.cue.composition() == WorldLyricsPresentation.Composition.STAIRCASE)
                        localOffset += (WorldLyricsPresentation.groupIndex(scene.cue, piece.tokenIndex) % WorldLyricsPresentation.MAX_GROUPS) * .45;
                    if (visuals != null && visuals.textPath() != null) {
                        var path = visuals.textPath();
                        double u = wordFraction - 0.5;
                        double lift = switch (path.kind()) {
                            case "wave", "sine" -> Math.sin(u * 2 * Math.PI * path.frequency() + path.phase());
                            default -> 1 - 4 * u * u;
                        };
                        localOffset += path.amplitude() * lift;
                    }
                    double localUp = rowY + localOffset * lineHeight * pixelScale + renderer.fontHeight * scale / 2 + elevation;
                    if (studioPhraseActive && studioWord != null) {
                        var tSpec = LyricaStudioRuntime.renderEngine().transitionSpec(true);
                        if (tSpec.preserveMatchingWords() && tSpec.durationSec() > 0.01
                                && !scene.cue.source().backing() && !scriptedTail
                                && scene.cue.source().line().startMillis() >= morphLastLineStart) {
                            String curLineId = scene.cue.id();
                            if (!curLineId.equals(morphLastLineId)) {
                                MORPH_PREV_WORD_POS.clear();
                                MORPH_PREV_WORD_POS.putAll(MORPH_CUR_WORD_POS);
                                MORPH_CUR_WORD_POS.clear();
                                morphLastLineId = curLineId;
                                morphLastLineStart = scene.cue.source().line().startMillis();
                            }
                            String rawWord = studioSyncLine != null && studioWord.index() < studioSyncLine.words().size()
                                    ? studioSyncLine.words().get(studioWord.index()).text()
                                    : String.valueOf(studioWord.index());
                            String normalized = rawWord.strip().toLowerCase(java.util.Locale.ROOT);
                            int occurrence = 0;
                            if (studioSyncLine != null) for (int k = 0; k < studioWord.index(); k++) {
                                if (normalized.equals(studioSyncLine.words().get(k).text().strip().toLowerCase(java.util.Locale.ROOT))) occurrence++;
                            }
                            String normKey = normalized + "|" + occurrence;
                            MORPH_CUR_WORD_POS.put(normKey, new double[]{ localSide, localUp });
                            double[] prevPos = MORPH_PREV_WORD_POS.get(normKey);
                            double lineAgeSec = (now - scene.cue.source().line().startMillis()) / 1000.0;
                            if (prevPos != null && lineAgeSec >= 0.0 && lineAgeSec < tSpec.durationSec()) {
                                double u = Math.clamp(lineAgeSec / tSpec.durationSec(), 0.0, 1.0);
                                double eased = u < 0.5 ? 4 * u * u * u : 1 - Math.pow(-2 * u + 2, 3) / 2.0;
                                localSide = prevPos[0] + (localSide - prevPos[0]) * eased;
                                localUp = prevPos[1] + (localUp - prevPos[1]) * eased;
                            }
                        }
                    }
                    if (circle && studioWord != null) {
                        localSide -= wordCenterSide;
                        localUp -= rowY;
                    }
                    double side = localSide * cos - localUp * sin;
                    double up = localSide * sin + localUp * cos;
                    matrices.push();
                    double depthLimit = depthMotionLimit(anchor);
                    double depthOffset = Math.clamp((appearance.offsetDepth() + exitDepth)
                            * lineHeight * pixelScale, -depthLimit, depthLimit);
                    if (wordOverride.offsetDepth() != null) {
                        double scriptLimit = anchor.wall || anchor.ground ? depthLimit : .8;
                        depthOffset += Math.clamp(wordOverride.offsetDepth() * lineHeight * pixelScale,
                                -scriptLimit, scriptLimit);
                    }
                    if (phrasePose != null) {
                        float pivotY = (float) (renderer.fontHeight * pixelScale / 2);
                        phrasePose.transformPosition((float) side, (float) up - pivotY, (float) depthOffset, phrasePosition);
                        side = phrasePosition.x;
                        up = phrasePosition.y + pivotY;
                        depthOffset = phrasePosition.z;
                    }
                    Anchor glyphAnchor = anchor;
                    if (circle && studioWord != null) {
                        var ringAnchor = circleAnchors.computeIfAbsent(logicalWord, key -> playerMotionAnchor(
                                client, cameraPos, scene, motion, page, 0, now, circleSlots[piece.tokenIndex], ringSize));
                        if (ringAnchor == null) {
                            matrices.pop();
                            continue;
                        }
                        glyphAnchor = ringAnchor;
                    }
                    var landing = StudioGroundPhysics.Sample.REST;
                    if (landingMotion) {
                        double floor = GROUND_HEIGHTS.getOrDefault(anchor, anchor.y);
                        double terrainDelta = 0;
                        // Keep the entire word rigid; the single-row restriction avoids stacking words into one another.
                        if (physics.followTerrain() && drawPage.rows.size() == 1 && Math.abs(anchor.normalY) < .25) {
                            double wordHalf = Math.max(.08, piece.wordWidth * pixelScale * .60);
                            terrainDelta = wordSupport(client, anchor, logicalWord, pageIndex, wordCenterSide, wordHalf);
                        }
                        int sampleKey = StudioGroundPhysics.sampleKey(physics.effectiveUnit(), logicalWord, currentPieceIdx);
                        landing = landingSamples == null ? null : landingSamples.get(sampleKey);
                        if (landing == null) {
                            long start = piece.token.startMillis(), end = piece.token.endMillis();
                            switch (physics.effectiveUnit()) {
                                case CHARACTER -> { start = piece.glyphStart; end = piece.glyphEnd; }
                                case WORD -> {
                                    int first = piece.tokenIndex, last = first;
                                    while (first > 0 && !layout.tokens.get(first).startsWord()) first--;
                                    while (last + 1 < layout.tokens.size() && !layout.tokens.get(last + 1).startsWord()) last++;
                                    start = layout.tokens.get(first).startMillis(); end = layout.tokens.get(last).endMillis();
                                }
                                case CHUNK -> { start = page.startMillis(); end = page.endMillis(); }
                                case PHRASE -> { start = layout.cue.source().line().startMillis(); end = layout.cue.source().line().endMillis(); }
                            }
                            landing = StudioGroundPhysics.sample(physics, now, start, end);
                            if (landingSamples != null) landingSamples.put(sampleKey, landing);
                        }
                        // Settled glyphs do not spend collision budget on an invisible fall.
                        if ((landing.lift() > 0 || landing.impact() > 0) && permittedHeightRatio < 0) {
                            double requested = physics.effectiveHeight();
                            permittedHeightRatio = requested <= 0 ? 0 : permittedFall(client, anchor, requested) / requested;
                        }
                        double heightRatio = Math.max(0, permittedHeightRatio);
                        double lift = landing.lift() * heightRatio;
                        // Effects are local, deterministic and never spawn world entities.
                        if (GROUND_HEIGHTS.containsKey(anchor) && Math.abs(anchor.normalY) < .8) {
                            matrices.pop();
                            if (drawImpactShadow) drawContactShadow(renderer, piece, cameraPos, anchor, side, scale, pieceAlpha,
                                    matrices, consumers, floor + terrainDelta);
                            int impactKey = switch (physics.effectiveUnit()) {
                                case CHARACTER -> currentPieceIdx;
                                case WORD -> logicalWord;
                                case CHUNK, PHRASE -> -1;
                            };
                            if (heightRatio > 0 && landing.impact() > .02 && impactDraws < impactQuality.impacts()
                                    && (impactParticles > 0 || impactSegments > 0) && impactedUnits.add(impactKey)) {
                                impactDraws++;
                                double centerSide = physics.effectiveUnit() == StudioGroundPhysics.Unit.CHARACTER ? side
                                        : physics.effectiveUnit() == StudioGroundPhysics.Unit.WORD ? wordCenterSide : 0;
                                if (dev.relaylyrics.client.studio.particles.LyricsParticleRuntime.isActive()) {
                                    boolean isImpactSung = piece.token.startMillis() <= now && now <= piece.token.endMillis();
                                    var impactCtx = new dev.relaylyrics.client.studio.particles.LyricsParticleRuntime.WordEmissionContext(
                                            piece.text.getString(), logicalWord, group.endToken(), false, isImpactSung,
                                            logicalWord == 0, false,
                                            anchor.x + anchor.rightX * centerSide, floor + terrainDelta + .035, anchor.z + anchor.rightZ * centerSide,
                                            anchor.rightX, anchor.rightY, anchor.rightZ,
                                            0, 1, 0,
                                            Math.max(0.2, piece.width * scale), Math.max(0.2, renderer.fontHeight * scale),
                                            0xFFFFFF, sideColor, anchor.distance);
                                    dev.relaylyrics.client.studio.particles.LyricsParticleRuntime.onWordEvent(
                                            dev.relaylyrics.client.studio.particles.ParticleSpec.Trigger.ON_GROUND_IMPACT,
                                            impactCtx, dev.relaylyrics.client.rhythm.MusicRhythm.studioTelemetry(frameClock),
                                            adaptiveTier, frameClock);
                                }
                                matrices.push();
                                matrices.translate(anchor.x + anchor.rightX*centerSide-cameraPos.x,
                                        floor+terrainDelta+.035-cameraPos.y, anchor.z+anchor.rightZ*centerSide-cameraPos.z);
                                WorldLyricsOutline.drawGroundImpact(matrices.peek().getPositionMatrix(), consumers, landing.impact(),
                                        Math.clamp(anchor.height*.28,.12,.7), impactParticles, impactSegments);
                                matrices.pop();
                            }
                            matrices.push();
                        }
                        // The transform is in world Y, even for horizontally oriented glyphs.
                        matrices.translate(0, terrainDelta + lift, 0);
                        if (heightRatio <= 0) landing = StudioGroundPhysics.Sample.REST;
                    }
                    place(matrices, cameraPos, glyphAnchor, side, up, depthOffset);
                    if (phraseBasis != null) {
                        matrices.peek().getPositionMatrix().mul(phraseBasis);
                    }
                    // Word-level transform around word pivot
                    double wordAngle = angle + (wordOverride.rotationDegrees() == null ? 0 : Math.toRadians(wordOverride.rotationDegrees()));
                    double wordRotX = wordOverride.rotationX() == null ? 0 : Math.toRadians(wordOverride.rotationX());
                    double wordRotY = wordOverride.rotationY() == null ? 0 : Math.toRadians(wordOverride.rotationY());
                    double wordAnchorX = wordOverride.anchorX() != null ? wordOverride.anchorX() * piece.wordWidth * pixelScale : 0.0;
                    double wordAnchorY = wordOverride.anchorY() != null ? wordOverride.anchorY() * lineHeight * pixelScale : 0.0;
                    if (Math.abs(wordAnchorX) > 1e-5 || Math.abs(wordAnchorY) > 1e-5) {
                        matrices.translate((float) wordAnchorX, (float) wordAnchorY, 0f);
                    }
                    matrices.multiply(new Quaternionf().rotateZ((float) wordAngle).rotateY((float) wordRotY).rotateX((float) wordRotX));
                    float wsx = horizontalScale * (wordOverride.scaleX() != null ? wordOverride.scaleX().floatValue() : 1.0f);
                    float wsy = scale * (wordOverride.scaleY() != null ? wordOverride.scaleY().floatValue() : 1.0f);
                    float wsz = scale * (wordOverride.scaleZ() != null ? wordOverride.scaleZ().floatValue() : 1.0f);
                    matrices.scale(wsx * (float) landing.scaleX(), -wsy * (float) landing.scaleY(), wsz);
                    if (studioPiece.skewX() != null || studioPiece.skewY() != null) {
                        float shX = studioPiece.skewX() != null ? (float) Math.tan(Math.toRadians(studioPiece.skewX())) : 0f;
                        float shY = studioPiece.skewY() != null ? (float) Math.tan(Math.toRadians(studioPiece.skewY())) : 0f;
                        // Y is flipped (-wsy) so negate shX and pivot around vertical glyph midpoint (4.5)
                        matrices.translate(0f, 4.5f, 0f);
                        matrices.peek().getPositionMatrix().mul(new org.joml.Matrix4f(
                                1f, -shY, 0f, 0f,
                                -shX, 1f, 0f, 0f,
                                0f, 0f, 1f, 0f,
                                0f, 0f, 0f, 1f));
                        matrices.translate(0f, -4.5f, 0f);
                    }
                    if (visuals != null && decoratedWords.add(logicalWord)) {
                        double width = studioWord == null ? piece.width : studioWord.widthPx();
                        WorldLyricsOutline.drawDecorations(visuals, matrices.peek().getPositionMatrix(), consumers,
                                width, renderer.fontHeight, pieceAlpha);
                    }
                    if (visuals != null && visuals.mask() != null) {
                        var mask = visuals.mask();
                        boolean inside = wordFraction <= mask.progress();
                        if (inside == mask.inverted()) {
                            matrices.pop();
                            continue;
                        }
                    }
                    int wordCharCount = studioWord != null && studioSyncLine != null
                            ? studioSyncLine.words().get(studioWord.index()).characters().size() : 1;
                    double charSpaceShift = studioPiece.charSpacing() != null
                            ? studioPiece.charSpacing() * (wordCharIndex - (wordCharCount - 1) * 0.5) * lineHeight * .14 : 0.0;
                    if ((studioTransform && Math.abs(glyphRelX) > 1e-4) || Math.abs(charSpaceShift) > 1e-4) {
                        matrices.translate((float) (glyphRelX + charSpaceShift), 0f, 0f);
                    }
                    // Character-level transform around character's own pivot
                    if (studioWord != null) {
                        double charX = dev.relaylyrics.client.studio.StudioRenderTransform.delta(studioPiece.offsetX(), wordOverride.offsetX());
                        double charY = dev.relaylyrics.client.studio.StudioRenderTransform.delta(studioPiece.offsetY(), wordOverride.offsetY());
                        double charZ = dev.relaylyrics.client.studio.StudioRenderTransform.delta(studioPiece.offsetDepth(), wordOverride.offsetDepth());
                        matrices.translate((float) (charX * lineHeight), (float) (-charY * lineHeight),
                                (float) (charZ * lineHeight));
                        float charPivotY = renderer.fontHeight * .5f;
                        matrices.translate(0f, charPivotY, 0f);
                        float charScale = (float) ((studioPiece.scaleMultiplier() == null ? 1 : studioPiece.scaleMultiplier()) / studioScale);
                        double cRotZ = (studioPiece.rotationDegrees() != null ? studioPiece.rotationDegrees() : 0.0)
                                - (wordOverride.rotationDegrees() != null ? wordOverride.rotationDegrees() : 0.0);
                        double cRotX = (studioPiece.rotationX() != null ? studioPiece.rotationX() : 0.0)
                                - (wordOverride.rotationX() != null ? wordOverride.rotationX() : 0.0);
                        double cRotY = (studioPiece.rotationY() != null ? studioPiece.rotationY() : 0.0)
                                - (wordOverride.rotationY() != null ? wordOverride.rotationY() : 0.0);
                        if (Math.abs(cRotZ) > 1e-4 || Math.abs(cRotX) > 1e-4 || Math.abs(cRotY) > 1e-4) {
                            matrices.multiply(new Quaternionf()
                                    .rotateZ((float) Math.toRadians(cRotZ))
                                    .rotateY((float) Math.toRadians(cRotY))
                                    .rotateX((float) Math.toRadians(cRotX)));
                        }
                        float csx = (studioPiece.scaleX() != null ? studioPiece.scaleX().floatValue() : 1.0f)
                                / Math.max(0.01f, wordOverride.scaleX() != null ? wordOverride.scaleX().floatValue() : 1.0f);
                        float csy = (studioPiece.scaleY() != null ? studioPiece.scaleY().floatValue() : 1.0f)
                                / Math.max(0.01f, wordOverride.scaleY() != null ? wordOverride.scaleY().floatValue() : 1.0f);
                        float csz = (studioPiece.scaleZ() != null ? studioPiece.scaleZ().floatValue() : 1.0f)
                                / Math.max(0.01f, wordOverride.scaleZ() != null ? wordOverride.scaleZ().floatValue() : 1.0f);
                        if (Math.abs(csx - 1f) > 1e-4 || Math.abs(csy - 1f) > 1e-4 || Math.abs(csz - 1f) > 1e-4) {
                            matrices.scale(csx, csy, csz);
                        }
                        matrices.scale(charScale, charScale, charScale);
                        matrices.translate(0f, -charPivotY, 0f);
                    }
                    double boundary = (piece.rtl ? 1 - progress : progress) * piece.fragmentWidth - piece.fragmentX - piece.width / 2;
                    int face = studioPiece.faceColor() != null ? studioPiece.faceColor()
                            : sceneOverride.faceColor() != null ? sceneOverride.faceColor()
                            : appearance.color() < 0 ? preferences.getWorldLyricsFaceColor() : appearance.color();
                    double firstEdge = piece.rtl ? 1 - (piece.fragmentX + piece.width) / Math.max(1, piece.fragmentWidth)
                            : piece.fragmentX / Math.max(1, piece.fragmentWidth);
                    var sungColor = preferences.getSungTextColor();
                    if (studioPiece.faceColor() == null && sceneOverride.faceColor() == null && progress > firstEdge && (layout.timed || wordOnly || sungColor.mode() != SungTextColor.Mode.DEFAULT)) {
                        double offset = layout.phraseOffsets[piece.tokenIndex], total = layout.phraseWidth;
                        if (sungColor.scope() == SungTextColor.Scope.WORD) {
                            var range = layout.wordRanges[piece.tokenIndex];
                            if (layout.timed) {
                                offset -= range.start;
                                total = range.width;
                            } else {
                                offset = piece.rtl ? piece.wordOffset + piece.wordWidth - piece.fragmentWidth : -piece.wordOffset;
                                total = piece.wordWidth;
                            }
                        }
                        face = preferences.sungGlyphColor(face, progress, piece.fragmentX, piece.width,
                                piece.fragmentWidth, piece.rtl, offset, total);
                    }
                    int pieceSideColor = studioPiece.sideColor() != null ? studioPiece.sideColor() : sideColor;
                    if (Boolean.FALSE.equals(sceneOverride.ambientLight())) {
                        face = applyStudioLighting(face, studioPiece, 15);
                        pieceSideColor = applyStudioLighting(pieceSideColor, studioPiece, 15);
                    } else {
                        face = applyStudioLighting(face, studioPiece, scene.worldLight);
                        pieceSideColor = applyStudioLighting(pieceSideColor, studioPiece, scene.worldLight);
                    }
                    boolean sceneVolumetric = "2d_fixed".equals(sceneOverride.renderMode()) || "2d".equals(sceneOverride.renderMode())
                            ? false : ("3d".equals(sceneOverride.renderMode()) ? true : (preferences.isWorldLyricsVolumetric() || appearance.volumetric()));
                    boolean pieceVolumetric = studioPiece.volumetric() != null ? studioPiece.volumetric() : sceneVolumetric;
                    boolean hollowMode = Boolean.TRUE.equals(studioPiece.hollow()) || Boolean.FALSE.equals(studioPiece.fillEnabled());
                    double pieceDepth = (!scene.compact || wordOnly || billboard) && pieceVolumetric && !hollowMode && !seeThrough
                            ? extrude * exitScale : 0;
                    boolean smoothFont = isSmoothStudioFont(studioPiece, sceneOverride, preferences);
                    boolean smoothBold = Boolean.TRUE.equals(studioPiece.bold()) && smoothFont;
                    Text renderText = (studioPiece.hasTextStyle() || sceneOverride.textCase() != null || sceneOverride.fontFamily() != null)
                            ? applyStudioTextStyle(piece.text, studioPiece, sceneOverride, smoothFont) : piece.text;
                    boolean mesh = pieceDepth > .001 && WorldTextMesh.drawBudgeted(renderText,
                            matrices.peek().getPositionMatrix(), consumers, (float) (-piece.width / 2), (float) (pieceDepth / scale),
                            face, pieceSideColor, (float) (pieceAlpha * (layout.timed ? progress <= 0 ? .46 : progress >= 1 ? .82 : 1 : 1)),
                            layout.timed && progress > 0 && progress < 1 ? (float) boundary : null,
                            piece.rtl, scene.studioSettings.bevel() != null ? scene.studioSettings.bevel()
                                    : effectiveStyle == WorldLyricsExperience.Style.SCULPTED, frameBudget);
                    drawnPieces++; if (mesh) drawnMeshes++;
                    if (dev.relaylyrics.client.studio.particles.LyricsParticleRuntime.isActive() && pieceAlpha > .05) {
                        boolean isSungNow = layout.timed && now >= piece.token.startMillis() && now <= piece.token.endMillis();
                        boolean isEmphasis = group.scale() > 1.08 || (studioPiece.scaleMultiplier() != null && studioPiece.scaleMultiplier() > 1.15);
                        int gradEnd = studioPiece.gradientEnd() != null ? studioPiece.gradientEnd() : pieceSideColor;
                        double lyricScale = Math.clamp(scale / 0.035, 0.4, 6.0);
                        var poseMat = matrices.peek().getPositionMatrix();
                        float halfH = renderer.fontHeight * 0.5f;
                        var pCenter = new org.joml.Vector3f(0f, halfH, 0f).mulPosition(poseMat);
                        var pRight = new org.joml.Vector3f((float) (piece.width * 0.5), halfH, 0f).mulPosition(poseMat);
                        var pTop = new org.joml.Vector3f(0f, 0f, 0f).mulPosition(poseMat);
                        double rdx = pRight.x - pCenter.x, rdy = pRight.y - pCenter.y, rdz = pRight.z - pCenter.z;
                        double rLen = Math.hypot(rdx, Math.hypot(rdy, rdz));
                        double udx = pTop.x - pCenter.x, udy = pTop.y - pCenter.y, udz = pTop.z - pCenter.z;
                        double uLen = Math.hypot(udx, Math.hypot(udy, udz));
                        double rx = rLen > 1e-5 ? rdx / rLen : anchor.rightX;
                        double ry = rLen > 1e-5 ? rdy / rLen : anchor.rightY;
                        double rz = rLen > 1e-5 ? rdz / rLen : anchor.rightZ;
                        double ux = uLen > 1e-5 ? udx / uLen : 0.0;
                        double uy = uLen > 1e-5 ? udy / uLen : 1.0;
                        double uz = uLen > 1e-5 ? udz / uLen : 0.0;
                        var pCtx = new dev.relaylyrics.client.studio.particles.LyricsParticleRuntime.WordEmissionContext(
                                piece.text.getString(), logicalWord, Math.max(1, group.endToken()), isEmphasis, isSungNow,
                                logicalWord == 0, logicalWord + 1 >= group.endToken(),
                                cameraPos.x + pCenter.x, cameraPos.y + pCenter.y, cameraPos.z + pCenter.z,
                                rx, ry, rz, ux, uy, uz,
                                Math.max(0.15, rLen * 2.0), Math.max(0.15, uLen * 2.0),
                                face, gradEnd, anchor.distance, lyricScale, seeThrough);
                        var pTelemetry = dev.relaylyrics.client.rhythm.MusicRhythm.studioTelemetry(frameClock);
                        if (!scene.particlePhraseStarted) {
                            scene.particlePhraseStarted = true;
                            dev.relaylyrics.client.studio.particles.LyricsParticleRuntime.onWordEvent(
                                    dev.relaylyrics.client.studio.particles.ParticleSpec.Trigger.ON_PHRASE_START,
                                    pCtx, pTelemetry, adaptiveTier, frameClock);
                        }
                        if (scene.particleEntered.add(logicalWord)) {
                            dev.relaylyrics.client.studio.particles.LyricsParticleRuntime.onWordEvent(
                                    dev.relaylyrics.client.studio.particles.ParticleSpec.Trigger.ON_ENTER,
                                    pCtx, pTelemetry, adaptiveTier, frameClock);
                        }
                        if (isSungNow && scene.particleSung.add(logicalWord)) {
                            dev.relaylyrics.client.studio.particles.LyricsParticleRuntime.onWordEvent(
                                    dev.relaylyrics.client.studio.particles.ParticleSpec.Trigger.ON_SUNG,
                                    pCtx, pTelemetry, adaptiveTier, frameClock);
                        }
                        if (exitScale < 0.99) {
                            if (!scene.particlePhraseEnded) {
                                scene.particlePhraseEnded = true;
                                dev.relaylyrics.client.studio.particles.LyricsParticleRuntime.onWordEvent(
                                        dev.relaylyrics.client.studio.particles.ParticleSpec.Trigger.ON_PHRASE_END,
                                        pCtx, pTelemetry, adaptiveTier, frameClock);
                            }
                            if (scene.particleExited.add(logicalWord)) {
                                dev.relaylyrics.client.studio.particles.LyricsParticleRuntime.onWordEvent(
                                        dev.relaylyrics.client.studio.particles.ParticleSpec.Trigger.ON_EXIT,
                                        pCtx, pTelemetry, adaptiveTier, frameClock);
                            }
                        }
                        dev.relaylyrics.client.studio.particles.LyricsParticleRuntime.onWordEvent(
                                dev.relaylyrics.client.studio.particles.ParticleSpec.Trigger.ON_IDLE,
                                pCtx, pTelemetry, adaptiveTier, frameClock);
                        dev.relaylyrics.client.studio.particles.LyricsParticleRuntime.onContinuousWord(
                                pCtx, particleFrameDt, pTelemetry, adaptiveTier, frameClock);
                    }
                    if (strength > 0 && (Math.abs(segmentScale - 1) > .015 || Math.abs(glyphScale - 1) > .015 || Math.abs(elevation) > .01)) spicyMotionPieces++;
                    matrices.translate(0, 0, pieceDepth / scale + .025);
                    boolean terrainLightActive = sceneOverride.terrainLight() != null ? sceneOverride.terrainLight() : preferences.isWorldLyricsTerrainLight();
                    int effectiveLum = sceneOverride.luminance() != null ? sceneOverride.luminance() : preferences.getWorldLyricsLuminance();
                    if (WorldLyricsLights.available() && pieceAlpha > .05
                            && ((terrainLightActive && layout.timed && now >= piece.glyphStart && now < piece.glyphEnd)
                                || (studioPiece.emissive() != null && studioPiece.emissive() >= 0.5))) {
                        double studioEmissive = studioPiece.emissive() != null ? studioPiece.emissive() : 0.0;
                        double illumination = Math.max(effectiveLum, studioEmissive) * Math.min(1, pieceAlpha);
                        activeLight = new WorldLyricsLights.Point(anchor.x + anchor.rightX * side + anchor.normalY * anchor.rightZ * up + anchor.normalX * pieceDepth,
                                anchor.y + (anchor.normalZ * anchor.rightX - anchor.normalX * anchor.rightZ) * up + anchor.normalY * pieceDepth,
                                anchor.z + anchor.rightZ * side - anchor.normalY * anchor.rightX * up + anchor.normalZ * pieceDepth, illumination);
                    }
                    if (studioPiece.gradientEnd() != null) {
                        double gt = totalPagePieces > 1 ? (double) currentPieceIdx / (totalPagePieces - 1) : 0.0;
                        face = dev.relaylyrics.client.studio.expression.ProceduralMath.lerpColor(face, studioPiece.gradientEnd(), gt);
                    }
                    boolean drawOutline = hollowMode || (studioPiece.outline() != null ? studioPiece.outline()
                            : (sceneOverride.outline() != null ? sceneOverride.outline() : preferences.isWorldLyricsOutline()));
                    boolean drawShadow = studioPiece.shadow() != null ? studioPiece.shadow() : Boolean.TRUE.equals(sceneOverride.shadow());
                    if (!hollowMode && drawShadow) {
                        float shOffX = studioPiece.shadowOffsetX() != null ? studioPiece.shadowOffsetX().floatValue()
                                : (sceneOverride.shadowOffsetX() != null ? sceneOverride.shadowOffsetX().floatValue() : 1.0f);
                        float shOffY = studioPiece.shadowOffsetY() != null ? studioPiece.shadowOffsetY().floatValue()
                                : (sceneOverride.shadowOffsetY() != null ? sceneOverride.shadowOffsetY().floatValue() : 1.0f);
                        int shColor = (studioPiece.shadowColor() != null ? studioPiece.shadowColor()
                                : (sceneOverride.shadowColor() != null ? sceneOverride.shadowColor() : 0x000000)) & 0xFFFFFF;
                        double shBlur = studioPiece.shadowBlur() != null ? studioPiece.shadowBlur() : 0.0;
                        double shSpread = studioPiece.shadowSpread() != null ? studioPiece.shadowSpread() : 0.0;
                        double shOpacity = studioPiece.shadowOpacity() != null ? studioPiece.shadowOpacity() : 0.65;
                        double shAlpha = pieceAlpha * shOpacity;
                        if (shBlur > 0.01 || shSpread > 0.005) {
                            float tapR = (float) Math.clamp((shBlur + shSpread) * 0.45, 0.25, 1.35);
                            float diagR = tapR * 0.7071f;
                            matrices.push();
                            matrices.translate(shOffX, shOffY, -0.34f);
                            drawFace(renderer, renderText, piece.width, piece.rtl, layout.timed && !wordOnly, progress, boundary, shAlpha * 0.45, shColor, false, matrices, consumers, seeThrough);
                            matrices.pop();
                            float[][] taps = {
                                    { tapR, 0f }, { -tapR, 0f }, { 0f, tapR }, { 0f, -tapR },
                                    { diagR, diagR }, { -diagR, diagR }, { diagR, -diagR }, { -diagR, -diagR }
                            };
                            for (int ti = 0; ti < taps.length; ti++) {
                                float[] tap = taps[ti];
                                double tapAlpha = shAlpha * (ti < 4 ? 0.20 : 0.14);
                                matrices.push();
                                matrices.translate(shOffX + tap[0], shOffY + tap[1], -0.36f);
                                drawFace(renderer, renderText, piece.width, piece.rtl, layout.timed && !wordOnly, progress, boundary, tapAlpha, shColor, false, matrices, consumers, seeThrough);
                                matrices.pop();
                            }
                        } else {
                            matrices.push();
                            matrices.translate(shOffX, shOffY, -0.35f);
                            drawFace(renderer, renderText, piece.width, piece.rtl, layout.timed && !wordOnly, progress, boundary, shAlpha, shColor, false, matrices, consumers, seeThrough);
                            if (smoothBold) {
                                matrices.translate(0.30f, 0f, -0.01f);
                                drawFace(renderer, renderText, piece.width, piece.rtl, layout.timed && !wordOnly, progress, boundary, shAlpha * 0.85, shColor, false, matrices, consumers, seeThrough);
                            }
                            matrices.pop();
                        }
                    }
                    if (!hollowMode && studioPiece.bloomIntensity() != null && studioPiece.bloomIntensity() > 0.01) {
                        float bRad = (float) Math.clamp((studioPiece.bloomRadius() != null ? studioPiece.bloomRadius() : 0.25) * 0.9, 0.25, 1.4);
                        float innerR = bRad * 0.5f;
                        double innerAlpha = Math.min(0.65, pieceAlpha * studioPiece.bloomIntensity() * 0.22);
                        double outerAlpha = Math.min(0.45, pieceAlpha * studioPiece.bloomIntensity() * 0.12);
                        float[][] innerTaps = { { innerR, 0f }, { -innerR, 0f }, { 0f, innerR }, { 0f, -innerR } };
                        for (float[] tap : innerTaps) {
                            matrices.push();
                            matrices.translate(tap[0], tap[1], -0.16f);
                            drawFace(renderer, renderText, piece.width, piece.rtl, layout.timed && !wordOnly, progress, boundary, innerAlpha, face, false, matrices, consumers, seeThrough);
                            matrices.pop();
                        }
                        float[][] outerTaps = { { bRad, bRad }, { -bRad, bRad }, { bRad, -bRad }, { -bRad, -bRad } };
                        for (float[] tap : outerTaps) {
                            matrices.push();
                            matrices.translate(tap[0], tap[1], -0.22f);
                            drawFace(renderer, renderText, piece.width, piece.rtl, layout.timed && !wordOnly, progress, boundary, outerAlpha, face, false, matrices, consumers, seeThrough);
                            matrices.pop();
                        }
                    }
                    if (!hollowMode && studioPiece.visuals() != null && !studioPiece.visuals().layers().isEmpty()) {
                        for (var layer : studioPiece.visuals().layers()) {
                            matrices.push();
                            matrices.translate((float) (layer.offsetX() * 8.0), (float) (-layer.offsetY() * 8.0), (float) (layer.offsetZ() * 4.0));
                            if (Math.abs(layer.scale() - 1.0) > 1e-4) {
                                matrices.scale((float) layer.scale(), (float) layer.scale(), 1f);
                            }
                            if (Math.abs(layer.rotationZ()) > 1e-4) {
                                matrices.multiply(new Quaternionf().rotateZ((float) Math.toRadians(layer.rotationZ())));
                            }
                            double lAlpha = pieceAlpha * (layer.opacity() != null ? layer.opacity() : 0.5);
                            int lColor = layer.color() != null ? layer.color() : face;
                            if (Boolean.TRUE.equals(layer.hollow())) {
                                WorldLyricsOutline.draw(renderText, matrices.peek().getPositionMatrix(), consumers, (float) (-piece.width / 2),
                                        lColor, lAlpha, squareOutline, 0.75, seeThrough);
                            } else {
                                drawFace(renderer, renderText, piece.width, piece.rtl, layout.timed && !wordOnly, progress, boundary, lAlpha, lColor, false, matrices, consumers, seeThrough);
                            }
                            matrices.pop();
                        }
                    }
                    if (!hollowMode && studioPiece.visuals() != null && studioPiece.visuals().duplicator() != null && studioPiece.visuals().duplicator().copies() > 0) {
                        var dup = studioPiece.visuals().duplicator();
                        double dAlpha = pieceAlpha;
                        for (int di = 1; di <= Math.min(8, dup.copies()); di++) {
                            dAlpha *= dup.opacityDecay();
                            matrices.push();
                            matrices.translate((float) (dup.offsetX() * di * 8.0), (float) (-dup.offsetY() * di * 8.0), (float) (dup.offsetZ() * di * 4.0));
                            drawFace(renderer, renderText, piece.width, piece.rtl, layout.timed && !wordOnly, progress, boundary, dAlpha, face, false, matrices, consumers, seeThrough);
                            matrices.pop();
                        }
                    }
                    if (drawOutline) {
                        int outCol = studioPiece.outlineColor() != null ? studioPiece.outlineColor()
                                : (sceneOverride.outlineColor() != null ? sceneOverride.outlineColor() : preferences.getWorldLyricsOutlineColor());
                        double outW = studioPiece.outlineWidth() != null ? studioPiece.outlineWidth()
                                : (sceneOverride.outlineWidth() != null ? sceneOverride.outlineWidth() : 0.85);
                        if (Boolean.TRUE.equals(studioPiece.italic()) || renderText.getStyle().isItalic()) {
                            float r = (float) Math.clamp(outW * 0.75, 0.35, 1.8);
                            float d = r * 0.7071f;
                            float[][] oTaps = { { r, 0f }, { -r, 0f }, { 0f, r }, { 0f, -r }, { d, d }, { -d, d }, { d, -d }, { -d, -d } };
                            for (float[] tap : oTaps) {
                                matrices.push();
                                matrices.translate(tap[0], tap[1], -0.22f);
                                drawFace(renderer, renderText, piece.width, piece.rtl, layout.timed && !wordOnly, progress, boundary, pieceAlpha, outCol, false, matrices, consumers, seeThrough);
                                matrices.pop();
                            }
                        } else {
                            WorldLyricsOutline.draw(renderText, matrices.peek().getPositionMatrix(), consumers, (float) (-piece.width / 2),
                                    outCol, pieceAlpha, squareOutline, outW, seeThrough);
                        }
                    }
                    if (!hollowMode) {
                        if (chromatic > .001) {
                            for (int channel = 0; channel < 3; channel++) {
                                matrices.push();
                                matrices.translate((float) ((channel - 1) * chromatic * 4), 0f, -.01f);
                                int channelColor = face & (0xff0000 >> (channel * 8));
                                if (channelColor != 0) {
                                    drawFace(renderer, renderText, piece.width, piece.rtl, false, progress,
                                            boundary, pieceAlpha * .72, channelColor, false, matrices, consumers, seeThrough);
                                }
                                matrices.pop();
                            }
                        }
                        if (studioPiece.blur() != null && studioPiece.blur() > 0.01) {
                            float blurR = (float) (studioPiece.blur() * 3.0);
                            float[][] blurTaps = { { blurR, 0f }, { -blurR, 0f }, { 0f, blurR }, { 0f, -blurR } };
                            for (float[] tap : blurTaps) {
                                matrices.push();
                                matrices.translate(tap[0], tap[1], 0f);
                                drawFace(renderer, renderText, piece.width, piece.rtl, layout.timed && !wordOnly, progress, boundary, pieceAlpha * 0.38, face, false, matrices, consumers, seeThrough);
                                matrices.pop();
                            }
                        } else {
                            if (smoothBold) {
                                matrices.push();
                                matrices.translate(0.30f, 0f, -0.02f);
                                drawFace(renderer, renderText, piece.width, piece.rtl, layout.timed && !wordOnly, progress, boundary, pieceAlpha * 0.85, face, false, matrices, consumers, seeThrough);
                                matrices.pop();
                            }
                            drawFace(renderer, renderText, piece.width, piece.rtl, layout.timed && !wordOnly, progress, boundary, pieceAlpha, face, false, matrices, consumers, seeThrough);
                        }
                    }
                    matrices.pop();
                }
            }
            if (PLACEMENT_DEBUG.enabled() && drawnPieces != piecesBefore) PLACEMENT_DEBUG.active(panel(anchor).bounds());
            if (drawnPieces != piecesBefore && visibility >= .15
                    && (Boolean.getBoolean("lyrica.worldContextSelfTest") || Boolean.getBoolean("lyrica.studioCameraFollowSelfTest")
                        || Boolean.getBoolean("lyrica.studioVolumeSelfTest")))
                PROBE_SUBMITTED.add(anchor);
        }
        if (activeLight != null) WorldLyricsLights.offer(activeLight);
    }

    private static StudioCameraFollow.Pose cameraFollowPose(MinecraftClient client, Vec3d camera, StudioPlayerMotion motion) {
        var forward = WorldLyricsRenderHook.cameraForward(client);
        var up = WorldLyricsRenderHook.cameraUp(client);
        return CAMERA_FOLLOW.sample(frameClock, client.options.getPerspective(), motion,
                new WorldLyricsSpatial.Vector(camera.x, camera.y, camera.z),
                new WorldLyricsSpatial.Vector(forward.x, forward.y, forward.z),
                new WorldLyricsSpatial.Vector(up.x, up.y, up.z));
    }

    private static Anchor cameraFollowAnchor(StudioCameraFollow.Pose pose, SceneLine scene, WorldLyricsLayout.Page page,
                                             WorldLyricsStage.Group group, boolean severalGroups) {
        var basis = pose.basis();
        var right = basis.right();
        var normal = basis.normal();
        double distance = pose.distance();
        // Group lanes and backing vocals are offsets in the same frame, never independent searches.
        double side = severalGroups ? switch (group.region()) {
            case LEFT -> -.27 * distance;
            case RIGHT -> .27 * distance;
            default -> 0;
        } : 0;
        double up = severalGroups ? switch (group.region()) {
            case TOP -> .16 * distance;
            case BOTTOM -> -.16 * distance;
            default -> 0;
        } : 0;
        if (scene.cue.source().backing()) up -= .12 * distance;
        var center = pose.center().add(right.scale(side)).add(basis.up().scale(up));
        double width = Math.max(1.8, Math.min(distance * 1.05, (page.width() + 8) * .085));
        double height = Math.max(1.3, Math.min(distance * .65, page.rows().size() * .94));
        return new Anchor(center.x(), center.y(), center.z(), normal.x(), normal.y(), normal.z(), right.x(), right.z(),
                (float) Math.atan2(-right.z(), right.x()), false, width, height, 1, distance, false, right.y());
    }

    private static Anchor playerMotionAnchor(MinecraftClient client, Vec3d camera, SceneLine scene,
                                              StudioPlayerMotion motion,
                                              WorldLyricsLayout.Page page, int pageIndex, long now) {
        return playerMotionAnchor(client, camera, scene, motion, page, pageIndex, now, -1, 0);
    }

    private static Anchor playerMotionAnchor(MinecraftClient client, Vec3d camera, SceneLine scene,
                                              StudioPlayerMotion motion,
                                              WorldLyricsLayout.Page page, int pageIndex, long now, int wordIndex, int wordCount) {
        // Follow uses the player's horizontal facing, not a stale render-camera heading.
        float delta = dev.relaylyrics.client.PresencePlatform.renderDelta();
        double heading;
        if (motion.mode() == StudioPlayerMotion.Mode.FOLLOW && !Boolean.FALSE.equals(motion.followYaw())) {
            heading = Math.toRadians(-client.player.getYaw(delta));
        } else {
            if (!Double.isFinite(playerMotionHeading)) {
                var direction = searchDirection(client);
                playerMotionHeading = Math.atan2(direction.x, direction.z);
            }
            heading = playerMotionHeading;
        }
        var eye = client.player.getCameraPosVec(delta);
        double extraHeight = scene.cue.source().backing() ? -.75 : 0;
        var offset = wordIndex >= 0 ? motion.sampleWord(heading, now, wordIndex, wordCount, extraHeight)
                : motion.sample(heading, now, pageIndex, extraHeight);
        double x = eye.x + offset.x(), y = eye.y + offset.y(), z = eye.z + offset.z();
        if (!client.world.isChunkLoaded(BlockPos.ofFloored(x, y, z))) return null;
        double distance = camera.distanceTo(new Vec3d(x, y, z));
        double width = Math.max(1.8, Math.min(14, (page.width() + 8) * .085));
        double height = Math.max(1.3, page.rows().size() * .94);
        Anchor panel = new Anchor(x, y, z, 0, 0, -1, -1, 0, (float) Math.PI,
                false, width, height, 1, distance);
        return faceCamera(panel, camera);
    }

    private static WorldLyricsSpatial.Vector compositionCenter(Anchor pivot, Iterable<Anchor> anchors) {
        var base = panel(pivot);
        var right = base.basis().right();
        var up = base.basis().up();
        var normal = base.basis().normal();
        double minX = Double.POSITIVE_INFINITY, minY = minX, minZ = minX;
        double maxX = Double.NEGATIVE_INFINITY, maxY = maxX, maxZ = maxX;
        for (Anchor anchor : anchors) {
            for (var point : panel(anchor).corners()) {
                var local = point.subtract(base.center());
                double x = local.dot(right), y = local.dot(up), z = local.dot(normal);
                minX = Math.min(minX, x); maxX = Math.max(maxX, x);
                minY = Math.min(minY, y); maxY = Math.max(maxY, y);
                minZ = Math.min(minZ, z); maxZ = Math.max(maxZ, z);
            }
        }
        return base.center().add(right.scale((minX + maxX) / 2))
                .add(up.scale((minY + maxY) / 2)).add(normal.scale((minZ + maxZ) / 2));
    }

    private static Anchor rotateCompositionAnchor(Anchor anchor, StudioBillboard.Rotation rotation) {
        var geometry = panel(anchor);
        var position = rotation.rotatePoint(geometry.center());
        var normal = rotation.rotateDirection(geometry.basis().normal());
        var right = rotation.rotateDirection(geometry.basis().right());
        return new Anchor(position.x(), position.y(), position.z(), normal.x(), normal.y(), normal.z(),
                right.x(), right.z(), (float) Math.atan2(-right.z(), right.x()),
                false, anchor.width, anchor.height, anchor.bands, anchor.distance, false, right.y());
    }

    static Anchor billboardFacingCamera(Anchor anchor, double cameraX, double cameraY, double cameraZ,
                                        WorldLyricsSpatial.Vector cameraUp) {
        var normal = new WorldLyricsSpatial.Vector(cameraX - anchor.x, cameraY - anchor.y, cameraZ - anchor.z);
        if (normal.length() < 1e-8) return anchor;
        // World-up keeps the panel upright. At the poles, camera-up supplies a defined right axis.
        double horizontal = Math.hypot(normal.x(), normal.z());
        var right = horizontal > normal.length() * 1e-3
                ? new WorldLyricsSpatial.Vector(normal.z(), 0, -normal.x())
                : cameraUp.cross(normal);
        var basis = WorldLyricsSpatial.Basis.facing(normal, right);
        var n = basis.normal();
        var r = basis.right();
        return new Anchor(anchor.x, anchor.y, anchor.z, n.x(), n.y(), n.z(), r.x(), r.z(),
                (float) Math.atan2(-r.z(), r.x()), false, anchor.width, anchor.height, anchor.bands,
                anchor.distance, false, r.y());
    }

    private static Anchor faceCamera(Anchor anchor, Vec3d camera) {
        double dx = camera.x - anchor.x, dz = camera.z - anchor.z;
        if (dx * dx + dz * dz < 1e-8) return anchor;
        double length = Math.hypot(dx, dz);
        double nx = dx / length, nz = dz / length;
        return new Anchor(anchor.x, anchor.y, anchor.z, nx, 0, nz, nz, -nx,
                (float) Math.atan2(nx, nz), false, anchor.width, anchor.height, anchor.bands, anchor.distance);
    }

    private static WorldLyricsPresentation.Reveal studioReveal(ClientPreferences preferences,
                                                                 StudioOverrides.SceneSettings scene) {
        // Keep the phrase on one panel. Its individual fragments are masked until sung.
        if (scene.studioReveal() != null || Boolean.TRUE.equals(scene.sungOnly()))
            return WorldLyricsPresentation.Reveal.PHRASE_AND_WORD;
        return scene.reveal() != null ? scene.reveal() : preferences.getWorldLyricsReveal();
    }

    private static WorldLyricsSpace.Position effectivePosition(ClientPreferences preferences) {
        var override = activeScene(preferences).position();
        return override != null ? override : preferences.getWorldLyricsPosition();
    }

    private static double effectiveWorldSize(ClientPreferences preferences) {
        var override = activeScene(preferences).worldSize();
        double size = override != null ? override : preferences.getWorldLyricsSize();
        if (groundPolicy != null) size *= StudioWorldPlacement.fovScale(WorldLyricsRenderHook.cameraFov(MinecraftClient.getInstance()));
        return size;
    }

    private static boolean scriptExitRunning(SceneLine scene, long now, ClientPreferences preferences) {
        return preferences.isLyricsAnimations() && scene.scriptExitUntil > now && scene.cue != null
                && now >= scene.cue.source().line().endMillis() && scene.layout != null;
    }

    private static double contextualPixelScale(WorldLyricsLayout.Page page, Anchor anchor, double size, boolean backing,
                                               double lineHeight) {
        double desired = .052 * size * Math.clamp(anchor.distance / 6, .35, 24) * (backing ? .88 : 1);
        // Candidate bounds already reserve animation space. Subtracting a fixed half-block here makes
        // a short lyric on a wall or floor collapse to a few pixels.
        double fitX = anchor.width / Math.max(1, (page.width() + 6) * 1.20);
        double fitY = anchor.height / Math.max(1, page.rows().size() * lineHeight * 1.20);
        return Math.min(desired, Math.min(fitX, fitY));
    }

    private static boolean groupVisible(Layout layout, WorldLyricsStage.Group group, WorldLyricsPresentation.Window window,
                                        long now, boolean animate) {
        if (layout.studioTimeline != null) {
            for (int index = group.firstToken(); index < group.endToken(); index++) {
                if (WorldLyricsPresentation.sampleScriptReveal(layout.cue, window, index, now,
                        layout.studioTimeline.startsAt(index), animate).alpha() > .016) return true;
            }
            return false;
        }
        for (int index = group.firstToken(); index < group.endToken(); index++)
            if ((layout.fit != ReadingFit.FULL ? WorldLyricsPresentation.sampleReading(layout.cue, window, index, now, animate)
                    : WorldLyricsPresentation.sample(layout.cue, layout.tokens, window, index, now, animate)).alpha() > .016) return true;
        return false;
    }

    private static void pruneGroupAnchors(SceneLine scene, long now, boolean animate, double speed) {
        if (scene.layout == null || scene.compact || scene.scriptExitUntil > now && now >= scene.cue.source().line().endMillis()) return;
        var window = scene.fit != ReadingFit.FULL ? readingWindow(scene, now, animate, speed)
                : (scene.layout.cue.composition() == WorldLyricsPresentation.Composition.COEXIST || scene.layout.studioTimeline != null)
                ? WorldLyricsPresentation.fullPhraseWindow(scene.layout.tokens)
                : WorldLyricsPresentation.window(scene.layout.cue, scene.layout.tokens, now, animate, scene.wordsStopAt);
        scene.groupAnchors.keySet().removeIf(index ->
                index >= scene.layout.groups.size() || !groupVisible(scene.layout, scene.layout.groups.get(index), window, now, animate));
        scene.wordCoverage.keySet().retainAll(scene.groupAnchors.keySet());
    }

    private record StudioWordLayout(int index, double centerX, double widthPx, double rowWidth, StudioOverrides.PieceOverride override) { }

    private static int logicalWordKey(Layout layout, Piece piece) {
        int word = layout.timed || layout.studioTimeline != null ? piece.tokenIndex : piece.wordIndex;
        while (layout.timed && word > 0 && !layout.tokens.get(word).startsWord()) word--;
        return word;
    }

    private static long studioYieldWindowMs(ClientPreferences preferences) {
        long overlap = preferences != null && LyricaStudioRuntime.renderEnabled(preferences)
                ? LyricaStudioRuntime.renderEngine().transitionOverlapMillis(true)
                : 0L;
        return Math.max(150L, overlap);
    }

    private static boolean isSmoothStudioFont(StudioOverrides.PieceOverride studio,
                                                StudioOverrides.SceneSettings scene,
                                                ClientPreferences preferences) {
        String family = studio != null && studio.fontFamily() != null ? studio.fontFamily()
                : (scene != null ? scene.fontFamily() : null);
        if (family != null && !family.isBlank()) {
            String clean = family.strip().toLowerCase(Locale.ROOT);
            return !"default".equals(clean) && !"minecraft".equals(clean);
        }
        return preferences != null && preferences.isWorldLyricsSmoothFont();
    }

    private static Text applyStudioTextStyle(Text base, StudioOverrides.PieceOverride studio, StudioOverrides.SceneSettings scene) {
        String family = studio.fontFamily() != null ? studio.fontFamily() : (scene != null ? scene.fontFamily() : null);
        boolean smoothFont = family != null && !family.isBlank()
                && !"default".equalsIgnoreCase(family.strip()) && !"minecraft".equalsIgnoreCase(family.strip());
        return applyStudioTextStyle(base, studio, scene, smoothFont);
    }

    private static Text applyStudioTextStyle(Text base, StudioOverrides.PieceOverride studio, StudioOverrides.SceneSettings scene, boolean smoothFont) {
        String textCase = studio.textCase() != null ? studio.textCase() : (scene != null ? scene.textCase() : null);
        Text working = base;
        if (textCase != null && !textCase.isBlank() && !"none".equalsIgnoreCase(textCase)) {
            String raw = base.getString();
            String transformed = switch (textCase.toLowerCase(Locale.ROOT)) {
                case "upper", "uppercase" -> raw.toUpperCase(Locale.ROOT);
                case "lower", "lowercase" -> raw.toLowerCase(Locale.ROOT);
                case "title", "capitalize" -> toTitleCase(raw);
                default -> raw;
            };
            if (!transformed.equals(raw)) {
                working = Text.literal(transformed).setStyle(base.getStyle());
            }
        }
        String fontFamily = studio.fontFamily() != null ? studio.fontFamily() : (scene != null ? scene.fontFamily() : null);
        if (fontFamily != null && !fontFamily.isBlank()) {
            var fontId = resolveStudioFontId(fontFamily);
            if (fontId != null) {
                working = PlatformTextStyles.withFont(working, fontId);
            }
        }
        return working.copy().styled(style -> {
            if (studio.bold() != null && (!smoothFont || !studio.bold())) style = style.withBold(studio.bold());
            if (studio.italic() != null) style = style.withItalic(studio.italic());
            if (studio.underline() != null) style = style.withUnderline(studio.underline());
            if (studio.strikethrough() != null) style = style.withStrikethrough(studio.strikethrough());
            if (studio.obfuscated() != null) style = style.withObfuscated(studio.obfuscated());
            return style;
        });
    }

    private static String toTitleCase(String input) {
        StringBuilder sb = new StringBuilder(input.length());
        boolean capNext = true;
        for (int i = 0; i < input.length(); i++) {
            char ch = input.charAt(i);
            if (Character.isWhitespace(ch)) {
                capNext = true;
                sb.append(ch);
            } else if (capNext) {
                sb.append(Character.toUpperCase(ch));
                capNext = false;
            } else {
                sb.append(Character.toLowerCase(ch));
            }
        }
        return sb.toString();
    }

    private static net.minecraft.util.Identifier resolveStudioFontId(String family) {
        String clean = family.strip().toLowerCase(Locale.ROOT);
        return switch (clean) {
            case "", "default", "minecraft" -> net.minecraft.util.Identifier.of("minecraft", "default");
            case "inter", "compact" -> net.minecraft.util.Identifier.of("relaylyrics", "settings_compact");
            case "oswald" -> net.minecraft.util.Identifier.of("relaylyrics", "gemini_oswald");
            case "caveat" -> net.minecraft.util.Identifier.of("relaylyrics", "gemini_caveat");
            default -> clean.contains(":") ? net.minecraft.util.Identifier.tryParse(clean) : null;
        };
    }

    private static int applyStudioLighting(int rgb, StudioOverrides.PieceOverride studio, int sceneWorldLight) {
        if (studio.ambientLight() == null && studio.lightBlend() == null && studio.emissive() == null) return rgb;
        double ambient = studio.ambientLight() != null ? studio.ambientLight() : Math.clamp(sceneWorldLight / 15.0, 0.0, 1.0);
        double blend = studio.lightBlend() != null ? Math.clamp(studio.lightBlend(), 0.0, 1.0)
                : (studio.ambientLight() != null ? 1.0 : 0.0);
        double emissive = studio.emissive() != null ? Math.clamp(studio.emissive(), 0.0, 1.0) : 0.0;
        double factor = Math.clamp((1.0 - blend) + blend * (0.25 + 0.75 * ambient) + emissive * 0.45, 0.15, 1.35);
        int r = Math.clamp((int) Math.round(((rgb >> 16) & 255) * factor), 0, 255);
        int g = Math.clamp((int) Math.round(((rgb >> 8) & 255) * factor), 0, 255);
        int b = Math.clamp((int) Math.round((rgb & 255) * factor), 0, 255);
        return (r << 16) | (g << 8) | b;
    }

    private static final class MinecraftWorldView implements dev.relaylyrics.client.studio.world.StudioWorldView {
        private final MinecraftClient client;
        private final Vec3d cameraPos;
        private final Anchor anchor;
        private final double worldUnit;
        private final double upX, upY, upZ;

        MinecraftWorldView(MinecraftClient client, Vec3d cameraPos, Anchor anchor, double worldUnit) {
            this.client = client;
            this.cameraPos = cameraPos;
            this.anchor = anchor;
            this.worldUnit = Math.max(0.05, worldUnit);
            this.upX = anchor.normalY * anchor.rightZ - anchor.normalZ * anchor.rightY;
            this.upY = anchor.normalZ * anchor.rightX - anchor.normalX * anchor.rightZ;
            this.upZ = anchor.normalX * anchor.rightY - anchor.normalY * anchor.rightX;
        }

        @Override
        public VerticalInk verticalInk(String value, StudioOverrides.PieceOverride style) {
            var preferences = RelayLyricsClient.preferences();
            var text = applyStudioTextStyle(styled(value, preferences), style, activeScene(preferences));
            var ink = LyricsGlyphRasterizer.verticalBounds(text);
            if (ink == null) return null;
            double fontHeight = client.textRenderer.fontHeight;
            double lineHeight = fontHeight + 5;
            return new VerticalInk((ink.maxY() - ink.minY()) / lineHeight,
                    (fontHeight - ink.minY() - ink.maxY()) / (2 * lineHeight));
        }

        @Override
        public dev.relaylyrics.client.studio.world.StudioWorldModels.AnchorFrame anchorFrame() {
            return new dev.relaylyrics.client.studio.world.StudioWorldModels.AnchorFrame(
                    anchor.x, anchor.y, anchor.z,
                    anchor.rightX, anchor.rightY, anchor.rightZ,
                    upX, upY, upZ,
                    anchor.normalX, anchor.normalY, anchor.normalZ,
                    worldUnit);
        }

        @Override
        public boolean isLoaded(double wx, double wy, double wz) {
            var world = client.world;
            if (world == null) return false;
            return world.isChunkLoaded(new BlockPos((int) Math.floor(wx), (int) Math.floor(wy), (int) Math.floor(wz)));
        }

        @Override
        public dev.relaylyrics.client.studio.world.StudioWorldModels.BlockSnapshot blockAtWorld(double wx, double wy, double wz) {
            int bx = (int) Math.floor(wx), by = (int) Math.floor(wy), bz = (int) Math.floor(wz);
            var world = client.world;
            if (world == null) return dev.relaylyrics.client.studio.world.StudioWorldModels.BlockSnapshot.UNLOADED;
            var pos = new BlockPos(bx, by, bz);
            if (!world.isChunkLoaded(pos)) {
                return dev.relaylyrics.client.studio.world.StudioWorldModels.BlockSnapshot.UNLOADED;
            }
            var state = world.getBlockState(pos);
            String id = net.minecraft.registry.Registries.BLOCK.getId(state.getBlock()).toString();
            boolean isAir = state.isAir();
            var fluid = world.getFluidState(pos);
            boolean isFluid = !fluid.isEmpty();
            String fluidType = "";
            if (isFluid) {
                String fid = net.minecraft.registry.Registries.FLUID.getId(fluid.getFluid()).toString();
                fluidType = fid.contains("water") ? "water" : fid.contains("lava") ? "lava" : fid;
            }
            var colShape = state.getCollisionShape(world, pos);
            boolean hasCollision = !colShape.isEmpty();
            String shapeName = "empty";
            if (hasCollision) {
                var box = colShape.getBoundingBox();
                boolean full = box.minX <= 0.01 && box.maxX >= 0.99
                        && box.minY <= 0.01 && box.maxY >= 0.99
                        && box.minZ <= 0.01 && box.maxZ >= 0.99;
                shapeName = full ? "full" : "partial";
            }
            boolean transparent = isAir || isFluid || !state.isOpaque();
            Map<String, String> states = new java.util.LinkedHashMap<>();
            for (var entry : state.getEntries().entrySet()) {
                states.put(entry.getKey().getName(), String.valueOf(entry.getValue()).toLowerCase(java.util.Locale.ROOT));
            }
            int sky = world.getLightLevel(net.minecraft.world.LightType.SKY, pos);
            int block = world.getLightLevel(net.minecraft.world.LightType.BLOCK, pos);
            String biome = world.getBiome(pos).getKey().map(k -> k.getValue().toString()).orElse("minecraft:plains");
            return new dev.relaylyrics.client.studio.world.StudioWorldModels.BlockSnapshot(
                    id, true, isAir, hasCollision, transparent, isFluid, fluidType, shapeName,
                    Math.max(sky, block), sky, block, biome, states);
        }

        @Override
        public dev.relaylyrics.client.studio.world.StudioWorldModels.WorldEnvSnapshot environment() {
            var world = client.world;
            if (world == null) return dev.relaylyrics.client.studio.world.StudioWorldModels.WorldEnvSnapshot.EMPTY;
            long totalTime = world.getTime();
            long timeOfDay = Math.floorMod(world.getTimeOfDay(), 24000L);
            var pos = new BlockPos((int) Math.floor(anchor.x), (int) Math.floor(anchor.y), (int) Math.floor(anchor.z));
            boolean loaded = world.isChunkLoaded(pos);
            int sky = loaded ? world.getLightLevel(net.minecraft.world.LightType.SKY, pos) : 15;
            int block = loaded ? world.getLightLevel(net.minecraft.world.LightType.BLOCK, pos) : 0;
            String biome = loaded ? world.getBiome(pos).getKey().map(k -> k.getValue().toString()).orElse("minecraft:plains") : "minecraft:plains";
            String dimension = world.getRegistryKey().getValue().toString();
            return new dev.relaylyrics.client.studio.world.StudioWorldModels.WorldEnvSnapshot(
                    timeOfDay, totalTime, world.isRaining(), world.isThundering(),
                    dimension, biome, Math.max(sky, block), sky, block, totalTime);
        }

        @Override
        public dev.relaylyrics.client.studio.world.StudioWorldModels.PlayerSnapshot player() {
            var p = client.player;
            if (p == null) return dev.relaylyrics.client.studio.world.StudioWorldModels.PlayerSnapshot.EMPTY;
            var vel = p.getVelocity();
            return new dev.relaylyrics.client.studio.world.StudioWorldModels.PlayerSnapshot(
                    p.getX(), p.getY(), p.getZ(),
                    vel.x, vel.y, vel.z,
                    p.getYaw(), p.getPitch(),
                    p.isOnGround(), p.isSneaking(), p.isSprinting(), p.isSwimming(), p.getAbilities().flying);
        }

        @Override
        public double[] playerEye() {
            if (client.player == null) return dev.relaylyrics.client.studio.world.StudioWorldView.super.playerEye();
            var eye = client.player.getCameraPosVec(dev.relaylyrics.client.PresencePlatform.renderDelta());
            return new double[]{eye.x, eye.y, eye.z};
        }

        @Override
        public dev.relaylyrics.client.studio.world.StudioWorldModels.CameraSnapshot camera() {
            var p = client.player;
            double dx = 0, dy = 0, dz = 1;
            double yaw = 0, pitch = 0;
            if (p != null) {
                var rot = p.getRotationVec(1.0f);
                dx = rot.x; dy = rot.y; dz = rot.z;
                yaw = p.getYaw();
                pitch = p.getPitch();
            }
            return new dev.relaylyrics.client.studio.world.StudioWorldModels.CameraSnapshot(
                    cameraPos.x, cameraPos.y, cameraPos.z, dx, dy, dz, yaw, pitch);
        }

        @Override
        public boolean isVisibleFromCamera(double wx, double wy, double wz) {
            double dx = wx - cameraPos.x, dy = wy - cameraPos.y, dz = wz - cameraPos.z;
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (dist < 1e-4) return true;
            int steps = Math.min(48, Math.max(1, (int) Math.ceil(dist / 0.5)));
            for (int i = 1; i < steps; i++) {
                double t = (double) i / steps;
                var snap = blockAtWorld(cameraPos.x + dx * t, cameraPos.y + dy * t, cameraPos.z + dz * t);
                if (!snap.loaded()) return false;
                if (!snap.transparent() && snap.hasCollision()) return false;
            }
            return true;
        }

        @Override
        public dev.relaylyrics.client.studio.world.StudioWorldModels.SurfaceHit raycastSurface(
                double ox, double oy, double oz, double dx, double dy, double dz, double maxDistance) {
            double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (len < 1e-6) return dev.relaylyrics.client.studio.world.StudioWorldModels.SurfaceHit.EMPTY;
            double ndx = dx / len, ndy = dy / len, ndz = dz / len;
            double step = 0.35;
            int maxSteps = Math.min(80, Math.max(1, (int) Math.ceil(maxDistance / step)));
            double px = ox, py = oy, pz = oz;
            for (int i = 1; i <= maxSteps; i++) {
                double d = Math.min(maxDistance, i * step);
                double hx = ox + ndx * d, hy = oy + ndy * d, hz = oz + ndz * d;
                var snap = blockAtWorld(hx, hy, hz);
                if (!snap.loaded()) return dev.relaylyrics.client.studio.world.StudioWorldModels.SurfaceHit.EMPTY;
                if (snap.hasCollision()) {
                    int bx = (int) Math.floor(hx), by = (int) Math.floor(hy), bz = (int) Math.floor(hz);
                    double relX = px - (bx + 0.5), relY = py - (by + 0.5), relZ = pz - (bz + 0.5);
                    double ax = Math.abs(relX), ay = Math.abs(relY), az = Math.abs(relZ);
                    double nx = 0, ny = 0, nz = 0;
                    String face;
                    if (ax >= ay && ax >= az) {
                        nx = relX >= 0 ? 1 : -1;
                        face = nx > 0 ? "east" : "west";
                    } else if (ay >= ax && ay >= az) {
                        ny = relY >= 0 ? 1 : -1;
                        face = ny > 0 ? "up" : "down";
                    } else {
                        nz = relZ >= 0 ? 1 : -1;
                        face = nz > 0 ? "south" : "north";
                    }
                    return new dev.relaylyrics.client.studio.world.StudioWorldModels.SurfaceHit(
                            true, px, py, pz, nx, ny, nz, d, face, snap);
                }
                px = hx; py = hy; pz = hz;
            }
            return dev.relaylyrics.client.studio.world.StudioWorldModels.SurfaceHit.EMPTY;
        }
    }

    private static void drawFace(TextRenderer renderer, Text text, double pieceWidth, boolean rtl, boolean timed, double progress,
                                 double boundary, double visibility, int rgb, boolean shadow,
                                 MatrixStack matrices, VertexConsumerProvider consumers, boolean seeThrough) {
        var textMode = seeThrough ? TextRenderer.TextLayerType.SEE_THROUGH : TextRenderer.TextLayerType.NORMAL;
        boolean partial = timed && progress > 0 && progress < 1;
        boolean intersects = boundary > -pieceWidth / 2 - 1 && boundary < pieceWidth / 2 + 1;
        int alpha = Math.clamp((int) Math.round(255 * visibility), 0, 255);
        int color = alpha << 24 | rgb & 0xFFFFFF;
        if (partial && intersects) {
            WorldTextFill.draw(renderer, text, (float) (-pieceWidth / 2), color, shadow,
                    matrices.peek().getPositionMatrix(), consumers, (float) boundary, rtl, textMode);
            return;
        }
        boolean filled = rtl ? boundary <= -pieceWidth / 2 : boundary >= pieceWidth / 2;
        double opacity = !timed ? 1 : progress >= 1 ? .82 : partial && filled ? 1 : .46;
        alpha = Math.clamp((int) Math.round(alpha * opacity), 0, 255);
        if (alpha >= 4) renderer.draw(text, (float) (-pieceWidth / 2), 0, alpha << 24 | rgb & 0xFFFFFF,
                shadow, matrices.peek().getPositionMatrix(), consumers, textMode,
                0, LightmapTextureManager.MAX_LIGHT_COORDINATE);
    }

    private static int materialSideColor(ClientPreferences preferences, WorldLyricsDirector.Composition composition,
                                         int worldLight) {
        int color = switch (preferences.getWorldLyricsMaterial()) {
            case STONE -> 0x817D76;
            case METAL -> 0x8A9BAC;
            case SOFT_LIGHT -> 0x86B9D1;
            case AUTO -> composition.preset() == WorldLyricsDirector.Preset.MONOLITH ? 0x817D76
                    : composition.preset() == WorldLyricsDirector.Preset.MURAL ? 0x8A9BAC
                    : preferences.getWorldLyricsSideColor();
        };
        if (!preferences.isWorldLyricsWorldLight()
                || preferences.getWorldLyricsMaterial() == WorldLyricsDirector.Material.SOFT_LIGHT) return color;
        double light = .52 + .48 * worldLight / 15.0;
        int r = (int) Math.round((color >> 16 & 255) * light);
        int g = (int) Math.round((color >> 8 & 255) * light);
        int b = (int) Math.round((color & 255) * light);
        return r << 16 | g << 8 | b;
    }

    private static void drawContactShadow(TextRenderer renderer, Piece piece, Vec3d camera, Anchor anchor,
                                          double side, float scale, double visibility,
                                          MatrixStack matrices, VertexConsumerProvider consumers, double floor) {
        // The ground was measured once when this anchor was created. Keep the projected text just above it.
        matrices.push();
        matrices.translate(anchor.x + anchor.rightX * side - camera.x, floor + .025 - camera.y,
                anchor.z + anchor.rightZ * side - camera.z);
        matrices.multiply(new Quaternionf().rotateY(anchor.rotationYaw).rotateX((float) (-Math.PI / 2)));
        matrices.scale(scale, -scale, scale);
        int alpha = Math.clamp((int) Math.round(85 * visibility), 0, 140);
        renderer.draw(piece.text, (float) (-piece.width / 2), 0, alpha << 24 | 0x101015, false,
                matrices.peek().getPositionMatrix(), consumers, TextRenderer.TextLayerType.NORMAL,
                0, LightmapTextureManager.MAX_LIGHT_COORDINATE);
        matrices.pop();
    }

    private static void place(MatrixStack matrices, Vec3d camera, Anchor anchor, double side, double up, double depth) {
        // Anchor axes are orthonormal. Avoid constructing projection envelopes for every drawn glyph.
        double upX = anchor.normalY * anchor.rightZ - anchor.normalZ * anchor.rightY;
        double upY = anchor.normalZ * anchor.rightX - anchor.normalX * anchor.rightZ;
        double upZ = anchor.normalX * anchor.rightY - anchor.normalY * anchor.rightX;
        matrices.translate(anchor.x + anchor.rightX * side + upX * up + anchor.normalX * depth - camera.x,
                anchor.y + anchor.rightY * side + upY * up + anchor.normalY * depth - camera.y,
                anchor.z + anchor.rightZ * side + upZ * up + anchor.normalZ * depth - camera.z);
        matrices.multiplyPositionMatrix(new org.joml.Matrix4f().m00((float) anchor.rightX).m01((float) anchor.rightY).m02((float) anchor.rightZ)
                .m10((float) upX).m11((float) upY).m12((float) upZ)
                .m20((float) anchor.normalX).m21((float) anchor.normalY).m22((float) anchor.normalZ));
    }

    private static void renderInterlude(MatrixStack matrices, VertexConsumerProvider consumers, Vec3d camera,
                                       WorldLyricsPlan.Interlude gap, long now, ClientPreferences preferences) {
        var renderer = MinecraftClient.getInstance().textRenderer;
        Anchor anchor = interludeAnchor;
        for (int i = 0; i < 3; i++) {
            double lift = preferences.isLyricsAnimations() ? LyricsAnimation.interludeDotLift(gap.progress(now), i) * .12 : 0;
            double offset = (i - 1) * .35;
            double alpha = gap.visibility(now) * (.34 + .66 * LyricsAnimation.interludeDotFill(gap.progress(now), i));
            if (Math.round(255 * alpha) < 4) continue;
            matrices.push();
            place(matrices, camera, anchor, offset, .55 + lift, 0);
            matrices.scale(BASE_PIXEL_SCALE, -BASE_PIXEL_SCALE, BASE_PIXEL_SCALE);
            Text dot = styled("\u2022", preferences);
            renderer.draw(dot, -renderer.getWidth(dot) / 2F, 0, (int) Math.round(255 * alpha) << 24 | 0xFFFFFF,
                    preferences.isLyricsTextShadow(), matrices.peek().getPositionMatrix(), consumers,
                    TextRenderer.TextLayerType.NORMAL, 0, LightmapTextureManager.MAX_LIGHT_COORDINATE);
            matrices.pop();
        }
    }

    private static Text styled(String value, ClientPreferences preferences) {
        LyricsFont font = preferences.getLyricsFont();
        LyricsFontWeight weight = preferences.getLyricsFontWeight();
        Text text = Text.literal(value);
        return weight.syntheticBold(font)
                ? PlatformTextStyles.withFontBold(text, font.id())
                : PlatformTextStyles.withFont(text, font.id());
    }

    private static Text styled(String value, ClientPreferences preferences, WorldLyricsPresentation.Cue cue) {
        var scene = activeScene(preferences);
        if (scene.fontFamily() != null || scene.textCase() != null) {
            return applyStudioTextStyle(styled(value, preferences), StudioOverrides.PieceOverride.EMPTY, scene);
        }
        var font = cue.look().font();
        if (!preferences.isWorldLyricsGeminiFont() || font == WorldLyricsPresentation.SongFont.DEFAULT)
            return styled(value, preferences);
        return PlatformTextStyles.withFont(Text.literal(value), net.minecraft.util.Identifier.of(font.resource));
    }

    /** Resolve a requested screen region once; the resulting anchor never follows the camera. */
    private static Anchor createDirectedAnchor(MinecraftClient client, Vec3d camera, ClientPreferences preferences,
                                               WorldLyricsDirector.Composition composition, double requestedDistance,
                                               PhraseBounds bounds, WorldLyricsPresentation.Cue cue, WorldLyricsStage.Group group,
                                               boolean reserveBackingSpace, boolean pairedBacking) {
        Vec3d forward = placementDirection(client);
        if (groundPolicy != null)
            return findPolicyAnchor(client, camera, preferences, bounds, requestedDistance, 1);
        boolean canUseGround = surfacePlacementAllowed(preferences);
        if (canUseGround && forward.y < -.55) {
            Anchor ground = findGroundSurface(client, camera, 1, bounds, WorldLyricsDirector.Preset.SIGN, requestedDistance);
            if (ground != null) return ground;
        }
        if (wallPlacementAllowed(preferences)) {
            Anchor wall = findSurface(client, camera, 1, bounds, requestedDistance, preferences.isWorldLyricsCinematic(),
                    distanceRange(client, preferences).minimum(), -1);
            if (wall != null) return wall;
        }
        Vec3d right = new Vec3d(-forward.z, 0, forward.x).normalize();
        if (right.lengthSquared() < .001) right = new Vec3d(-1, 0, 0);
        Vec3d up = right.crossProduct(forward).normalize();
        boolean focusAboveAim = group.region() == WorldLyricsPresentation.Region.CENTER && !preferences.isWorldLyricsCinematic()
                && cue.accents().stream().anyMatch(accent -> accent.center()
                    && accent.tokenIndex() >= group.firstToken() && accent.tokenIndex() < group.endToken());
        var region = focusAboveAim ? WorldLyricsPresentation.Region.TOP
                : WorldLyricsPresentation.safeRegion(group.region(), preferences.isWorldLyricsCinematic());
        if (region == WorldLyricsPresentation.Region.AUTO)
            region = (cue.id().hashCode() & 1) == 0 ? WorldLyricsPresentation.Region.LEFT : WorldLyricsPresentation.Region.RIGHT;

        var range = distanceRange(client, preferences);
        double distance = range.clamp(requestedDistance);
        var fallback = region == WorldLyricsPresentation.Region.LEFT ? WorldLyricsPresentation.Region.RIGHT : WorldLyricsPresentation.Region.LEFT;
        var lanes = pairedBacking ? List.of(WorldLyricsPresentation.Region.BOTTOM, region, fallback, WorldLyricsPresentation.Region.TOP)
                : List.of(region, fallback, WorldLyricsPresentation.Region.TOP, WorldLyricsPresentation.Region.RIGHT);
        for (int attempt = 0; attempt < 16; attempt++) {
            double ratio = distance / Math.max(.8, requestedDistance);
            double width = Math.clamp(bounds.width * ratio * 1.05, .35, distance * .58);
            double height = Math.clamp(bounds.height * ratio * 1.05, .25, distance * .30);
            var lane = lanes.get((attempt + attempt / 8) % lanes.size());
            double side = switch (lane) {
                case LEFT -> -(distance * .18 + width * .55);
                case RIGHT -> distance * .18 + width * .55;
                case TOP -> focusAboveAim && attempt % 4 == 0 ? 0 : WorldLyricsStage.topSideSign(group, attempt) * (distance * .28 + width * .25);
                default -> 0;
            };
            double vertical = switch (lane) {
                case TOP -> distance * .26 + height * .60;
                case BOTTOM -> -(distance * .16 + height * .55);
                case LEFT, RIGHT -> (((group.index() & 1) == 0 ? .06 : -.06)
                        + (reserveBackingSpace ? .38 : 0)) * distance;
                default -> 0;
            };
            // Eight world sectors are considered; projection rejects sectors outside the actual view.
            int sector = context.sector(cue.id(), group.index(), attempt);
            double nudge = attempt < 8 ? 0 : ((group.index() & 1) == 0 ? 1 : -1) * Math.PI / 8;
            double bearing = Math.atan2(context.dirX(), context.dirZ()) + sector * Math.PI / 4 + nudge;
            Vec3d sectorForward = new Vec3d(Math.sin(bearing), Math.clamp(context.dirY(), -.35, .35), Math.cos(bearing)).normalize();
            if (context.speed() < .12) {
                double cameraBearing = Math.atan2(forward.x, forward.z);
                bearing = cameraBearing + (sector > 4 ? sector - 8 : sector) * Math.PI / 4 + nudge;
                sectorForward = new Vec3d(Math.sin(bearing), forward.y, Math.cos(bearing)).normalize();
            }
            Vec3d center = camera.add(sectorForward.multiply(distance)).add(right.multiply(side * .45)).add(up.multiply(vertical));
            center = atDistance(camera, center, distance);
            Vec3d towards = camera.subtract(center).normalize();
            double rotation = Math.atan2(towards.x, towards.z);
            double ny = Math.clamp(towards.y, -.75, .75), horizontal = Math.sqrt(1 - ny * ny);
            Vec3d normal = new Vec3d(Math.sin(rotation) * horizontal, ny, Math.cos(rotation) * horizontal);
            Vec3d across = new Vec3d(Math.cos(rotation), 0, -Math.sin(rotation));
            Anchor candidate = new Anchor(center.x, center.y, center.z, normal.x, normal.y, normal.z,
                    across.x, across.z, (float) rotation, false, width, height, 1, camera.distanceTo(center));
            if (withinView(client, camera, candidate) && separated(candidate) && freePanel(client, camera, candidate)) return candidate;

            if (attempt == 3) distance = range.clamp(requestedDistance * .68);
            if (attempt == 7) distance = range.clamp(Math.min(requestedDistance, 4));
            if (attempt == 11) distance = range.minimum();
        }
        return canUseGround && forward.y >= -.55
                ? findGroundSurface(client, camera, 1, bounds, WorldLyricsDirector.Preset.SIGN, requestedDistance)
                : null;
    }

    private static boolean separated(Anchor candidate) {
        var client = MinecraftClient.getInstance();
        var view = viewpoint(client, placementOwner != null && placementOwner.searchCamera != null ? placementOwner.searchCamera : WorldLyricsRenderHook.cameraPosition(client));
        var projected = WorldLyricsSpatial.project(panel(candidate), view);
        for (var scene : LINES.values()) {
            if (placementOwner != null && scene != placementOwner && scene.fit == ReadingFit.FULL
                    && placementOwner.cue.source().line().endMillis() > placementSongTime
                    && scene.cue.source().line().endMillis() <= placementSongTime) continue;
            for (Anchor other : scene.groupAnchors.values()) {
                if (WorldLyricsSpatial.worldOverlap(panel(candidate), panel(other), .12)
                        || WorldLyricsSpatial.overlap(projected, WorldLyricsSpatial.project(panel(other), view), .18)) return false;
            }
        }
        return true;
    }

    private static Anchor createAnchor(MinecraftClient client, Vec3d camera, int bands, ClientPreferences preferences,
                                       WorldLyricsDirector.Composition composition, double requestedDistance,
                                       PhraseBounds bounds) {
        if (groundPolicy != null)
            return findPolicyAnchor(client, camera, preferences, bounds, requestedDistance, bands);
        return createSpatialAnchor(client,camera,bands,preferences,composition,requestedDistance,bounds,0);
    }

    private static Anchor createSpatialAnchor(MinecraftClient client, Vec3d camera, int bands, ClientPreferences preferences,
                                              WorldLyricsDirector.Composition composition, double requestedDistance,
                                              PhraseBounds bounds, int attempt) {
        double yaw=Math.toRadians(client.gameRenderer.getCamera().getYaw());
        Vec3d movement=travel(client);
        boolean gliding=gliding(client) && movement.length()>.05;
        Vec3d forward=placementDirection(client);
        Vec3d right=new Vec3d(-forward.z,0,forward.x).normalize();
        if (right.lengthSquared()<.001) right=new Vec3d(-Math.cos(yaw),0,-Math.sin(yaw));
        boolean outdoors=client.world.isSkyVisible(BlockPos.ofFloored(camera));
        var position=effectivePosition(preferences);
        if (position==WorldLyricsSpace.Position.ADAPTIVE && bands>1) position=WorldLyricsSpace.Position.AROUND;
        var range = distanceRange(client, preferences);
        double distance = range.clamp(requestedDistance);
        double ratio=distance/Math.max(1,requestedDistance);
        double width=Math.clamp(bounds.width*ratio*1.15,1.2,distance*.62);
        double height=Math.clamp(bounds.height*ratio,Math.min(1.8,distance*.30),distance*(position==WorldLyricsSpace.Position.SKY || position==WorldLyricsSpace.Position.ADAPTIVE && outdoors ? .38 : .78));
        if (cinematicActive) { width = Math.min(width, distance * .42); height = Math.min(height, distance * .24); }
        Vec3d up = cinematicActive ? right.crossProduct(forward).normalize() : new Vec3d(0, 1, 0);
        for (int sign : new int[]{1,-1}) {
            var offset = cinematicActive ? WorldLyricsSpace.cinematicOffset(position, distance, width, sign)
                    : WorldLyricsSpace.offset(position,outdoors,gliding,distance,width,height,sign);
            Vec3d center=camera.add(forward.multiply(offset.forward())).add(right.multiply(offset.side())).add(up.multiply(offset.up()));
            center = atDistance(camera, center, distance);
            Vec3d towards=camera.subtract(center).normalize();
            double rotation=Math.atan2(towards.x,towards.z)+Math.toRadians(offset.yawDegrees());
            double ny=Math.clamp(towards.y,-.75,.75), horizontal=Math.sqrt(1-ny*ny);
            Vec3d normal=new Vec3d(Math.sin(rotation)*horizontal,ny,Math.cos(rotation)*horizontal);
            Vec3d across=new Vec3d(Math.cos(rotation),0,-Math.sin(rotation));
            Anchor anchor=new Anchor(center.x,center.y,center.z,normal.x,normal.y,normal.z,across.x,across.z,
                    (float)rotation,false,width,height,bands,camera.distanceTo(center));
            if (freePanel(client,camera,anchor)) {
                return anchor;
            }
        }
        // Stay outside the crosshair corridor even indoors; never fall back to a panel in the player's face.
        if (attempt < 3 && distance > range.minimum())
            return createSpatialAnchor(client,camera,bands,preferences,composition,distance*.68,bounds,attempt+1);
        return null;
    }

    /** Check the panel's center and both ends before fixing its position in the world. */
    private static Vec3d liftAboveGround(MinecraftClient client, Vec3d center, Vec3d right,
                                         double distance, double height, double depth) {
        double halfHeight = height * .5;
        double margin = .45 + Math.max(0, depth) * Math.max(1, distance / 6);
        double highestGround = Double.NEGATIVE_INFINITY;
        double halfSpan = Math.min(distance * .32, 24);
        for (double side : new double[]{-halfSpan, 0, halfSpan}) {
            Vec3d point = center.add(right.multiply(side));
            Vec3d start = new Vec3d(point.x, point.y + halfHeight + 2, point.z);
            Vec3d end = new Vec3d(point.x, point.y - halfHeight - margin - 3, point.z);
            BlockHitResult floor = ray(client, start, end);
            if (floor.getType() == HitResult.Type.BLOCK && floor.getSide() == Direction.UP)
                highestGround = Math.max(highestGround, floor.getPos().y);
        }
        if (highestGround == Double.NEGATIVE_INFINITY) return center;
        return new Vec3d(center.x, Math.max(center.y, highestGround + halfHeight + margin), center.z);
    }

    static Anchor interpolateAnchor(Anchor from, Anchor to, double progress, double rise) {
        double t = Math.clamp(progress, 0, 1);
        if (t <= 0) return from;
        if (t >= 1) return to;
        double yaw = from.rotationYaw + Math.atan2(Math.sin(to.rotationYaw - from.rotationYaw),
                Math.cos(to.rotationYaw - from.rotationYaw)) * t;
        double pitch = Math.asin(Math.clamp(from.normalY, -1, 1))
                + (Math.asin(Math.clamp(to.normalY, -1, 1))
                - Math.asin(Math.clamp(from.normalY, -1, 1))) * t;
        double horizontal = Math.cos(pitch);
        return new Anchor(
                from.x + (to.x - from.x) * t,
                from.y + (to.y - from.y) * t + rise * Math.sin(Math.PI * t),
                from.z + (to.z - from.z) * t,
                Math.sin(yaw) * horizontal, Math.sin(pitch), Math.cos(yaw) * horizontal,
                Math.cos(yaw), -Math.sin(yaw), (float) yaw, to.wall,
                from.width + (to.width - from.width) * t,
                from.height + (to.height - from.height) * t, to.bands,
                from.distance + (to.distance - from.distance) * t, to.ground);
    }

    private static boolean freePanel(MinecraftClient client, Vec3d camera, Anchor anchor) {
        return physicallyFreePanel(client, anchor) && visuallyClearPanel(client, camera, anchor);
    }

    private static Vec3d point(Anchor anchor, double side, double up, double depth) {
        var geometry = panel(anchor);
        var basis = geometry.basis();
        var position = geometry.center().add(basis.right().scale(anchor.width * side))
                .add(basis.up().scale(anchor.height * up)).add(basis.normal().scale(depth));
        return new Vec3d(position.x(), position.y(), position.z());
    }

    private static boolean repositionEnabled(ClientPreferences preferences, StudioOverrides.SceneSettings scene) {
        if (groundPolicy != null && !groundFlight) return false;
        return scene.reposition() != null ? scene.reposition() : preferences.isWorldLyricsReposition();
    }

    /** Only flat world glyphs opt into the final, unoccluded world pass. */
    public static boolean usesAlwaysVisiblePass() {
        return sceneSeeThrough(activeScene(RelayLyricsClient.preferences()));
    }

    private static boolean sceneSeeThrough(StudioOverrides.SceneSettings scene) {
        return Boolean.TRUE.equals(scene.seeThrough())
                && ("2d".equals(scene.renderMode()) || "2d_fixed".equals(scene.renderMode()));
    }

    private static boolean visuallyClearPanel(MinecraftClient client, Vec3d camera, Anchor anchor) {
        for (double[] sample : new double[][]{{0,0},{-.48,-.48},{-.48,.48},{.48,-.48},{.48,.48}}) {
            Vec3d position = point(anchor, sample[0], sample[1], 0);
            if (!client.world.isChunkLoaded(BlockPos.ofFloored(position)) || (!sceneSeeThrough(activeScene(RelayLyricsClient.preferences())) && !clearSight(client, camera, position))) return false;
        }
        return true;
    }

    private static double depthMotionLimit(Anchor anchor) { return anchor.wall || anchor.ground ? .025 : .08; }

    private static boolean physicallyFreePanel(MinecraftClient client, Anchor anchor) {
        return PHYSICAL_CLEARANCE.computeIfAbsent(anchor, key -> testPhysicalClearance(client, key));
    }

    private static boolean testPhysicalClearance(MinecraftClient client, Anchor anchor) {
        var preferences = RelayLyricsClient.preferences();
        var settings = activeScene(preferences);
        double configuredDepth = settings.extrudeDepth() == null
                ? Math.min(.3, preferences.getWorldLyricsDepth() * 2) : settings.extrudeDepth();
        double extrusion = Math.clamp(configuredDepth * Math.max(.5, anchor.distance / 6), .025, .65);
        var surface = panel(anchor); var basis = surface.basis();
        double depthMargin = depthMotionLimit(anchor) + .015;
        // Include the glyph plane itself as well as movement and extrusion on either side of it.
        var occupancy = new WorldLyricsSpatial.Panel(surface.center().add(basis.normal().scale(extrusion * .5 + .025)), basis,
                anchor.width + surface.animationMargin() * 2, anchor.height + surface.animationMargin() * 2,
                extrusion + 2 * depthMargin + .05, 0);
        var extent = occupancy.bounds();
        if (!extent.finite()) return false;
        double minX=extent.minX(), minY=extent.minY(), minZ=extent.minZ();
        double maxX=extent.maxX(), maxY=extent.maxY(), maxZ=extent.maxZ();
        var bounds = new net.minecraft.util.math.Box(minX, minY, minZ, maxX, maxY, maxZ);
        boolean large = (Math.ceil(maxX) - Math.floor(minX) + 1) * (Math.ceil(maxY) - Math.floor(minY) + 1)
                * (Math.ceil(maxZ) - Math.floor(minZ) + 1) > 4096;
        if (large) return clearLargePanel(client, occupancy, bounds);
        for (int x = (int) Math.floor(minX) >> 4; x <= (int) Math.floor(maxX) >> 4; x++)
            for (int z = (int) Math.floor(minZ) >> 4; z <= (int) Math.floor(maxZ) >> 4; z++)
                if (!client.world.isChunkLoaded(new BlockPos(x << 4, (int) Math.floor(minY), z << 4))) return false;
        return clearPanelBlocks(client, occupancy, bounds);
    }

    /** Large panels may span many air blocks. Inspect only occupied sections that intersect the panel. */
    private static boolean clearLargePanel(MinecraftClient client, WorldLyricsSpatial.Panel occupancy, net.minecraft.util.math.Box bounds) {
        int minX = (int) Math.floor(bounds.minX) >> 4, maxX = (int) Math.floor(bounds.maxX) >> 4;
        int minY = (int) Math.floor(bounds.minY) >> 4, maxY = (int) Math.floor(bounds.maxY) >> 4;
        int minZ = (int) Math.floor(bounds.minZ) >> 4, maxZ = (int) Math.floor(bounds.maxZ) >> 4;
        int bottom = client.world.getBottomSectionCoord();
        int occupied = 0;
        var axes = WorldLyricsSpatial.Basis.facing(new WorldLyricsSpatial.Vector(0, 0, 1), new WorldLyricsSpatial.Vector(1, 0, 0));
        for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++) {
            if (!client.world.isChunkLoaded(new BlockPos(x << 4, minY << 4, z << 4))) return false;
            var sections = client.world.getChunk(x, z).getSectionArray();
            for (int y = Math.max(minY, bottom); y <= Math.min(maxY, bottom + sections.length - 1); y++) {
                if (sections[y - bottom].isEmpty()) continue;
                int bx = x << 4, by = y << 4, bz = z << 4;
                var section = new WorldLyricsSpatial.Panel(new WorldLyricsSpatial.Vector(bx + 8, by + 8, bz + 8),
                        axes, 16, 16, 16, 0);
                if (!WorldLyricsSpatial.worldOverlap(occupancy, section, 0)) continue;
                if (++occupied > 6) return false;
                var slice = new net.minecraft.util.math.Box(Math.max(bounds.minX, bx), Math.max(bounds.minY, by), Math.max(bounds.minZ, bz),
                        Math.min(bounds.maxX, bx + 16), Math.min(bounds.maxY, by + 16), Math.min(bounds.maxZ, bz + 16));
                if (!clearPanelBlocks(client, occupancy, slice)) return false;
            }
        }
        return true;
    }

    private static boolean clearPanelBlocks(MinecraftClient client, WorldLyricsSpatial.Panel occupancy, net.minecraft.util.math.Box bounds) {
        int examined = 0;
        for (var collision : client.world.getBlockCollisions(null, bounds))
            for (var box : collision.getBoundingBoxes()) {
                if (++examined > 4096) return false;
                var obstacle = new WorldLyricsSpatial.Panel(new WorldLyricsSpatial.Vector((box.minX + box.maxX) * .5,
                        (box.minY + box.maxY) * .5, (box.minZ + box.maxZ) * .5),
                        WorldLyricsSpatial.Basis.facing(new WorldLyricsSpatial.Vector(0, 0, 1), new WorldLyricsSpatial.Vector(1, 0, 0)),
                        box.maxX - box.minX, box.maxY - box.minY, box.maxZ - box.minZ, 0);
                if (WorldLyricsSpatial.worldOverlap(occupancy, obstacle, 0)) return false;
            }
        return true;
    }

    private static void updateRoomClearance(MinecraftClient client, Vec3d eye) {
        if (frameClock < nextClearanceCheck) return;
        nextClearanceCheck = frameClock + 150_000_000L;
        ReadingFit measured;
        try {
            double left = opaqueDistance(client, eye, -2.4, 0, 0);
            double right = opaqueDistance(client, eye, 2.4, 0, 0);
            double north = opaqueDistance(client, eye, 0, 0, -2.4);
            double south = opaqueDistance(client, eye, 0, 0, 2.4);
            boolean lowCeiling = opaqueDistance(client, eye, 0, .65, 0) <= .65;
            double width = Math.min(left + right, north + south);
            double nearestWall = Math.min(Math.min(left, right), Math.min(north, south));
            double wordWidth = roomFit == ReadingFit.WORD ? 2.65 : 2.3;
            measured = width <= wordWidth || lowCeiling && nearestWall <= 1.15 ? ReadingFit.WORD
                    : width <= 4.8 || lowCeiling ? ReadingFit.SHORT : ReadingFit.FULL;
        } catch (DeferredSearch deferred) {
            return;
        }
        if (measured != candidateFit) {
            candidateFit = measured;
            clearanceChangeAt = frameClock;
        } else if (roomFit != measured) {
            long confirmation = measured.ordinal() < roomFit.ordinal() ? 400_000_000L : 1_100_000_000L;
            if (frameClock - clearanceChangeAt >= confirmation) {
                roomFit = measured;
                confined = roomFit == ReadingFit.WORD;
            }
        }
    }

    private static double opaqueDistance(MinecraftClient client, Vec3d eye, double x, double y, double z) {
        var hit = ray(client, eye, eye.add(x, y, z));
        return hit.getType() != HitResult.Type.MISS && material(client, hit) == WorldLyricsSpatial.Material.OPAQUE ? eye.distanceTo(hit.getPos()) : Double.POSITIVE_INFINITY;
    }

    private static WorldLyricsSpatial.Material material(MinecraftClient client, BlockHitResult hit) {
        var state = client.world.getBlockState(hit.getBlockPos());
        String id = net.minecraft.registry.Registries.BLOCK.getId(state.getBlock()).toString();
        if (id.contains("glass") || id.equals("minecraft:ice") || id.equals("minecraft:frosted_ice")) return WorldLyricsSpatial.Material.GLASS;
        if (id.contains("leaves") || id.endsWith(":vine") || id.endsWith("_vines") || id.endsWith(":short_grass") || id.endsWith(":tall_grass") || id.contains("fern")
                || id.contains("flower") || id.contains("sapling") || id.contains("bush")) return WorldLyricsSpatial.Material.FOLIAGE;
        return WorldLyricsSpatial.Material.OPAQUE;
    }

    private static boolean clearSight(MinecraftClient client, Vec3d start, Vec3d end) {
        var occlusion = new WorldLyricsSpatial.VisualOcclusion();
        Vec3d direction = end.subtract(start).normalize(), cursor = start;
        for (int layer = 0; layer < 128; layer++) {
            var hit = ray(client, cursor, end, true);
            if (hit.getType() != HitResult.Type.BLOCK) return true;
            var block = hit.getBlockPos();
            var boxes = new ArrayList<WorldLyricsSpatial.Box>();
            for (var box : client.world.getBlockState(block).getOutlineShape(client.world, block).getBoundingBoxes())
                boxes.add(new WorldLyricsSpatial.Box(new WorldLyricsSpatial.Vector(block.getX() + box.minX,
                        block.getY() + box.minY, block.getZ() + box.minZ), new WorldLyricsSpatial.Vector(block.getX() + box.maxX,
                        block.getY() + box.maxY, block.getZ() + box.maxZ)));
            var coverage = WorldLyricsSpatial.coverage(vector(cursor), vector(end), boxes);
            occlusion.add(material(client, hit), coverage.thickness());
            if (occlusion.blocked()) return false;
            cursor = cursor.add(end.subtract(cursor).multiply(coverage.exitFraction())).add(direction.multiply(.004));
            if (cursor.subtract(end).dotProduct(direction) >= 0) return true;
        }
        // Unknown under a traversal limit must never be mistaken for a newly blocked existing anchor.
        throw DeferredSearch.INSTANCE;
    }

    private static BlockHitResult ray(MinecraftClient client, Vec3d start, Vec3d end) { return ray(client, start, end, false); }
    private static BlockHitResult ray(MinecraftClient client, Vec3d start, Vec3d end, boolean visual) {
        var key = new RayKey(start, end, visual);
        var cached = placementOwner == null ? RAY_CACHE.get(key) : placementOwner.searchRays.get(key);
        // Ground placement must not reuse indefinitely old search-owner hits.
        if (cached != null && cached.tick <= rayTick && (groundPolicy == null && placementOwner != null || rayTick - cached.tick <= 4)) return cached.hit;
        cached = RAY_CACHE.get(key);
        if (cached != null && cached.tick <= rayTick && rayTick - cached.tick <= 4) {
            if (placementOwner != null) placementOwner.searchRays.put(key, cached);
            return cached.hit;
        }
        if (!RAYS.tryAcquire()) throw DeferredSearch.INSTANCE;
        peakRaycasts = Math.max(peakRaycasts, RAYS.used());
        var hit = client.world.raycast(new RaycastContext(start, end, visual ? RaycastContext.ShapeType.OUTLINE : RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, client.player));
        if (RAY_CACHE.size() > 4096) RAY_CACHE.remove(RAY_CACHE.keySet().iterator().next());
        var result = new CachedRay(hit, rayTick);
        RAY_CACHE.put(key, result);
        if (placementOwner != null) placementOwner.searchRays.put(key, result);
        return hit;
    }

    private static boolean surfacePlacementAllowed(ClientPreferences preferences) {
        return groundPolicy == null && effectivePosition(preferences) != WorldLyricsSpace.Position.SKY && context.speed() <= 9 && !cinematicActive;
    }

    private static boolean wallPlacementAllowed(ClientPreferences preferences) {
        return preferences.isWorldLyricsAutoWalls() && surfacePlacementAllowed(preferences);
    }

    private static Anchor findPolicyAnchor(MinecraftClient client, Vec3d camera, ClientPreferences preferences,
                                           PhraseBounds bounds, double requestedDistance, int bands) {
        if (!groundFlight) {
            return findStrictGround(client, camera, preferences, bounds, requestedDistance, bands);
        }
        var range = distanceRange(client, preferences);
        double wanted = range.clamp(Math.max(requestedDistance, 8 + context.speed() * 1.5));
        Vec3d aim = searchDirection(client);
        double bearing = Math.atan2(aim.x, aim.z);
        for (double ratio : new double[]{1, .7, .45}) {
            double distance = range.clamp(wanted * ratio);
            double width = Math.clamp(bounds.width * distance / Math.max(1, requestedDistance), .6, distance * .58);
            double height = Math.clamp(bounds.height * distance / Math.max(1, requestedDistance), .35, distance * .30);
            for (double angle : new double[]{0, -.35, .35}) {
                double yaw = bearing + angle;
                Vec3d forward = new Vec3d(Math.sin(yaw), 0, Math.cos(yaw));
                Vec3d right = new Vec3d(-forward.z, 0, forward.x);
                Vec3d center = camera.add(forward.multiply(distance)).add(0, Math.max(1, distance * .15 + height * .5), 0);
                Anchor sky = new Anchor(center.x, center.y, center.z, -forward.x, 0, -forward.z,
                        right.x, right.z, (float)Math.atan2(-forward.x, -forward.z), false,
                        width, height, bands, camera.distanceTo(center));
                if (withinView(client, camera, sky, true) && separated(sky) && freePanel(client, camera, sky)) return sky;
            }
        }
        return null;
    }

    private static StudioContext.GroundContext groundContext(MinecraftClient client, Anchor anchor, StudioOverrides.SceneSettings settings) {
        if (client.player == null) return StudioContext.GroundContext.EMPTY;
        Double floor = anchor == null ? null : GROUND_HEIGHTS.get(anchor);
        boolean supported = anchor != null && anchor.ground && floor != null;
        boolean flight = client.player.getAbilities().flying || gliding(client);
        var physics = settings.groundPhysics();
        if (!RelayLyricsClient.preferences().isLyricsAnimations()) physics = null;
        return new StudioContext.GroundContext(true, client.player.isOnGround(), flight,
                groundPolicy != null && groundFlight, groundHandoffAt != 0, supported,
                supported ? floor : 0, supported ? Math.max(0,anchor.y-floor) : 0, physics);
    }

    private static Anchor movedAnchor(Anchor a,double x,double y,double z,double width) {
        return new Anchor(x,y,z,a.normalX,a.normalY,a.normalZ,a.rightX,a.rightZ,a.rotationYaw,
                a.wall,width,a.height,a.bands,a.distance,a.ground,a.rightY);
    }

    /** Conservative world-space swept box. Reject unloaded chunks and bound the collision work. */
    private static boolean clearSweep(MinecraftClient client, Anchor from, Anchor to, double lift, double extra) {
        if (groundChecks >= 24) { if (PLACEMENT_DEBUG.enabled()) PLACEMENT_DEBUG.count(Reason.BUDGET); return false; }
        groundChecks++;
        var a=panel(from); var b=panel(to);
        double radius=Math.max(Math.hypot(from.width,from.height),Math.hypot(to.width,to.height))*.5;
        boolean rotating=Math.abs(from.normalY-to.normalY)>.01 || Math.abs(from.normalX-to.normalX)>.01
                || Math.abs(from.normalZ-to.normalZ)>.01;
        var extent=a.bounds().union(b.bounds());
        if (!extent.finite()) return false;
        double pad=.04+extra;
        double minX=extent.minX()-pad, minY=extent.minY()-pad, minZ=extent.minZ()-pad;
        double maxX=extent.maxX()+pad, maxY=extent.maxY()+pad+Math.max(0,lift), maxZ=extent.maxZ()+pad;
        if(rotating) {
            minX=Math.min(minX,Math.min(from.x,to.x)-radius-pad); maxX=Math.max(maxX,Math.max(from.x,to.x)+radius+pad);
            minY=Math.min(minY,Math.min(from.y,to.y)-radius-pad); maxY=Math.max(maxY,Math.max(from.y,to.y)+radius+pad);
            minZ=Math.min(minZ,Math.min(from.z,to.z)-radius-pad); maxZ=Math.max(maxZ,Math.max(from.z,to.z)+radius+pad);
        }
        if ((maxX-minX+1)*(maxY-minY+1)*(maxZ-minZ+1)>4096) {
            if (PLACEMENT_DEBUG.enabled()) PLACEMENT_DEBUG.count(Reason.BUDGET);
            return false;
        }
        for(int x=(int)Math.floor(minX)>>4;x<=(int)Math.floor(maxX)>>4;x++)
            for(int z=(int)Math.floor(minZ)>>4;z<=(int)Math.floor(maxZ)>>4;z++)
                if(!client.world.isChunkLoaded(new BlockPos(x << 4, (int) Math.floor(minY), z << 4))) return false;
        var bounds=new net.minecraft.util.math.Box(minX,minY,minZ,maxX,maxY,maxZ);
        var occupancy=new WorldLyricsSpatial.Panel(new WorldLyricsSpatial.Vector((minX+maxX)*.5,(minY+maxY)*.5,(minZ+maxZ)*.5),
                WorldLyricsSpatial.Basis.facing(new WorldLyricsSpatial.Vector(0,0,1),new WorldLyricsSpatial.Vector(1,0,0)),
                maxX-minX,maxY-minY,maxZ-minZ,0);
        boolean clear=clearPanelBlocks(client,occupancy,bounds);
        if (PLACEMENT_DEBUG.enabled()) PLACEMENT_DEBUG.region(new WorldLyricsSpatial.Bounds(minX,minY,minZ,maxX,maxY,maxZ),
                clear ? Reason.SWEEP_CLEAR : Reason.SWEEP_BLOCKED);
        return clear;
    }

    private static double permittedFall(MinecraftClient client, Anchor anchor, double requested) {
        if(requested<=0) return 0;
        return FALL_CLEARANCE.computeIfAbsent(new FallClearanceKey(anchor,requested),key -> {
            Anchor a=key.anchor();
            for(double ratio:FALL_RATIOS)
                if(clearSweep(client,a,a,requested*ratio,Math.min(.15,a.width*.035))) return requested*ratio;
            return 0.0;
        });
    }

    private static double wordSupport(MinecraftClient client, Anchor anchor,int word,int page,double center,double halfWidth) {
        if (!Double.isFinite(center) || !Double.isFinite(halfWidth)) return 0;
        return WORD_SUPPORT.computeIfAbsent(new WordSupportKey(anchor,word,page,center,halfWidth), key -> {
            var heights=GROUND_PROFILES.get(anchor); var highest=GROUND_HEIGHTS.get(anchor);
            if(heights==null || highest==null || Math.abs(center)+halfWidth>anchor.width*.5) return 0.0;
            double support=StudioGroundPhysics.supportHeight(heights,(center-halfWidth)/(anchor.width*.5),(center+halfWidth)/(anchor.width*.5));
            if(!Double.isFinite(support)) return 0.0;
            double delta=Math.clamp(support-highest,-1.05,0);
            if(delta>-.04) return 0.0;
            var wordAnchor=movedAnchor(anchor,anchor.x+anchor.rightX*center,anchor.y,anchor.z+anchor.rightZ*center,halfWidth*2);
            var destination=movedAnchor(wordAnchor,wordAnchor.x,wordAnchor.y+delta,wordAnchor.z,wordAnchor.width);
            return clearSweep(client,wordAnchor,destination,0,0) ? delta : 0.0;
        });
    }

    /** Exact ray endpoints, same world tick. Cache misses still consume the shared ray budget. */
    private static double groundSupport(MinecraftClient client, Vec3d sample) {
        var from=sample.add(0,2.0,0); var to=sample.add(0,-9,0);
        var key=new RayKey(from,to,false);
        Double cached=GROUND_SUPPORT_CACHE.get(key);
        if(cached!=null) return cached;
        var hit=ray(client,from,to);
        double surface=Double.NaN;
        if(hit.getType()==HitResult.Type.BLOCK && hit.getSide()==Direction.UP
                && solidFace(client,hit) && client.world.getFluidState(hit.getBlockPos()).isEmpty()) surface=hit.getPos().y;
        if(GROUND_SUPPORT_CACHE.size()<512) GROUND_SUPPORT_CACHE.put(key,surface);
        return surface;
    }

    /** Fixed, supported ground panels. Search smaller footprints rather than falling back to air. */
    private static Anchor findStrictGround(MinecraftClient client, Vec3d camera, ClientPreferences preferences,
                                           PhraseBounds bounds, double requestedDistance, int bands) {
        var settings = activeScene(preferences);
        double tilt = StudioWorldPlacement.groundTilt(groundPolicy, settings.groundTilt());
        double offset = settings.groundOffset() == null ? .08 : settings.groundOffset();
        var range = distanceRange(client, preferences);
        double wanted = range.clamp(Math.min(requestedDistance, 28));
        Vec3d aim = searchDirection(client);
        double bearing = Math.atan2(aim.x, aim.z);
        double configuredDepth = settings.extrudeDepth() == null ? Math.min(.3, preferences.getWorldLyricsDepth() * 2) : settings.extrudeDepth();
        double previousDistance = Double.NaN;
        for (double fraction : GROUND_DISTANCES) {
            double distance = range.clamp(wanted * fraction);
            if (distance == previousDistance) continue;
            previousDistance = distance;
            double ratio = distance / Math.max(1, requestedDistance);
            double width = Math.clamp(bounds.width * ratio, .6, Math.max(.6, Math.min(16, distance * .55)));
            double height = Math.clamp(bounds.height * ratio, .35, Math.max(.35, Math.min(6, distance * .32)));
            double depth = Math.clamp(configuredDepth * Math.max(.5, distance / 6), .025, .65) + .13;
            var geometry = StudioWorldPlacement.geometry(tilt, height, depth, Math.min(height * .10, .16), offset);
            for (double angle : GROUND_ANGLES) {
                double yaw = bearing + angle;
                Vec3d forward = new Vec3d(Math.sin(yaw), 0, Math.cos(yaw));
                Vec3d right = new Vec3d(Math.cos(yaw + Math.PI), 0, -Math.sin(yaw + Math.PI));
                Vec3d center = camera.add(forward.multiply(distance));
                double low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;
                double[] columns = {Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
                boolean supported = true;
                samples: for (double along : GROUND_ALONG) {
                    for (double side : GROUND_SIDES) {
                        Vec3d sample = center.add(right.multiply(width * side)).add(forward.multiply(geometry.footprintHalf() * along));
                        double surface=groundSupport(client,sample);
                        if (PLACEMENT_DEBUG.enabled()) PLACEMENT_DEBUG.segment(vector(sample.add(0,2,0)),
                                vector(Double.isFinite(surface) ? new Vec3d(sample.x,surface+.025,sample.z) : sample.add(0,-9,0)),
                                Double.isFinite(surface) ? Reason.SUPPORT : Reason.NO_SUPPORT);
                        if (!Double.isFinite(surface)) { supported=false; break samples; }
                        low = Math.min(low, surface); high = Math.max(high, surface);
                        if (!StudioWorldPlacement.validRelief(low,high,tilt)) {
                            if (PLACEMENT_DEBUG.enabled()) PLACEMENT_DEBUG.segment(vector(sample.add(0,2,0)),
                                    vector(new Vec3d(sample.x,surface+.025,sample.z)),Reason.RELIEF);
                            supported=false; break samples;
                        }
                        int column = side < 0 ? 0 : side > 0 ? 2 : 1;
                        columns[column] = Math.max(columns[column], surface);
                    }
                }
                if (!supported || !StudioWorldPlacement.validRelief(low, high, tilt)) continue;
                double y = high + geometry.verticalHalf() + geometry.clearance();
                Anchor anchor = new Anchor(center.x, y, center.z,
                        -forward.x * geometry.normalHorizontal(), geometry.normalY(), -forward.z * geometry.normalHorizontal(),
                        right.x, right.z, (float)Math.atan2(-forward.x, -forward.z),
                        false, width, height, bands, camera.distanceTo(new Vec3d(center.x, y, center.z)), true);
                boolean visible=withinView(client,camera,anchor,true);
                boolean separatedHere=visible && separated(anchor);
                boolean free=separatedHere && freePanel(client,camera,anchor);
                if (PLACEMENT_DEBUG.enabled()) PLACEMENT_DEBUG.region(panel(anchor).bounds(),
                        !visible ? Reason.OUTSIDE_VIEW : !separatedHere ? Reason.OVERLAP : !free ? Reason.OBSTRUCTED : Reason.ACCEPTED);
                if (free) {
                    GROUND_HEIGHTS.put(anchor, high); GROUND_PROFILES.put(anchor, columns);
                    return anchor;
                }
            }
        }
        return null;
    }

    private static Anchor findGroundSurface(MinecraftClient client, Vec3d camera, int bands,
                                            PhraseBounds bounds, WorldLyricsDirector.Preset preset, double desiredDistance) {
        Vec3d view = searchDirection(client);
        double bearing = Math.atan2(view.x, view.z);
        double distance = distanceRange(client, RelayLyricsClient.preferences()).clamp(Math.min(desiredDistance, groundPolicy == null ? 12 : 28));
        double width = Math.clamp(bounds.width, .7, Math.max(.7, Math.min(groundPolicy == null ? 7.5 : 16, distance * .5))), height = Math.clamp(bounds.height, .5, groundPolicy == null ? 2.5 : 6);
        for (int sector : new int[]{-1,1,0,-2,2,3,-3,4}) {
            double angle = bearing + sector * Math.PI / 4;
            Vec3d forward = new Vec3d(Math.sin(angle), 0, Math.cos(angle)), right = new Vec3d(-forward.z, 0, forward.x);
            Vec3d center = camera.add(forward.multiply(distance));
            double low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;
            boolean stable = true;
            for (double side : new double[]{-.48,0,.48}) {
                Vec3d sample = center.add(right.multiply(width * side));
                var hit = ray(client, sample.add(0, 3, 0), sample.add(0, -8, 0));
                if (hit.getType() != HitResult.Type.BLOCK || hit.getSide() != Direction.UP || !solidFace(client, hit)
                        || !client.world.getFluidState(hit.getBlockPos()).isEmpty()) { stable = false; break; }
                low = Math.min(low, hit.getPos().y); high = Math.max(high, hit.getPos().y);
            }
            if (!stable || high - low > .20) continue;
            Anchor flat = new Anchor(center.x, high + .065, center.z, 0, 1, 0, right.x, right.z,
                    (float) Math.atan2(-forward.x, -forward.z), false, width, height, bands, camera.distanceTo(new Vec3d(center.x, high, center.z)), true);
            if ((groundPolicy == null || groundPolicy.flat()) && withinView(client, camera, flat) && separated(flat) && supportedFloor(client, flat) && freePanel(client, camera, flat)) return flat;
            if (groundPolicy != null && groundPolicy.flat()) continue;
            Anchor standing = new Anchor(center.x, high + height * .5 + (groundPolicy == null ? .24 : .12), center.z, -forward.x, 0, -forward.z,
                    right.x, right.z, (float) Math.atan2(-forward.x, -forward.z), false, width, height, bands,
                    camera.distanceTo(new Vec3d(center.x, high + height * .5, center.z)), true);
            if (withinView(client, camera, standing) && separated(standing) && freePanel(client, camera, standing)) return standing;
        }
        return null;
    }

    private static boolean supportedFloor(MinecraftClient client, Anchor flat) {
        for (double x : new double[]{-.48, 0, .48}) for (double y : new double[]{-.48, 0, .48}) {
            Vec3d position = point(flat, x, y, 0);
            var support = ray(client, position.add(0, .2, 0), position.add(0, -.25, 0));
            if (support.getType() != HitResult.Type.BLOCK || support.getSide() != Direction.UP || !solidFace(client, support)
                    || Math.abs(support.getPos().y - (flat.y - .065)) > .1) return false;
        }
        return true;
    }

    private static Anchor findSurface(MinecraftClient client, Vec3d camera, int bands, PhraseBounds bounds,
                                      double requestedDistance, boolean centered, double minimumDistance, int readingGroup) {
        Vec3d view = searchDirection(client);
        double bearing = Math.atan2(view.x, view.z);
        var viewGeometry = viewpoint(client, camera);
        var candidates = new ArrayList<WallCandidate>();
        for (int sector : new int[]{-1,1,0,-2,2,3,-3,4}) {
            double angle = bearing + sector * Math.PI / 4;
            Vec3d direction = new Vec3d(Math.sin(angle), Math.clamp(view.y, -.5, .5), Math.cos(angle)).normalize();
            var hit = ray(client, camera, camera.add(direction.multiply(16)));
            if (hit.getType() != HitResult.Type.BLOCK || !hit.getSide().getAxis().isHorizontal() || !solidFace(client, hit)) continue;
            if (camera.distanceTo(hit.getPos()) < minimumDistance) continue;
            Direction face = hit.getSide();
            Vec3d normal = new Vec3d(face.getOffsetX(), 0, face.getOffsetZ());
            double facing = camera.subtract(hit.getPos()).normalize().dotProduct(normal);
            if (facing >= .38) candidates.add(new WallCandidate(hit, facing * 3 - Math.abs(sector) * .12));
        }
        candidates.sort(Comparator.comparingDouble(WallCandidate::score).reversed());
        for (var candidate : candidates.stream().limit(2).toList()) {
            var hit = candidate.hit; Direction face = hit.getSide();
            Vec3d normal = new Vec3d(face.getOffsetX(), 0, face.getOffsetZ()), right = new Vec3d(normal.z, 0, -normal.x);
            double ratio = Math.clamp(camera.distanceTo(hit.getPos()) / Math.max(.8, requestedDistance), .75, 4);
            // More than one lyric can use the same face. Try tangent offsets when the centered
            // footprint covers the aim, clips a floor, or overlaps another phrase on this wall.
            for (double fit : new double[]{1, .8}) {
                double width = Math.clamp(bounds.width * ratio, .7, 7.5) * fit;
                double height = Math.clamp(bounds.height * ratio, .5, 3.5) * fit;
                double rise = .37 + height * .65, sidestep = .44 + width * .58;
                double upperRow = .68 + height * 1.75, diagonal = .25 + width * .7, diagonalRise = .25 + height * .7;
                positions:
                for (double[] offset : new double[][]{{0, 0}, {0, rise}, {sidestep, 0}, {-sidestep, 0},
                        {0, upperRow}, {diagonal, diagonalRise}, {-diagonal, diagonalRise}, {0, -rise}}) {
                    Vec3d faceCenter = hit.getPos().add(right.multiply(offset[0])).add(0, offset[1], 0);
                    Vec3d center = faceCenter.add(normal.multiply(.065));
                    Anchor anchor = new Anchor(center.x, center.y, center.z, normal.x, 0, normal.z, right.x, right.z,
                            (float) Math.atan2(normal.x, normal.z), true, width, height, bands, camera.distanceTo(center));
                    var footprint = WorldLyricsSpatial.project(panel(anchor), viewGeometry);
                    if (!centered && footprint.minX() < .045 && footprint.maxX() > -.045
                            && footprint.minY() < .045 && footprint.maxY() > -.045) {
                        tracePlacement("wall:aim", anchor); continue;
                    }
                    if (!withinView(client, camera, anchor, readingGroup >= 0)) { tracePlacement("wall:view", anchor); continue; }
                    if (readingGroup >= 0 ? !separatedWord(placementOwner, readingGroup, anchor, viewGeometry, false) : !separated(anchor)) {
                        tracePlacement("wall:overlap", anchor); continue;
                    }
                    for (double x : new double[]{-.48,0,.48}) for (double y : new double[]{-.48,0,.48}) {
                        Vec3d position = faceCenter.add(right.multiply(x * width)).add(0, y * height, 0);
                        var support = ray(client, position.add(normal.multiply(.2)), position.subtract(normal.multiply(.2)));
                        if (support.getType() != HitResult.Type.BLOCK || support.getSide() != face || !solidFace(client, support)
                                || support.getPos().distanceTo(position) > .10) {
                            tracePlacement("wall:support", anchor); continue positions;
                        }
                    }
                    if (!freePanel(client, camera, anchor)) { tracePlacement("wall:blocked", anchor); continue; }
                    tracePlacement("wall:usable", anchor);
                    return anchor;
                }
            }
        }
        return null;
    }

    private static boolean solidFace(MinecraftClient client, BlockHitResult hit) {
        var position = hit.getBlockPos();
        if (!client.world.isChunkLoaded(position) || material(client, hit) != WorldLyricsSpatial.Material.OPAQUE) return false;
        var local = hit.getPos().subtract(position.getX(), position.getY(), position.getZ());
        // A slab's actual top face is valid support even though it is below the block's unit-cube top.
        for (var box : client.world.getBlockState(position).getCollisionShape(client.world, position).getBoundingBoxes()) {
            boolean x = local.x >= box.minX - .005 && local.x <= box.maxX + .005;
            boolean y = local.y >= box.minY - .005 && local.y <= box.maxY + .005;
            boolean z = local.z >= box.minZ - .005 && local.z <= box.maxZ + .005;
            boolean supported = switch (hit.getSide()) {
                case UP -> x && z && Math.abs(local.y - box.maxY) < .025;
                case DOWN -> x && z && Math.abs(local.y - box.minY) < .025;
                case EAST -> y && z && Math.abs(local.x - box.maxX) < .025;
                case WEST -> y && z && Math.abs(local.x - box.minX) < .025;
                case SOUTH -> x && y && Math.abs(local.z - box.maxZ) < .025;
                case NORTH -> x && y && Math.abs(local.z - box.minZ) < .025;
            };
            if (supported) return true;
        }
        return false;
    }
    private static double findGround(MinecraftClient client, double x, double z, double cameraY) {
        var hit = ray(client, new Vec3d(x, cameraY + 2, z), new Vec3d(x, cameraY - 8, z));
        return hit.getType() == HitResult.Type.BLOCK ? hit.getPos().y : cameraY - 2;
    }
    private record RayKey(Vec3d start, Vec3d end, boolean visual) { }
    private record CachedRay(BlockHitResult hit, long tick) { }
    private static final class DeferredSearch extends RuntimeException {
        static final DeferredSearch INSTANCE = new DeferredSearch();
        private DeferredSearch() { super(null, null, false, false); }
    }



    private record LineKey(LyricLine line, boolean backing) {
        @Override public int hashCode() { return System.identityHashCode(line) * 31 + (backing ? 1 : 0); }
        @Override public boolean equals(Object o) { return o instanceof LineKey k && line == k.line && backing == k.backing; }
    }
    private record Piece(Text text, WorldLyricsPlan.Token token, int tokenIndex, int wordIndex, double x, double width,
                         double fragmentX, double fragmentWidth, double wordOffset, double wordWidth, double fraction, boolean rtl, double segmentCenter,
                         WorldLyricsExperience.Motion segmentMotion, WorldLyricsExperience.Motion glyphMotion,
                         long glyphStart, long glyphEnd, long entryStart) { }
    private record DrawRow(List<Piece> pieces, double width, Text backdrop, double backdropWidth) { }
    private record DrawPage(List<DrawRow> rows) { }
    private record Layout(List<WorldLyricsLayout.Page> pages, List<DrawPage> drawn, boolean timed, List<WorldLyricsPlan.Token> tokens, WorldLyricsPresentation.Cue cue, List<WorldLyricsStage.Group> groups,
                          double[] phraseOffsets, GradientRange[] wordRanges, double phraseWidth,
                          ReadingFit fit, List<Integer> fitEnds, dev.relaylyrics.client.studio.StudioReveal.Timeline studioTimeline) { }
    private record GradientRange(double start, double width) { }
    private record PhraseBounds(double width, double height) { }
    private record WordCoverage(double alpha, long at) { }

    static final class SceneLine {
        Anchor base;
        WorldLyricsPresentation.Cue cue;
        double requestedDistance;
        final LinkedHashMap<Integer, Anchor> groupAnchors = new LinkedHashMap<>();
        final Map<Integer, Long> conflictSince = new HashMap<>();
        final Map<Integer, Integer> conflictRanks = new HashMap<>();
        final Map<Integer, Long> conflictRecoverySince = new HashMap<>();
        final Map<Integer, WordCoverage> wordCoverage = new HashMap<>();
        final Map<RayKey, CachedRay> searchRays = new HashMap<>();
        Vec3d searchCamera, searchView, searchUp, readingHeading;
        WorldLyricsContext.Snapshot searchContext;
        long searchAt;
        SceneLine lead;
        final WorldLyricsRecovery.Monitor recovery = new WorldLyricsRecovery.Monitor();
        Layout compactLayout;
        Anchor compactAnchor;
        boolean compact, readable, placementFailed;
        long wordsStopAt = Long.MAX_VALUE;
        ReadingFit fit = ReadingFit.FULL;
        boolean fitLocked, openSky;
        int searchWord = -1, preparedIndex = -1;
        Anchor preparedAnchor;
        long yieldedAt = Long.MIN_VALUE;
        long scriptExitUntil = Long.MIN_VALUE;
        final Map<Integer, dev.relaylyrics.client.studio.composition.StudioAdaptiveFit.State> studioFit = new HashMap<>();
        long nextVisibilityCheck;
        Set<Integer> observedGroups = Set.of();
        Anchor from;
        final int slot;
        final WorldLyricsDirector.Composition composition;
        final PhraseBounds bounds;
        int worldLight;
        Layout layout;
        WorldLyricsContext.Snapshot layoutContext = context;
        List<WorldLyricsStage.Group> frozenGroups = List.of();
        long anchoredAt;
        long handoffAt, repairFadeAt;
        long moveStartedAt, moveDuration;
        double moveRise;
        int activePage;
        final StudioBillboard billboard = new StudioBillboard();
        final Set<Integer> particleEntered = new HashSet<>();
        final Set<Integer> particleSung = new HashSet<>();
        final Set<Integer> particleExited = new HashSet<>();
        boolean particlePhraseStarted;
        boolean particlePhraseEnded;
        StudioOverrides.SceneSettings studioSettings = StudioOverrides.SceneSettings.EMPTY;
        WorldLyricsSpatial.Vector billboardCenterOffset;
        WorldLyricsSpace.RelocationState relocation = new WorldLyricsSpace.RelocationState();
        SceneLine(Anchor base, int slot, WorldLyricsDirector.Composition composition, long now,
                  PhraseBounds bounds, int worldLight) {
            this.base = base; this.slot = slot; this.composition = composition;
            this.bounds = bounds; this.worldLight = worldLight;
            this.anchoredAt = now;
        }
        SceneLine(Anchor base, int slot, WorldLyricsDirector.Composition composition, long now) {
            this(base, slot, composition, now, new PhraseBounds(base.width, base.height), 15);
        }
        Anchor display(long now, boolean animate) {
            if (!animate || from == null) { from = null; return base; }
            double t = Math.clamp((now - moveStartedAt) / (double) moveDuration, 0, 1);
            if (t >= 1) { from = null; return base; }
            t = t * t * (3 - 2 * t);
            return interpolateAnchor(from, base, t, moveRise);
        }
    }
    private record WallCandidate(BlockHitResult hit, double score) { }
    static record Anchor(double x, double y, double z,
                          double normalX, double normalY, double normalZ, double rightX, double rightZ,
                          float rotationYaw, boolean wall, double width, double height, int bands, double distance,
                          boolean ground, double rightY) {
        Anchor(double x, double y, double z, double normalX, double normalY, double normalZ,
               double rightX, double rightZ, float rotationYaw, boolean wall,
               double width, double height, int bands, double distance, boolean ground) {
            this(x, y, z, normalX, normalY, normalZ, rightX, rightZ, rotationYaw, wall, width, height, bands, distance, ground, 0);
        }
        Anchor(double x, double y, double z, double normalX, double normalY, double normalZ,
               double rightX, double rightZ, float rotationYaw, boolean wall,
               double width, double height, int bands, double distance) {
            this(x, y, z, normalX, normalY, normalZ, rightX, rightZ, rotationYaw,
                    wall, width, height, bands, distance, false);
        }
    }
}
