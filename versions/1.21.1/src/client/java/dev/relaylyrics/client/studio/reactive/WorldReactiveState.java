package dev.relaylyrics.client.studio.reactive;

import java.util.List;

/**
 * Smoothed per-frame world & screen reactive state.
 * Always resets to neutral vanilla defaults when inactive or on disconnect.
 */
public final class WorldReactiveState {
    public boolean active;
    public boolean postPassActive;
    public int skyColor;
    public double skyMix;
    public double skyPulse;
    public int fogColor;
    public double fogMix;
    public double fogDensity;
    public double fogDistance;
    public double fovPulse;
    public double bloom;
    public double vignette;
    public double chromatic;
    public double saturation = 1.0;
    public double contrast = 1.0;
    public double exposure = 1.0;
    public int tintColor = 0xFFFFFF;
    public double tintMix;
    public double distortion;
    public double cameraSway;
    public int highlightColor;
    public double highlightGlow;
    public double highlightTolerance = 0.14;
    public List<String> highlightBlocks = List.of();
    public int lightWaveColor = 0xFFFFFF;
    public double lightWaveIntensity;
    public double lightWaveRadius = 24.0;
    public double lightWaveProgress;
    public double lightWaveSpeed = 1.0;
    public String ambientParticle = "";
    public double ambientRate;
    public double ambientSpeed = 0.4;
    public double ambientRadius = 14.0;
    public boolean ambientOnlyOnBeat;

    public void reset() {
        active = false;
        postPassActive = false;
        skyColor = 0;
        skyMix = 0.0;
        skyPulse = 0.0;
        fogColor = 0;
        fogMix = 0.0;
        fogDensity = 0.0;
        fogDistance = 0.0;
        fovPulse = 0.0;
        bloom = 0.0;
        vignette = 0.0;
        chromatic = 0.0;
        saturation = 1.0;
        contrast = 1.0;
        exposure = 1.0;
        tintColor = 0xFFFFFF;
        tintMix = 0.0;
        distortion = 0.0;
        cameraSway = 0.0;
        highlightColor = 0;
        highlightGlow = 0.0;
        highlightTolerance = 0.14;
        highlightBlocks = List.of();
        lightWaveColor = 0xFFFFFF;
        lightWaveIntensity = 0.0;
        lightWaveRadius = 24.0;
        lightWaveProgress = 0.0;
        lightWaveSpeed = 1.0;
        ambientParticle = "";
        ambientRate = 0.0;
        ambientSpeed = 0.4;
        ambientRadius = 14.0;
        ambientOnlyOnBeat = false;
    }
}
