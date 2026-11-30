package dev.relaylyrics.client;

import dev.relaylyrics.client.karaoke.KaraokeClient;
import dev.relaylyrics.client.rhythm.OsuBeatmaps;
import dev.relaylyrics.client.rhythm.RhythmFiles;
import dev.relaylyrics.client.rhythm.MusicRhythm;

import dev.relaylyrics.client.presence.*;
import dev.relaylyrics.client.ui.MusicPresenceRenderer;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.util.hit.HitResult;
import java.util.*;

/** Yarn platform adapter; never sends the Minecraft access token to Supabase. */
public final class PresencePlatform {
    private PresencePlatform() { }
    public static void register() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registries) -> dispatcher.register(
                ClientCommandManager.literal("music")
                .executes(ctx -> MusicPresence.show(MinecraftClient.getInstance().getSession().getUsername()))
                .then(ClientCommandManager.literal("profile")
                        .executes(ctx -> ProfileReporter.open(profileAccount()))
                        .then(ClientCommandManager.literal("code").executes(ctx -> ProfileReporter.openCode(profileAccount())))
                        .then(ClientCommandManager.literal("server")
                                .then(ClientCommandManager.literal("name")
                                        .then(ClientCommandManager.argument("name", StringArgumentType.greedyString())
                                                .executes(ctx -> ProfileReporter.nameServer(profileServerAddress(),
                                                        StringArgumentType.getString(ctx, "name").strip()))))
                                .then(ClientCommandManager.literal("reset")
                                        .executes(ctx -> ProfileReporter.nameServer(profileServerAddress(), null))))
                        .then(ClientCommandManager.literal("stats")
                                .then(ClientCommandManager.literal("on").executes(ctx -> ProfileReporter.stats(true)))
                                .then(ClientCommandManager.literal("off").executes(ctx -> ProfileReporter.stats(false)))))
                .then(ClientCommandManager.literal("listen")
                        .then(ClientCommandManager.literal("stop").executes(ctx -> KaraokeClient.stopListening()))
                        .then(ClientCommandManager.literal("share").executes(ctx -> MusicPresence.shareListen(true)))
                        .then(ClientCommandManager.literal("unshare").executes(ctx -> MusicPresence.shareListen(false)))
                        .then(ClientCommandManager.literal("queue").executes(ctx -> MusicPresence.listenQueue()))
                        .then(ClientCommandManager.argument("host", StringArgumentType.string()).suggests((ctx, builder) -> {
                            for (String name : names())
                                if (name.toLowerCase(Locale.ROOT).startsWith(builder.getRemainingLowerCase())) builder.suggest(name);
                            return builder.buildFuture();
                        }).executes(ctx -> KaraokeClient.listen(StringArgumentType.getString(ctx, "host")))))
                .then(ClientCommandManager.literal("sharing")
                        .then(ClientCommandManager.literal("on").executes(ctx -> MusicPresence.sharing(true)))
                        .then(ClientCommandManager.literal("off").executes(ctx -> MusicPresence.sharing(false))))
                .then(ClientCommandManager.literal("rhythm")
                        .then(ClientCommandManager.literal("status").executes(ctx -> {
                            String status = MusicRhythm.status(System.nanoTime());
                            ctx.getSource().sendFeedback(status.startsWith("@")
                                    ? Text.translatable(status.substring(1)) : Text.literal(status));
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("file")
                                .then(ClientCommandManager.argument("path", StringArgumentType.greedyString()).executes(ctx -> {
                                    var music = RelayLyricsClient.music();
                                    String message = RhythmFiles.importFile(music == null ? null : music.snapshot(),
                                            StringArgumentType.getString(ctx, "path"));
                                    ctx.getSource().sendFeedback(Text.translatable(message));
                                    return 1;
                                })))
                        .then(ClientCommandManager.literal("offset").then(ClientCommandManager.argument("ms", IntegerArgumentType.integer(-2000, 2000))
                                .executes(ctx -> {
                                    var music = RelayLyricsClient.music();
                                    int ms = IntegerArgumentType.getInteger(ctx, "ms");
                                    String message = OsuBeatmaps.adjust(music == null ? null : music.snapshot(), ms);
                                    ctx.getSource().sendFeedback(Text.translatable(message, ms));
                                    return 1;
                                }))))
                .then(ClientCommandManager.argument("player", StringArgumentType.word()).suggests((ctx, builder) -> {
                    for (String name : names()) if (name.toLowerCase(Locale.ROOT).startsWith(builder.getRemainingLowerCase())) builder.suggest(name);
                    return builder.buildFuture();
                }).executes(ctx -> MusicPresence.show(StringArgumentType.getString(ctx, "player"))))));
        HudRenderCallback.EVENT.register((context, counter) -> MusicPresenceRenderer.render(context, counter.getTickDelta(false)));
    }
    public static MusicPresence.Context context() {
        var client = MinecraftClient.getInstance(); var network = client.getNetworkHandler();
        var server = client.getCurrentServerEntry();
        if (client.world == null || client.player == null || network == null) return null;
        String address = server == null ? client.getServer() != null && client.getServer().isRemote() ? "localhost:" + client.getServer().getServerPort() : null : server.address;
        if (address == null) return null;
        var account = client.getSession().getUuidOrNull(); if (account == null) account = client.player.getUuid();
        try {
            Set<UUID> players = new HashSet<>();
            network.getPlayerList().forEach(p -> players.add(p.getProfile().getId()));
            return new MusicPresence.Context(new MusicPresenceClient.Identity(account, client.player.getUuid(),
                    client.getSession().getUsername(), PresenceScope.serverHash(address)), Set.copyOf(players));
        } catch (IllegalArgumentException ignored) { return null; }
    }
    private static String profileServerAddress() {
        var server = MinecraftClient.getInstance().getCurrentServerEntry();
        return server == null ? null : server.address;
    }

    public static ProfileReporter.Account profileAccount() {
        var session = MinecraftClient.getInstance().getSession();
        return session.getUuidOrNull() == null ? null : new ProfileReporter.Account(session.getUuidOrNull(), session.getUsername());
    }
    public static void prove(String serverId) throws Exception {
        var client = MinecraftClient.getInstance(); var session = client.getSession();
        client.getSessionService().joinServer(session.getUuidOrNull(), session.getAccessToken(), serverId);
    }
    public static UUID lookingAt() {
        var client = MinecraftClient.getInstance();
        if (client.world == null || client.player == null || client.currentScreen != null || client.options.hudHidden) return null;
        Vec3d eye = WorldLyricsRenderHook.cameraPosition(client);
        var direction = new org.joml.Vector3f(0, 0, -1).rotate(client.gameRenderer.getCamera().getRotation());
        Vec3d end = eye.add(direction.x * 24, direction.y * 24, direction.z * 24);
        var block = client.world.raycast(new RaycastContext(eye, end, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, client.player));
        double closest = block.getType() == HitResult.Type.MISS ? 24 * 24 : eye.squaredDistanceTo(block.getPos());
        UUID target = null;
        for (var player : client.world.getPlayers()) {
            if (player == client.player || !player.isAlive() || player.isInvisibleTo(client.player) || MusicPresence.track(player.getUuid()) == null) continue;
            var hit = player.getBoundingBox().expand(.12).raycast(eye, end);
            if (hit.isPresent()) { double distance = eye.squaredDistanceTo(hit.get());
                if (distance < closest) { closest = distance; target = player.getUuid(); }
            }
        }
        double card = MusicPresenceRenderer.hoveredCardDistance();
        if (card * card < closest) return MusicPresence.pinned();
        return target;
    }
    public static double[] anchor(UUID id, float delta) {
        var client = MinecraftClient.getInstance();
        if (client.world == null || client.player == null) return null;
        for (var p : client.world.getPlayers()) if (p.getUuid().equals(id) && p.isAlive() && !p.isInvisibleTo(client.player) && p.squaredDistanceTo(client.player) <= 24 * 24) {
            var pos = p.getLerpedPos(delta).add(0, p.getHeight() * .75, 0);
            var eye = WorldLyricsRenderHook.cameraPosition(client);
            var block = client.world.raycast(new RaycastContext(eye, pos, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, client.player));
            if (block.getType() != HitResult.Type.MISS && eye.squaredDistanceTo(block.getPos()) + .1 < eye.squaredDistanceTo(pos)) return null;
            return new double[]{pos.x - eye.x, pos.y - eye.y, pos.z - eye.z};
        }
        return null;
    }
    /** Pose follows the remote player's body, independent of the viewer's camera rotation. */
    public static double[] cardPose(UUID id, float delta, int side) {
        var client = MinecraftClient.getInstance();
        var anchor = anchor(id, delta); if (anchor == null) return null;
        for (var p : client.world.getPlayers()) if (p.getUuid().equals(id)) {
            double yaw = Math.PI - Math.toRadians(p.bodyYaw);
            return new double[]{anchor[0], anchor[1] + .55, anchor[2], yaw, side};
        }
        return null;
    }
    public static boolean cardBlocked(double[] pose) {
        var client = MinecraftClient.getInstance();
        var eye = WorldLyricsRenderHook.cameraPosition(client);
        double x = pose[0] - Math.cos(pose[3]) * .90 * pose[4] + eye.x;
        double y = pose[1] - .38 + eye.y;
        double z = pose[2] + Math.sin(pose[3]) * .90 * pose[4] + eye.z;
        return client.world.getBlockCollisions(null, new net.minecraft.util.math.Box(x-.39,y-.43,z-.39,x+.39,y+.43,z+.39)).iterator().hasNext();
    }
    public static float renderDelta() { return MinecraftClient.getInstance().getRenderTickCounter().getTickDelta(false); }
    public static double fov(float delta) { var c = MinecraftClient.getInstance(); return ((dev.relaylyrics.mixin.PresenceCameraMixin)c.gameRenderer).lyrica$presenceFov(c.gameRenderer.getCamera(), delta, true); }
    public static List<String> names() {
        var network = MinecraftClient.getInstance().getNetworkHandler();
        return network == null ? List.of() : network.getPlayerList().stream().map(p -> p.getProfile().getName()).toList();
    }
    public static UUID findPlayer(String name) {
        var network = MinecraftClient.getInstance().getNetworkHandler();
        if (network != null) for (var p : network.getPlayerList()) if (p.getProfile().getName().equalsIgnoreCase(name)) return p.getProfile().getId();
        return null;
    }
    public static void showProfileCode(String code) {
        var client = MinecraftClient.getInstance();
        client.execute(() -> {
            var hud = client.inGameHud;
            hud.setTitleTicks(0, 300, 10);
            hud.setSubtitle(Text.translatable("music.lyrica.profile.code_title"));
            hud.setTitle(Text.literal(code));
        });
    }

    public static void copyProfileLink(java.net.URI invite) {
        var client = MinecraftClient.getInstance();
        client.execute(() -> {
            try {
                client.keyboard.setClipboard(invite.toString());
                message("music.lyrica.profile.browser_clipboard");
            } catch (RuntimeException ignored) {
                message("music.lyrica.profile.browser_error");
            }
        });
    }
    public static void message(String key, Object... args) {
        var client = MinecraftClient.getInstance(); client.execute(() -> client.inGameHud.getChatHud().addMessage(Text.translatable(key, args)));
    }
    public static void clearArtwork() { MusicPresenceRenderer.clear(); }
    public static void probeTick() { dev.relaylyrics.client.ui.MusicPresenceProbe.tick(); }

    public static void spawnNativeParticle(String particleId, double x, double y, double z,
                                           double vx, double vy, double vz, int rgb, float scale, boolean alwaysVisible) {
        try {
            var client = MinecraftClient.getInstance();
            if (client.world == null || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) return;
            String id = particleId == null ? "end_rod" : particleId.strip().toLowerCase(Locale.ROOT);
            net.minecraft.particle.ParticleEffect effect = resolveParticleEffect(id, rgb, scale);
            double pvX = Double.isFinite(vx) ? vx : 0.0;
            double pvY = Double.isFinite(vy) ? vy : 0.0;
            double pvZ = Double.isFinite(vz) ? vz : 0.0;
            float pScale = Float.isFinite(scale) ? scale : 1.0f;
            if ("cherry_leaves".equals(id) || "minecraft:cherry_leaves".equals(id)) {
                pvX = pvX * 0.18;
                pvY = Math.clamp(pvY * 0.12, -0.025, 0.015);
                pvZ = pvZ * 0.18;
                pScale = Math.clamp(pScale, 0.5f, 2.5f);
            }
            if (alwaysVisible) {
                var p = client.particleManager.addParticle(effect, x, y, z, pvX, pvY, pvZ);
                if (p != null && pScale > 0.05f) {
                    p.scale(Math.clamp(pScale, 0.25f, 4.0f));
                }
            } else {
                client.world.addParticle(effect, x, y, z, pvX, pvY, pvZ);
            }
        } catch (Throwable ignored) { }
    }

    private static net.minecraft.particle.ParticleEffect resolveParticleEffect(String id, int rgb, float scale) {
        return switch (id) {
            case "flame" -> net.minecraft.particle.ParticleTypes.FLAME;
            case "smoke" -> net.minecraft.particle.ParticleTypes.SMOKE;
            case "star", "firework" -> net.minecraft.particle.ParticleTypes.FIREWORK;
            case "heart" -> net.minecraft.particle.ParticleTypes.HEART;
            case "spark", "electric_spark" -> net.minecraft.particle.ParticleTypes.ELECTRIC_SPARK;
            case "enchant" -> net.minecraft.particle.ParticleTypes.ENCHANT;
            case "soul" -> net.minecraft.particle.ParticleTypes.SOUL;
            case "soul_fire", "soul_fire_flame" -> net.minecraft.particle.ParticleTypes.SOUL_FIRE_FLAME;
            case "dust" -> new net.minecraft.particle.DustParticleEffect(
                    new org.joml.Vector3f(((rgb >> 16) & 0xFF) / 255f, ((rgb >> 8) & 0xFF) / 255f, (rgb & 0xFF) / 255f),
                    Math.clamp(scale, 0.25f, 4.0f));
            default -> {
                var ident = net.minecraft.util.Identifier.tryParse(id.contains(":") ? id : "minecraft:" + id);
                if (ident != null) {
                    var type = net.minecraft.registry.Registries.PARTICLE_TYPE.get(ident);
                    if (type instanceof net.minecraft.particle.ParticleEffect pe) {
                        yield pe;
                    }
                }
                yield net.minecraft.particle.ParticleTypes.END_ROD;
            }
        };
    }
}
