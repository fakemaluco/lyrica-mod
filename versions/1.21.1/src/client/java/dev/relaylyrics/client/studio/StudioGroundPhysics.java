package dev.relaylyrics.client.studio;

import java.util.Locale;

/** Deterministic, song-clock-driven landing motion. No entity simulation or frame accumulation. */
public final class StudioGroundPhysics {
    private StudioGroundPhysics() { }
    public enum Unit {
        CHARACTER, WORD, CHUNK, PHRASE;
        public static Unit parse(String value) {
            return switch (value.strip().toLowerCase(Locale.ROOT)) {
                case "character", "char", "letter" -> CHARACTER;
                case "word" -> WORD;
                case "chunk", "group" -> CHUNK;
                case "phrase", "line" -> PHRASE;
                default -> null;
            };
        }
    }
    public record Settings(Boolean enabled, Unit unit, Double height, Double bounce, Double squash,
                           Double gravity, Double duration, Boolean shadow,
                           Boolean terrain, Boolean particles, Boolean wave) {
        public Settings(Boolean enabled, Unit unit, Double height, Double bounce, Double squash,
                        Double gravity, Double duration, Boolean shadow) {
            this(enabled,unit,height,bounce,squash,gravity,duration,shadow,null,null,null);
        }
        public static final Settings EMPTY = new Settings(null,null,null,null,null,null,null,null);
        public boolean active() { return Boolean.TRUE.equals(enabled); }
        public Unit effectiveUnit() { return unit == null ? Unit.WORD : unit; }
        public boolean contactShadow() { return Boolean.TRUE.equals(shadow); }
        public boolean followTerrain() { return !Boolean.FALSE.equals(terrain); }
        public boolean impactParticles() { return Boolean.TRUE.equals(particles); }
        public boolean impactWave() { return Boolean.TRUE.equals(wave); }
        public double effectiveHeight() { return value(height,2); }
        public Settings merge(Settings next) {
            if (next == null) return this;
            return new Settings(next.enabled != null ? next.enabled : enabled, next.unit != null ? next.unit : unit,
                    next.height != null ? next.height : height, next.bounce != null ? next.bounce : bounce,
                    next.squash != null ? next.squash : squash, next.gravity != null ? next.gravity : gravity,
                    next.duration != null ? next.duration : duration, next.shadow != null ? next.shadow : shadow,
                    next.terrain != null ? next.terrain : terrain, next.particles != null ? next.particles : particles,
                    next.wave != null ? next.wave : wave);
        }
        public Settings sanitize() {
            return new Settings(enabled, unit, bound(height,0,8), bound(bounce,0,.6), bound(squash,0,.35),
                    bound(gravity,.25,4), bound(duration,.06,1.5), shadow, terrain, particles, wave);
        }
    }
    private static Double bound(Double value,double low,double high) {
        return value == null || !Double.isFinite(value) ? null : Math.clamp(value,low,high);
    }
    private static double value(Double v,double fallback) { return v == null ? fallback : v; }
    /** Maximum sampled support in the interval, never interpolate below a step. */
    public static double supportHeight(double[] columns, double left, double right) {
        if (columns == null || columns.length != 3) return Double.NaN;
        if (!Double.isFinite(left) || !Double.isFinite(right)) return Double.NaN;
        double lo=Math.clamp(Math.min(left,right),-1,1), hi=Math.clamp(Math.max(left,right),-1,1);
        double result=Double.NEGATIVE_INFINITY;
        for (int i=0;i<3;i++) {
            double a=-1+i*(2.0/3), b=a+2.0/3;
            if (hi>=a && lo<=b) result=Math.max(result,columns[i]);
        }
        return result;
    }
    public static double handoff(double elapsedMs) {
        double t=Math.clamp(elapsedMs/420.0,0,1);
        return t*t*(3-2*t);
    }
    /** Cache key for a page's musical unit; characters deliberately remain independent. */
    public static int sampleKey(Unit unit,int word,int character) {
        return switch (unit) {
            case CHARACTER -> character;
            case WORD -> word;
            case CHUNK, PHRASE -> 0;
        };
    }
    public record Sample(double lift,double scaleX,double scaleY,double impact) {
        public static final Sample REST = new Sample(0,1,1,0);
    }
    /** Fit the complete fall and rebound into the available musical interval. */
    public static Sample sample(Settings settings,long now,long start,long end) {
        if (settings == null || !settings.active()) return Sample.REST;
        double height = value(settings.height, 2.0);
        double bounce = value(settings.bounce,.16), squash = value(settings.squash,.10);
        double gravity = value(settings.gravity,1.0);
        double available = Math.max(1,end-start);
        double duration = Math.min(available, value(settings.duration,.58) * 1000 / Math.sqrt(gravity));
        double p = (now-start)/duration;
        if (p >= 1 || height <= 0) return Sample.REST;
        if (p <= 0) return new Sample(height,1,1,0);
        double landing = .66;
        if (p < landing) {
            double t = p / landing;
            return new Sample(height*(1-t*t),1,1,0);
        }
        double t = (p-landing)/(1-landing);
        // One damped rebound; never penetrate the final plane.
        double lift = height*bounce*4*t*(1-t)*(1-t);
        double compression = squash*Math.pow(1-t,3);
        return new Sample(lift,1+compression*.5,1-compression,Math.pow(1-t,3));
    }
}
