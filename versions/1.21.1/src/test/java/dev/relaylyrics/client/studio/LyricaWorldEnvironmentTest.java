package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.studio.script.LyricaScriptParser;
import dev.relaylyrics.client.studio.script.LyricaScriptRule;
import dev.relaylyrics.client.studio.world.StudioWorldModels;
import dev.relaylyrics.client.studio.world.StudioWorldSession;
import dev.relaylyrics.client.studio.world.StudioWorldView;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

public class LyricaWorldEnvironmentTest {

    private static final class MockWorldView implements StudioWorldView {
        final Map<Long, StudioWorldModels.BlockSnapshot> blocks = new HashMap<>();
        StudioWorldModels.WorldEnvSnapshot env = new StudioWorldModels.WorldEnvSnapshot(
                6000L, 6000L, false, false, "minecraft:overworld", "minecraft:plains", 15, 15, 0, 1L);
        StudioWorldModels.PlayerSnapshot player = new StudioWorldModels.PlayerSnapshot(
                0, 64, -4, 0.2, 0.0, 0.0, 0.0, 0.0, true, false, false, false, false);
        StudioWorldModels.CameraSnapshot camera = new StudioWorldModels.CameraSnapshot(
                0, 65.62, -4, 0, 0, 1, 0, 0);
        StudioWorldModels.AnchorFrame anchor = new StudioWorldModels.AnchorFrame(
                0, 66, 0, 1, 0, 0, 0, 1, 0, 0, 0, 1, 1.0);
        final AtomicInteger blockQueries = new AtomicInteger();

        static long key(int x, int y, int z) {
            return (((long) x & 0x3FFFFFL) << 42) | (((long) z & 0x3FFFFFL) << 20) | ((long) y & 0xFFFFFL);
        }

        void setBlock(int x, int y, int z, StudioWorldModels.BlockSnapshot snap) {
            blocks.put(key(x, y, z), snap);
        }

        static StudioWorldModels.BlockSnapshot stone(int light) {
            return new StudioWorldModels.BlockSnapshot("minecraft:stone", true, false, true, false, false, "",
                    "full", light, light, light, "minecraft:plains", Map.of());
        }

        static StudioWorldModels.BlockSnapshot glass(int light) {
            return new StudioWorldModels.BlockSnapshot("minecraft:glass", true, false, true, true, false, "",
                    "full", light, light, light, "minecraft:plains", Map.of());
        }

        static StudioWorldModels.BlockSnapshot water(int light) {
            return new StudioWorldModels.BlockSnapshot("minecraft:water", true, false, false, true, true, "water",
                    "empty", light, light, light, "minecraft:ocean", Map.of("level", "0"));
        }

        static StudioWorldModels.BlockSnapshot furnace(boolean lit, String facing, int light) {
            return new StudioWorldModels.BlockSnapshot("minecraft:furnace", true, false, true, false, false, "",
                    "full", light, 0, light, "minecraft:plains", Map.of("lit", String.valueOf(lit), "facing", facing));
        }

        static StudioWorldModels.BlockSnapshot air(int light) {
            return new StudioWorldModels.BlockSnapshot("minecraft:air", true, true, false, true, false, "",
                    "empty", light, light, 0, "minecraft:plains", Map.of());
        }

        @Override
        public StudioWorldModels.AnchorFrame anchorFrame() {
            return anchor;
        }

        @Override
        public boolean isLoaded(double wx, double wy, double wz) {
            var b = blocks.get(key((int) Math.floor(wx), (int) Math.floor(wy), (int) Math.floor(wz)));
            return b == null || b.loaded();
        }

        @Override
        public StudioWorldModels.BlockSnapshot blockAtWorld(double wx, double wy, double wz) {
            blockQueries.incrementAndGet();
            int bx = (int) Math.floor(wx), by = (int) Math.floor(wy), bz = (int) Math.floor(wz);
            return blocks.getOrDefault(key(bx, by, bz), air(env.isNight() ? 3 : 15));
        }

        @Override
        public StudioWorldModels.WorldEnvSnapshot environment() {
            return env;
        }

        @Override
        public StudioWorldModels.PlayerSnapshot player() {
            return player;
        }

        @Override
        public StudioWorldModels.CameraSnapshot camera() {
            return camera;
        }

        @Override
        public boolean isVisibleFromCamera(double wx, double wy, double wz) {
            double dx = wx - camera.x(), dy = wy - camera.y(), dz = wz - camera.z();
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (dist < 1e-4) return true;
            int steps = Math.min(48, Math.max(1, (int) Math.ceil(dist / 0.5)));
            for (int i = 1; i < steps; i++) {
                double t = (double) i / steps;
                var snap = blockAtWorld(camera.x() + dx * t, camera.y() + dy * t, camera.z() + dz * t);
                if (!snap.loaded()) return false;
                if (!snap.transparent() && snap.hasCollision()) return false;
            }
            return true;
        }

        @Override
        public StudioWorldModels.SurfaceHit raycastSurface(double ox, double oy, double oz, double dx, double dy, double dz, double maxDistance) {
            double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (len < 1e-6) return StudioWorldModels.SurfaceHit.EMPTY;
            double ndx = dx / len, ndy = dy / len, ndz = dz / len;
            double px = ox, py = oy, pz = oz;
            int steps = Math.min(80, Math.max(1, (int) Math.ceil(maxDistance / 0.35)));
            for (int i = 1; i <= steps; i++) {
                double d = Math.min(maxDistance, i * 0.35);
                double hx = ox + ndx * d, hy = oy + ndy * d, hz = oz + ndz * d;
                var snap = blockAtWorld(hx, hy, hz);
                if (!snap.loaded()) return StudioWorldModels.SurfaceHit.EMPTY;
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
                    return new StudioWorldModels.SurfaceHit(true, px, py, pz, nx, ny, nz, d, face, snap);
                }
                px = hx; py = hy; pz = hz;
            }
            return StudioWorldModels.SurfaceHit.EMPTY;
        }
    }

    private static StudioContext.PhraseContext phrase(MockWorldView world, String... words) {
        var line = new StudioContext.LineContext("line-1", String.join(" ", words), 0L, 3000L, 1000L, false, words.length, 6.0, false, false);
        var song = new StudioContext.SongContext("track-1", "Track", "Artist", "Album", 1000L, 180_000L, true);
        var measured = new java.util.ArrayList<StudioContext.MeasuredWord>(words.length);
        double x = 0;
        for (int i = 0; i < words.length; i++) {
            double w = words[i].length() * 6.0;
            measured.add(new StudioContext.MeasuredWord(i, i, i, 0, words[i], i * 400L, (i + 1) * 400L, w, 9.0, x, 0.0, 0.0, false));
            x += w + 4.0;
        }
        return new StudioContext.PhraseContext(line, song, 0, measured, 1000L, world);
    }

    private static LyricaScriptRule compileRule(String script) {
        var compiled = LyricaScriptParser.compile(script);
        return new LyricaScriptRule(compiled, 1L);
    }

    @Test
    void userExampleEmptySpaceAndDarkGlow() {
        var world = new MockWorldView();
        world.env = new StudioWorldModels.WorldEnvSnapshot(18000L, 18000L, false, false, "minecraft:overworld", "minecraft:deep_dark", 2, 2, 0, 1L);
        world.setBlock(0, 66, 0, MockWorldView.stone(2));
        String script = """
                if world.block_at(word.position).has_collision:
                    word.position = world.find_empty_space(radius=5)

                if world.light_at(word.position) <= 5:
                    word.glow = true
                """;
        var rule = compileRule(script);
        var overrides = rule.evaluatePhrase(phrase(world, "echo"));
        var ov = overrides.get(0);
        assertNotNull(ov);
        assertTrue(ov.offsetX() != 0.0 || ov.offsetY() != 0.0 || ov.offsetDepth() != 0.0,
                "Expected word to move out of solid stone block");
        assertNotNull(ov.emissive());
        assertTrue(ov.emissive() >= 0.9, "Expected word.glow = true in dark environment");
    }

    @Test
    void transparencyVsCollisionGlassStoneWaterAndVisibility() {
        var world = new MockWorldView();
        world.setBlock(0, 66, -2, MockWorldView.glass(12));
        world.setBlock(0, 65, -2, MockWorldView.glass(12));
        world.setBlock(2, 66, 0, MockWorldView.water(10));
        world.setBlock(2, 66, -2, MockWorldView.stone(8));
        world.setBlock(2, 65, -2, MockWorldView.stone(8));

        String script = """
                g = world.block_at([0, 0, -2])
                w = world.block_at([2, 0, 0])
                if g.transparent and g.has_collision and w.is_water and not w.has_collision:
                    if is_visible(word.position) and not is_visible([4, 0, 0]):
                        word.scale = 40
                """;
        var rule = compileRule(script);
        var ov = rule.evaluatePhrase(phrase(world, "clear")).get(0);
        assertNotNull(ov);
        assertEquals(2.0, ov.scaleMultiplier(), 1e-6);
    }

    @Test
    void blockStateQueriesAndFindMatchingSpace() {
        var world = new MockWorldView();
        world.setBlock(1, 66, 0, MockWorldView.furnace(true, "north", 13));
        world.setBlock(-1, 66, 0, MockWorldView.furnace(false, "south", 2));
        String script = """
                b = world.block_at([1, 0, 0])
                if b.has_state("lit", "true") and b.state("facing") == "north":
                    word.position = find_matching_space(radius=2, match="air")
                    word.bold = true
                """;
        var rule = compileRule(script);
        var ov1 = rule.evaluatePhrase(phrase(world, "ember")).get(0);
        var ov2 = rule.evaluatePhrase(phrase(world, "ember")).get(0);
        assertNotNull(ov1);
        assertEquals(Boolean.TRUE, ov1.bold());
        assertEquals(ov1.offsetX(), ov2.offsetX(), 1e-6);
        assertEquals(ov1.offsetY(), ov2.offsetY(), 1e-6);
        assertEquals(ov1.offsetDepth(), ov2.offsetDepth(), 1e-6);
    }

    @Test
    void spatialAlignmentAndCameraPlayerFunctions() {
        var world = new MockWorldView();
        for (int x = -2; x <= 2; x++) {
            for (int y = 64; y <= 68; y++) {
                world.setBlock(x, y, 3, MockWorldView.stone(10));
            }
        }
        String script = """
                hit = find_surface("forward", max_distance=8)
                if hit.exists:
                    word.position = align_to_wall("forward", offset=0.25)
                    word.rotation = face_camera()
                """;
        var rule = compileRule(script);
        var ov = rule.evaluatePhrase(phrase(world, "wall")).get(0);
        assertNotNull(ov);
        assertTrue(ov.offsetDepth() > 1.5 && ov.offsetDepth() < 3.1, "Expected word snapped near z=3 wall, got " + ov.offsetDepth());
        assertNotNull(ov.rotationY());
    }

    @Test
    void weatherLightingAndCacheInvalidation() {
        var world = new MockWorldView();
        world.env = new StudioWorldModels.WorldEnvSnapshot(16000L, 16000L, true, true, "minecraft:overworld", "minecraft:ocean", 4, 4, 0, 10L);
        String script = """
                if world.raining and world.is_night and world.biome == "minecraft:ocean":
                    word.emissive = 0.85
                    word.ambient_light = world.light / 15.0
                    word.light_blend = 0.6
                """;
        var rule = compileRule(script);

        var ovRain = rule.evaluatePhrase(phrase(world, "storm")).get(0);
        assertNotNull(ovRain);
        assertEquals(0.85, ovRain.emissive(), 1e-6);
        assertEquals(0.6, ovRain.lightBlend(), 1e-6);

        int queriesBefore = world.blockQueries.get();
        rule.evaluatePhrase(phrase(world, "storm"));
        int queriesAfterHit = world.blockQueries.get();
        assertEquals(queriesBefore, queriesAfterHit, "Expected cache hit with zero extra world queries");

        world.env = new StudioWorldModels.WorldEnvSnapshot(6000L, 20000L, false, false, "minecraft:overworld", "minecraft:plains", 15, 15, 0, 11L);
        var ovDay = rule.evaluatePhrase(phrase(world, "storm")).get(0);
        assertNull(ovDay.emissive(), "Expected cache invalidation when world stops raining");
    }

    @Test
    void queryBudgetAndUnloadedChunksAreBounded() {
        var world = new MockWorldView();
        world.setBlock(0, 66, 0, StudioWorldModels.BlockSnapshot.UNLOADED);
        var session = new StudioWorldSession(world);
        var unloaded = session.blockAtLocal(0, 0, 0);
        assertFalse(unloaded.loaded());
        assertFalse(unloaded.hasCollision());

        for (int i = 0; i < 300; i++) {
            session.blockAtWorld(i, 66, 0);
        }
        assertTrue(session.queryCount() <= StudioWorldSession.MAX_WORLD_QUERIES);
        assertTrue(world.blockQueries.get() <= StudioWorldSession.MAX_WORLD_QUERIES + 5);
    }

    @Test
    void allBuiltInExamplesCompileAndRunWithWorldContext() {
        var world = new MockWorldView();
        world.setBlock(0, 66, 3, MockWorldView.stone(4));
        var ctx = phrase(world, "hello", "world", "today");
        for (var ex : StudioScriptExamples.all()) {
            var rule = compileRule(ex.script());
            var result = rule.evaluatePhrase(ctx);
            assertNotNull(result, "Example " + ex.name() + " returned null");
            assertEquals(ctx.words().size(), result.size(), "Example " + ex.name() + " size mismatch");
        }
    }
}
