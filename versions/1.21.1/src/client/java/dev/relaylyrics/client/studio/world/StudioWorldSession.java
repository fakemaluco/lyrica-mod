package dev.relaylyrics.client.studio.world;

import dev.relaylyrics.client.studio.world.StudioWorldModels.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Per-phrase budgeted and cached wrapper around {@link StudioWorldView}.
 * Enforces loaded-chunk checks, distance caps, and query/raycast budgets.
 */
public final class StudioWorldSession {
    public static final double MAX_QUERY_DISTANCE = 24.0;
    public static final int MAX_WORLD_QUERIES = 128;
    public static final int MAX_RAYCASTS = 16;
    public static final int MAX_SEARCH_RADIUS = 10;

    private final StudioWorldView view;
    private final AnchorFrame frame;
    private final Map<Long, BlockSnapshot> blockCache = new HashMap<>();
    private int queryCount;
    private int raycastCount;

    public StudioWorldSession(StudioWorldView view) {
        this.view = view == null ? StudioWorldView.EMPTY : view;
        this.frame = this.view.anchorFrame();
    }

    public StudioWorldView view() {
        return view;
    }

    public AnchorFrame frame() {
        return frame;
    }

    public int queryCount() {
        return queryCount;
    }

    public int raycastCount() {
        return raycastCount;
    }

    public BlockSnapshot blockAtLocal(double lx, double ly, double lz) {
        double[] w = frame.localToWorld(lx, ly, lz);
        return blockAtWorld(w[0], w[1], w[2]);
    }

    public BlockSnapshot blockAtWorld(double wx, double wy, double wz) {
        if (!Double.isFinite(wx) || !Double.isFinite(wy) || !Double.isFinite(wz)) {
            return BlockSnapshot.UNLOADED;
        }
        double distSq = sq(wx - frame.x()) + sq(wy - frame.y()) + sq(wz - frame.z());
        if (distSq > MAX_QUERY_DISTANCE * MAX_QUERY_DISTANCE) {
            return BlockSnapshot.UNLOADED;
        }
        int bx = (int) Math.floor(wx);
        int by = (int) Math.floor(wy);
        int bz = (int) Math.floor(wz);
        long key = packBlock(bx, by, bz);
        BlockSnapshot cached = blockCache.get(key);
        if (cached != null) {
            return cached;
        }
        if (queryCount >= MAX_WORLD_QUERIES) {
            return BlockSnapshot.UNLOADED;
        }
        queryCount++;
        if (!view.isLoaded(wx, wy, wz)) {
            blockCache.put(key, BlockSnapshot.UNLOADED);
            return BlockSnapshot.UNLOADED;
        }
        BlockSnapshot snap = view.blockAtWorld(wx, wy, wz);
        if (snap == null) snap = BlockSnapshot.UNLOADED;
        blockCache.put(key, snap);
        return snap;
    }

    public boolean isEmptyLocal(double lx, double ly, double lz) {
        return blockAtLocal(lx, ly, lz).isEmptySpace();
    }

    public boolean isVisibleLocal(double lx, double ly, double lz) {
        if (raycastCount >= MAX_RAYCASTS) return true;
        double[] w = frame.localToWorld(lx, ly, lz);
        double distSq = sq(w[0] - frame.x()) + sq(w[1] - frame.y()) + sq(w[2] - frame.z());
        if (distSq > MAX_QUERY_DISTANCE * MAX_QUERY_DISTANCE || !view.isLoaded(w[0], w[1], w[2])) {
            return false;
        }
        raycastCount++;
        return view.isVisibleFromCamera(w[0], w[1], w[2]);
    }

    public List<double[]> findEmptySpacesLocal(double lx, double ly, double lz, double radius, int maxResults) {
        return findMatchingPositionsLocal(lx, ly, lz, radius, null, null, null, true, maxResults);
    }

    public List<double[]> findMatchingPositionsLocal(
            double lx,
            double ly,
            double lz,
            double radius,
            String blockId,
            String stateKey,
            String stateValue,
            boolean requireEmpty,
            int maxResults) {
        int r = Math.clamp((int) Math.round(Double.isFinite(radius) ? radius : 5.0), 1, MAX_SEARCH_RADIUS);
        int cap = Math.clamp(maxResults, 1, 24);
        double[] origin = frame.localToWorld(lx, ly, lz);
        int ox = (int) Math.floor(origin[0]);
        int oy = (int) Math.floor(origin[1]);
        int oz = (int) Math.floor(origin[2]);

        List<double[]> matches = new ArrayList<>();
        for (int dist = 0; dist <= r && matches.size() < cap && queryCount < MAX_WORLD_QUERIES; dist++) {
            for (int dy = -dist; dy <= dist && matches.size() < cap && queryCount < MAX_WORLD_QUERIES; dy++) {
                for (int dx = -dist; dx <= dist && matches.size() < cap && queryCount < MAX_WORLD_QUERIES; dx++) {
                    for (int dz = -dist; dz <= dist && matches.size() < cap && queryCount < MAX_WORLD_QUERIES; dz++) {
                        if (Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz))) != dist) continue;
                        double wx = ox + dx + 0.5;
                        double wy = oy + dy + 0.5;
                        double wz = oz + dz + 0.5;
                        BlockSnapshot snap = blockAtWorld(wx, wy, wz);
                        if (!snap.loaded()) continue;
                        if (requireEmpty && !snap.isEmptySpace()) continue;
                        if (blockId != null && !blockId.isBlank() && !snap.id().equals(blockId.strip())) continue;
                        if (stateKey != null && !stateKey.isBlank() && !snap.hasState(stateKey, stateValue)) continue;
                        matches.add(frame.worldToLocal(wx, wy, wz));
                    }
                }
            }
        }
        return matches;
    }

    public SurfaceHit findSurfaceLocal(double lx, double ly, double lz, String directionName, double maxDistance) {
        if (raycastCount >= MAX_RAYCASTS) return SurfaceHit.EMPTY;
        double maxDist = Math.clamp(Double.isFinite(maxDistance) ? maxDistance : 10.0, 0.5, 16.0);
        double[] origin = frame.localToWorld(lx, ly, lz);
        double[] dir = resolveWorldDirection(directionName);
        raycastCount++;
        SurfaceHit hit = view.raycastSurface(origin[0], origin[1], origin[2], dir[0], dir[1], dir[2], maxDist);
        return hit == null ? SurfaceHit.EMPTY : hit;
    }

    public double[] snapToBlockLocal(double lx, double ly, double lz) {
        double[] w = frame.localToWorld(lx, ly, lz);
        double sx = Math.floor(w[0]) + 0.5;
        double sy = Math.floor(w[1]) + 0.5;
        double sz = Math.floor(w[2]) + 0.5;
        return frame.worldToLocal(sx, sy, sz);
    }

    public double[] facePointRotation(double lx, double ly, double lz, double targetWx, double targetWy, double targetWz) {
        double[] w = frame.localToWorld(lx, ly, lz);
        double dx = targetWx - w[0];
        double dy = targetWy - w[1];
        double dz = targetWz - w[2];
        double[] localDir = frame.worldDirToLocal(dx, dy, dz);
        // The word matrix applies RY * RX to a front face on positive local Z.
        double horizontal = Math.hypot(localDir[0], localDir[2]);
        double yaw = horizontal < 1e-8 ? 0 : Math.toDegrees(Math.atan2(localDir[0], localDir[2]));
        double pitch = Math.toDegrees(Math.atan2(-localDir[1], horizontal));
        return new double[]{ pitch, yaw, 0.0 };
    }

    public static String environmentCacheKey(StudioWorldView view) {
        if (view == null || view == StudioWorldView.EMPTY) return "noworld";
        AnchorFrame f = view.anchorFrame();
        WorldEnvSnapshot env = view.environment();
        PlayerSnapshot p = view.player();
        int ax = (int) Math.floor(f.x());
        int ay = (int) Math.floor(f.y());
        int az = (int) Math.floor(f.z());
        int px = (int) Math.floor(p.x());
        int py = (int) Math.floor(p.y());
        int pz = (int) Math.floor(p.z());
        long tickBucket = env.worldTick() / 10L; // ~0.5s invalidation cadence, never per-frame scan
        return ax + "," + ay + "," + az + "|" + px + "," + py + "," + pz + "|"
                + env.light() + "|" + env.weather() + "|" + (env.isDay() ? "d" : "n") + "|" + tickBucket;
    }

    private double[] resolveWorldDirection(String directionName) {
        String norm = directionName == null ? "forward" : directionName.strip().toLowerCase(Locale.ROOT);
        CameraSnapshot cam = view.camera();
        return switch (norm) {
            case "camera", "view", "forward" -> {
                double len = Math.sqrt(cam.dirX() * cam.dirX() + cam.dirY() * cam.dirY() + cam.dirZ() * cam.dirZ());
                yield len > 1e-5
                        ? new double[]{ cam.dirX() / len, cam.dirY() / len, cam.dirZ() / len }
                        : new double[]{ -frame.normalX(), -frame.normalY(), -frame.normalZ() };
            }
            case "back", "backward" -> new double[]{ frame.normalX(), frame.normalY(), frame.normalZ() };
            case "left" -> new double[]{ -frame.rightX(), -frame.rightY(), -frame.rightZ() };
            case "right" -> new double[]{ frame.rightX(), frame.rightY(), frame.rightZ() };
            case "up" -> new double[]{ frame.upX(), frame.upY(), frame.upZ() };
            case "down" -> new double[]{ -frame.upX(), -frame.upY(), -frame.upZ() };
            default -> new double[]{ -frame.normalX(), -frame.normalY(), -frame.normalZ() };
        };
    }

    private static double sq(double v) {
        return v * v;
    }

    private static long packBlock(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFFL);
    }
}
