package dev.relaylyrics.client.compat;

import dev.relaylyrics.client.ClientPreferences;
import dev.relaylyrics.client.CompatibilityManager;
import dev.relaylyrics.client.RelayLyricsClient;
import dev.relaylyrics.client.rhythm.MusicRhythm;
import dev.relaylyrics.client.rhythm.MusicRhythm.Pulse;

import java.lang.reflect.Method;

/** Lets Ji choose and render its shots while Lyrica supplies the musical cut points. */
public final class JiAfkRhythm {
    private static final Cuts CUTS = new Cuts();
    private static JiCamera camera;
    private static boolean suppressNative;
    private static boolean applyingCut;

    private JiAfkRhythm() { }

    public static boolean active() {
        return !RelayLyricsClient.disabledByRelay() && RelayLyricsClient.preferences().isJiAfkSettings()
                && CompatibilityManager.jiAfkCinematicActive() && bindings().normalCinematic();
    }

    public static boolean hideLetterbox() {
        return active() && !RelayLyricsClient.preferences().isJiAfkLetterbox();
    }

    public static boolean usesCenteredLyrics() {
        return active() && RelayLyricsClient.preferences().isJiAfkCenteredLyrics()
                && !dev.relaylyrics.client.studio.LyricaStudioRuntime.hasWebPreset();
    }

    public static boolean overrideShotTimer() {
        return suppressNative && !applyingCut && active();
    }

    public static String status() {
        if (!CompatibilityManager.jiAfkInstalled()) return "@lyrica.ji_afk.missing";
        if (bindings().advance == null) return "@lyrica.ji_afk.camera_unavailable";
        return active() ? "@lyrica.ji_afk.active" : "@lyrica.ji_afk.waiting";
    }

    public static void tick(boolean inWorld, long now) {
        var preferences = RelayLyricsClient.preferences();
        if (!inWorld || !preferences.isJiAfkBeatCuts() || !active() || bindings().advance == null) {
            suppressNative = false;
            CUTS.reset();
            return;
        }
        var pulse = MusicRhythm.pulse(now, preferences.getJiAfkBeatsPerBar());
        suppressNative = pulse != null;
        if (!CUTS.crossed(pulse, preferences.getJiAfkBarsPerCut())) return;
        applyingCut = true;
        try {
            camera.advance.invoke(null);
        } catch (ReflectiveOperationException | LinkageError failure) {
            camera = new JiCamera(null, camera.sleep, camera.fishing);
            suppressNative = false;
            CUTS.reset();
        } finally {
            applyingCut = false;
        }
    }

    public static Look look(ClientPreferences preferences, long now) {
        if (!preferences.isJiAfkBeatTint()) return new Look(0, 0xFFF5F5F5);
        return look(MusicRhythm.pulse(now, preferences.getJiAfkBeatsPerBar()), preferences.getJiAfkTintOpacity());
    }

    static Look look(Pulse pulse, int opacity) {
        if (pulse == null || pulse.period() <= 0) return new Look(0, 0xFFF5F5F5);
        // At high tempos alternate the tint on groups of beats to keep the visual change gentle.
        long group = Math.max(1, Math.ceilDiv(333_333_334L, pulse.period()));
        long elapsed = (pulse.beat() % group) * pulse.period() + pulse.sinceBeat();
        double attack = Math.clamp(elapsed / 45_000_000.0, 0, 1);
        double decay = Math.exp(-elapsed / 155_000_000.0);
        int alpha = (int) Math.round(255 * Math.clamp(opacity, 0, 30) / 100.0 * attack * (.35 + .65 * decay));
        boolean light = (pulse.beat() / group & 1) == 0 && opacity > 0;
        return new Look((alpha << 24) | (light ? 0xFFFFFF : 0), light ? 0xCD101010 : 0xFFFFFFFF);
    }

    public record Look(int tint, int text) { }

    static final class Cuts {
        private long generation = Long.MIN_VALUE;
        private long lastGroup = -1;
        private int interval;

        boolean crossed(Pulse pulse, int bars) {
            if (pulse == null) return false;
            int safeBars = Math.max(1, bars);
            long group = pulse.bar() / safeBars;
            if (generation != pulse.generation() || safeBars != interval || group < lastGroup) {
                generation = pulse.generation();
                interval = safeBars;
                lastGroup = group;
                return false;
            }
            if (group > lastGroup) {
                lastGroup = group;
                return true;
            }
            return false;
        }

        void reset() { generation = Long.MIN_VALUE; }
    }

    private static JiCamera bindings() {
        if (camera == null) camera = JiCamera.discover();
        return camera;
    }

    private record JiCamera(Method advance, Method sleep, Method fishing) {
        static JiCamera discover() {
            if (CompatibilityManager.jiAfkInstalled()) try {
                var type = Class.forName("com.ji.afkcinematic.cinematic.CinematicManager");
                Method advance = type.getDeclaredMethod("advanceShot");
                return new JiCamera(advance.trySetAccessible() ? advance : null,
                        optionalMethod(type, "isSleepCinematic"),
                        optionalMethod(type, "isFishingCinematic"));
            } catch (ReflectiveOperationException | LinkageError ignored) { }
            return new JiCamera(null, null, null);
        }

        private static Method optionalMethod(Class<?> type, String name) {
            try { return type.getMethod(name); }
            catch (NoSuchMethodException | SecurityException ignored) { }
            try {
                Method method = type.getDeclaredMethod(name);
                return method.trySetAccessible() ? method : null;
            } catch (NoSuchMethodException | SecurityException ignored) { return null; }
        }

        boolean normalCinematic() {
            if (advance == null) return false;
            try {
                boolean isSleeping = sleep != null && Boolean.TRUE.equals(sleep.invoke(null));
                boolean isFishing = fishing != null && Boolean.TRUE.equals(fishing.invoke(null));
                return !isSleeping && !isFishing;
            } catch (ReflectiveOperationException | LinkageError ignored) { return false; }
        }
    }
}
