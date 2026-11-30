package dev.relaylyrics.client;

import dev.relaylyrics.FanDroidMod;
import dev.relaylyrics.client.music.MusicService;
import dev.relaylyrics.client.rhythm.MusicRhythm;
import dev.relaylyrics.client.rhythm.RhythmFiles;
import dev.relaylyrics.client.ui.LyricsConfigScreen;
import dev.relaylyrics.client.ui.LyricsOverlay;
import dev.relaylyrics.client.ui.UpdateIslandScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.ActionResult;

public final class RelayLyricsClient implements ClientModInitializer {
    private static ClientPreferences preferences;
    private static LyricsOverlay overlay;
    private static MusicService music;
    private static boolean disabledByRelay;
    private static boolean meshProbeArmed;
    private static int meshProbeTicks;
    private static boolean effectsProbeArmed;
    private static int effectsProbeTicks;

    public static ClientPreferences preferences() {
        if (preferences == null) preferences = (Boolean.getBoolean("lyrica.worldExperienceSelfTest") || Boolean.getBoolean("lyrica.geminiWorldSelfTest")) ? new ClientPreferences() : ClientPreferences.load();
        return preferences;
    }

    public static LyricsOverlay overlay() { return overlay; }
    public static MusicService music() { return music; }
    public static boolean disabledByRelay() { return disabledByRelay; }

    @Override
    public void onInitializeClient() {
        if (FabricLoader.getInstance().isModLoaded("fandroid")) {
            disabledByRelay = true;
            FanDroidMod.LOGGER.warn("Relay is installed, so its built-in lyrics popup will be used instead");
            return;
        }

        LyricsOverlay.initializeRenderingBackend();
        CompatibilityManager.initialize();
        dev.relaylyrics.client.studio.particles.LyricsParticleRuntime.installNativeSpawner(PresencePlatform::spawnNativeParticle);
        dev.relaylyrics.client.studio.LyricaStudioRuntime.initialize(preferences());

        overlay = new LyricsOverlay(preferences());
        overlay.setRhythmAudioListener(MusicRhythm::acceptAudio);
        if (!Boolean.getBoolean("lyrica.geminiWorldSelfTest") && !Boolean.getBoolean("lyrica.worldExperienceSelfTest") && !Boolean.getBoolean("lyrica.worldMeshSelfTest") && !Boolean.getBoolean("lyrica.effectsSelfTest") && !Boolean.getBoolean("lyrica.configSelfTest") && !Boolean.getBoolean("lyrica.motionArtworkSelfTest"))
            music = new MusicService(overlay, preferences());
        if (music != null) music.subscribeIsolatedRhythmAudio(MusicRhythm::acceptIsolatedAudio);
        GoogleFontManager.restore(preferences().getGoogleFontFamily(),
                preferences().getLyricsFontWeight().cssWeight(), overlay::fontChanged);
        InventoryLyricsInteraction.register();
        SettingsKeyBinding.register();
        MusicPresence.initialize();
        dev.relaylyrics.client.karaoke.KaraokeClient.initialize();
        WorldLyricsRenderHook.register();
        net.fabricmc.fabric.api.resource.ResourceManagerHelper.get(net.minecraft.resource.ResourceType.CLIENT_RESOURCES)
                .registerReloadListener(new net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener() {
                    public net.minecraft.util.Identifier getFabricId() { return net.minecraft.util.Identifier.of("relaylyrics", "world_mesh"); }
                    public void reload(net.minecraft.resource.ResourceManager manager) {
                        MinecraftClient.getInstance().execute(() -> {
                            dev.relaylyrics.client.ui.WorldTextMesh.clear();
                            overlay.fontChanged();
                            dev.relaylyrics.client.music.WorldGeminiRenderer.close();
                        });
                    }
                });
        if (Boolean.getBoolean("lyrica.worldMeshSelfTest"))
            ClientLifecycleEvents.CLIENT_STARTED.register(client -> meshProbeArmed = true);
        if (Boolean.getBoolean("lyrica.effectsSelfTest"))
            ClientLifecycleEvents.CLIENT_STARTED.register(client -> effectsProbeArmed = true);
        if (Boolean.getBoolean("lyrica.configSelfTest"))
            ClientLifecycleEvents.CLIENT_STARTED.register(client -> effectsProbeArmed = true);
        if (Boolean.getBoolean("lyrica.motionArtworkSelfTest"))
            ClientLifecycleEvents.CLIENT_STARTED.register(client -> effectsProbeArmed = true);
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (effectsProbeArmed && client.getOverlay() == null && ++effectsProbeTicks >= 10) {
                effectsProbeArmed = false;
                client.options.getGuiScale().setValue(1);
                client.onResolutionChanged();
                if (Boolean.getBoolean("lyrica.motionArtworkSelfTest")) dev.relaylyrics.client.ui.MotionArtworkProbe.start();
                else if (Boolean.getBoolean("lyrica.configSelfTest")) dev.relaylyrics.client.ui.LyricsConfigProbe.start();
                else client.setScreen(new dev.relaylyrics.client.ui.LyricsEffectsProbe());
            }
            if (meshProbeArmed && client.getOverlay() == null && ++meshProbeTicks >= 10) {
                meshProbeArmed = false;
                try {
                    dev.relaylyrics.client.ui.WorldTextMesh.verifyFontCapture();
                    LyricsConfigScreen.verifyWorldTabVisibility();
                }
                finally { client.scheduleStop(); }
            }
            dev.relaylyrics.client.ui.JadeIslandProbe.tick(client);
            dev.relaylyrics.client.ui.GeminiWorldProbe.tick();
            MusicRhythm.tick(client.player == null ? null : client.world, music, overlay, preferences(), System.nanoTime());
            dev.relaylyrics.client.compat.JiAfkRhythm.tick(client.player != null && client.world != null, System.nanoTime());
            if (client.player != null) {
                String fileNotice = RhythmFiles.takeNotice();
                if (fileNotice != null) client.player.sendMessage(net.minecraft.text.Text.translatable(fileNotice), false);
            }
            overlay.tick();
            if (music != null) {
                dev.relaylyrics.client.compat.JiAfkPlayback.tick(music, client.world != null);
                music.tickAudioDucking(client.world != null);
                music.tickAutoAudioOutputReload(client.world != null);
                music.tickGeminiShaders();
                if (client.player != null) {
                    var update = music.support().takeNotification();
                    if (update != null) UpdateIslandScreen.announce(music.support(), update);
                }
            }
            dev.relaylyrics.client.karaoke.KaraokeClient.tick();
            MusicPresence.tick();
            var statusServer = client.getCurrentServerEntry();
            StatusReporter.tick(client.player != null && client.world != null && client.getNetworkHandler() != null,
                    statusServer == null ? null : statusServer.address);
            ProfileReporter.tick(client.player != null && client.world != null && client.getNetworkHandler() != null,
                    statusServer == null ? null : statusServer.address);
            dev.relaylyrics.client.ui.WorldLyricsProbe.tick(client);
            dev.relaylyrics.client.ui.WorldLyricsRenderer.tickPlayerMotion(client);
            boolean worldReactive = dev.relaylyrics.client.studio.reactive.WorldReactiveRuntime.config().isActive();
            boolean particlesActive = dev.relaylyrics.client.studio.particles.LyricsParticleRuntime.isActive();
            if (worldReactive || particlesActive) {
                long reactiveNow = System.nanoTime();
                var telemetry = MusicRhythm.studioTelemetry(reactiveNow);
                var tier = dev.relaylyrics.client.ui.WorldLyricsRenderer.currentAdaptiveTier();
                boolean inWorld = client.player != null && client.world != null;
                if (worldReactive) {
                    dev.relaylyrics.client.studio.reactive.WorldReactiveRuntime.tick(
                            client.world, inWorld,
                            inWorld ? client.player.getX() : 0.0,
                            inWorld ? client.player.getY() : 0.0,
                            inWorld ? client.player.getZ() : 0.0,
                            telemetry, tier, reactiveNow);
                }
                if (particlesActive) {
                    dev.relaylyrics.client.studio.particles.LyricsParticleRuntime.tick(reactiveNow, tier, telemetry);
                }
            }
            dev.relaylyrics.client.ui.WorldTextMesh.tick();
            dev.relaylyrics.client.music.WorldLyricsLights.tick(client.world, System.nanoTime(),
                    preferences().isWorldLyrics() && preferences().isLyricsVisible() && preferences().isWorldLyricsTerrainLight());
            InventoryLyricsController.tick(client);
        });
        // Keep the normal HUD pass as a fallback. Inventory screens receive a
        // dedicated non-blurred pass after their own rendering. Do not render
        // both passes in handled screens: they would advance the cover-hover
        // animation once toward closed and once toward open every frame.
        HudRenderCallback.EVENT.register((context, tickCounter) -> {
            dev.relaylyrics.client.karaoke.KaraokePlatform.paintPopups(false);
            var screen = MinecraftClient.getInstance().currentScreen;
            if (screen == null) {
                boolean updateNotice = UpdateIslandScreen.hasNotice();
                if (!updateNotice || !overlay.isPopupDocked()) InventoryLyricsController.renderWorldHud(context);
                dev.relaylyrics.client.ui.GeminiWorldProbe.hud(context);
                if (updateNotice) UpdateIslandScreen.renderNotice(context, -1, -1);
                else JadeIsland.render(context);
                dev.relaylyrics.client.ui.PresetReceipt.renderHud(context);
            }
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            ProfileReporter.close();
            MusicRhythm.close();
            dev.relaylyrics.client.karaoke.KaraokeClient.clear();
            preferences().save();
            if (overlay != null) overlay.close();
            MusicPresence.close();
            if (music != null) music.close();
            dev.relaylyrics.client.music.WorldGeminiRenderer.close();
        });
        FanDroidMod.LOGGER.info("Relay Lyrics standalone popup initialized");
    }
}
