package dev.relaylyrics.client.studio.world;

import java.util.Map;

/**
 * Pure-Java immutable snapshots of Minecraft world, player, camera, and anchor frame state.
 * Completely decoupled from Minecraft classes so scripts and tests run without a game instance.
 */
public final class StudioWorldModels {
    private StudioWorldModels() { }

    public record BlockSnapshot(
            String id,
            boolean loaded,
            boolean air,
            boolean hasCollision,
            boolean transparent,
            boolean fluid,
            String fluidType,
            String collisionShape,
            int light,
            int skyLight,
            int blockLight,
            String biome,
            Map<String, String> properties) {
        public static final BlockSnapshot UNLOADED = new BlockSnapshot(
                "minecraft:void_air", false, true, false, true, false, "", "empty",
                0, 0, 0, "", Map.of());

        public BlockSnapshot {
            id = id == null ? "minecraft:air" : id;
            fluidType = fluidType == null ? "" : fluidType;
            collisionShape = collisionShape == null ? "empty" : collisionShape;
            light = Math.clamp(light, 0, 15);
            skyLight = Math.clamp(skyLight, 0, 15);
            blockLight = Math.clamp(blockLight, 0, 15);
            biome = biome == null ? "" : biome;
            properties = properties == null ? Map.of() : Map.copyOf(properties);
        }

        public boolean isEmptySpace() {
            return loaded && !hasCollision && !fluid;
        }

        public String state(String name) {
            if (name == null || name.isBlank()) return "";
            return properties.getOrDefault(name.strip(), "");
        }

        public boolean hasState(String name, String expectedValue) {
            if (name == null || name.isBlank()) return false;
            String actual = properties.get(name.strip());
            if (actual == null) return false;
            return expectedValue == null || actual.equals(expectedValue);
        }

        public String stateString() {
            if (properties.isEmpty()) return id;
            StringBuilder sb = new StringBuilder(id).append('[');
            boolean first = true;
            for (var e : properties.entrySet()) {
                if (!first) sb.append(',');
                first = false;
                sb.append(e.getKey()).append('=').append(e.getValue());
            }
            return sb.append(']').toString();
        }
    }

    public record SurfaceHit(
            boolean exists,
            double wx,
            double wy,
            double wz,
            double nx,
            double ny,
            double nz,
            double distance,
            String face,
            BlockSnapshot block) {
        public static final SurfaceHit EMPTY = new SurfaceHit(
                false, 0, 0, 0, 0, 0, 1, 0, "", BlockSnapshot.UNLOADED);

        public SurfaceHit {
            face = face == null ? "" : face;
            block = block == null ? BlockSnapshot.UNLOADED : block;
        }
    }

    public record WorldEnvSnapshot(
            long timeOfDay,
            long totalTime,
            boolean raining,
            boolean thundering,
            String dimension,
            String biome,
            int light,
            int skyLight,
            int blockLight,
            long worldTick) {
        public static final WorldEnvSnapshot EMPTY = new WorldEnvSnapshot(
                6000L, 6000L, false, false, "minecraft:overworld", "minecraft:plains", 15, 15, 0, 0L);

        public WorldEnvSnapshot {
            dimension = dimension == null ? "" : dimension;
            biome = biome == null ? "" : biome;
            light = Math.clamp(light, 0, 15);
            skyLight = Math.clamp(skyLight, 0, 15);
            blockLight = Math.clamp(blockLight, 0, 15);
        }

        public long dayTime() {
            return Math.floorMod(timeOfDay, 24_000L);
        }

        public boolean isDay() {
            long t = dayTime();
            return t < 12_500L || t >= 23_500L;
        }

        public boolean isNight() {
            return !isDay();
        }

        public String weather() {
            if (thundering) return "thunder";
            if (raining) return "rain";
            return "clear";
        }
    }

    public record PlayerSnapshot(
            double x,
            double y,
            double z,
            double vx,
            double vy,
            double vz,
            double yaw,
            double pitch,
            boolean onGround,
            boolean sneaking,
            boolean sprinting,
            boolean swimming,
            boolean flying) {
        public static final PlayerSnapshot EMPTY = new PlayerSnapshot(
                0, 64, 0, 0, 0, 0, 0, 0, true, false, false, false, false);

        public double speed() {
            return Math.sqrt(vx * vx + vy * vy + vz * vz);
        }
    }

    public record CameraSnapshot(
            double x,
            double y,
            double z,
            double dirX,
            double dirY,
            double dirZ,
            double yaw,
            double pitch) {
        public static final CameraSnapshot EMPTY = new CameraSnapshot(0, 65.6, 0, 0, 0, 1, 0, 0);
    }

    /**
     * Orthonormal frame mapping local lyric composition coordinates (in lineHeight units)
     * to/from Minecraft world coordinates.
     */
    public record AnchorFrame(
            double x,
            double y,
            double z,
            double rightX,
            double rightY,
            double rightZ,
            double upX,
            double upY,
            double upZ,
            double normalX,
            double normalY,
            double normalZ,
            double unitScale) {
        public static final AnchorFrame IDENTITY = new AnchorFrame(
                0, 66, 6,
                1, 0, 0,
                0, 1, 0,
                0, 0, -1,
                1.0);

        public AnchorFrame {
            unitScale = Double.isFinite(unitScale) && unitScale > 0.01 ? unitScale : 1.0;
        }

        public double[] localToWorld(double lx, double ly, double lz) {
            double sx = lx * unitScale;
            double sy = ly * unitScale;
            double sz = lz * unitScale;
            return new double[]{
                    x + rightX * sx + upX * sy + normalX * sz,
                    y + rightY * sx + upY * sy + normalY * sz,
                    z + rightZ * sx + upZ * sy + normalZ * sz
            };
        }

        public double[] worldToLocal(double wx, double wy, double wz) {
            double dx = wx - x;
            double dy = wy - y;
            double dz = wz - z;
            double inv = 1.0 / unitScale;
            return new double[]{
                    (dx * rightX + dy * rightY + dz * rightZ) * inv,
                    (dx * upX + dy * upY + dz * upZ) * inv,
                    (dx * normalX + dy * normalY + dz * normalZ) * inv
            };
        }

        public double[] localDirToWorld(double dx, double dy, double dz) {
            double wx = rightX * dx + upX * dy + normalX * dz;
            double wy = rightY * dx + upY * dy + normalY * dz;
            double wz = rightZ * dx + upZ * dy + normalZ * dz;
            double len = Math.sqrt(wx * wx + wy * wy + wz * wz);
            if (len < 1e-6) return new double[]{ normalX, normalY, normalZ };
            return new double[]{ wx / len, wy / len, wz / len };
        }

        public double[] worldDirToLocal(double wx, double wy, double wz) {
            double lx = wx * rightX + wy * rightY + wz * rightZ;
            double ly = wx * upX + wy * upY + wz * upZ;
            double lz = wx * normalX + wy * normalY + wz * normalZ;
            double len = Math.sqrt(lx * lx + ly * ly + lz * lz);
            if (len < 1e-6) return new double[]{ 0, 0, 1 };
            return new double[]{ lx / len, ly / len, lz / len };
        }
    }
}
