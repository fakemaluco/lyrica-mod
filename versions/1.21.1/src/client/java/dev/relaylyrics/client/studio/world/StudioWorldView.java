package dev.relaylyrics.client.studio.world;

import dev.relaylyrics.client.studio.world.StudioWorldModels.*;

/**
 * Read-only client-side world query interface used by Lyrica Studio.
 */
public interface StudioWorldView {
    StudioWorldView EMPTY = new StudioWorldView() {
        @Override public AnchorFrame anchorFrame() { return AnchorFrame.IDENTITY; }
        @Override public WorldEnvSnapshot environment() { return WorldEnvSnapshot.EMPTY; }
        @Override public PlayerSnapshot player() { return PlayerSnapshot.EMPTY; }
        @Override public CameraSnapshot camera() { return CameraSnapshot.EMPTY; }
        @Override public boolean isLoaded(double wx, double wy, double wz) { return false; }
        @Override public BlockSnapshot blockAtWorld(double wx, double wy, double wz) { return BlockSnapshot.UNLOADED; }
        @Override public boolean isVisibleFromCamera(double wx, double wy, double wz) { return true; }
        @Override public SurfaceHit raycastSurface(double ox, double oy, double oz, double dx, double dy, double dz, double maxDist) {
            return SurfaceHit.EMPTY;
        }
    };

    record VerticalInk(double height, double centerY) { }

    /** Glyph footprint in the render adapter's line-height units. */
    default VerticalInk verticalInk(String text, dev.relaylyrics.client.studio.StudioOverrides.PieceOverride style) {
        return null;
    }

    AnchorFrame anchorFrame();
    WorldEnvSnapshot environment();
    PlayerSnapshot player();
    default double[] playerEye() {
        var p = player();
        return new double[]{p.x(), p.y() + 1.62, p.z()};
    }
    CameraSnapshot camera();
    boolean isLoaded(double wx, double wy, double wz);
    BlockSnapshot blockAtWorld(double wx, double wy, double wz);
    boolean isVisibleFromCamera(double wx, double wy, double wz);
    SurfaceHit raycastSurface(double ox, double oy, double oz, double dx, double dy, double dz, double maxDist);
}
