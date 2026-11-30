package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.music.WorldLyricsLayout.ReadingFit;
import java.util.Locale;

/** Pure policy shared by all world renderers. */
public final class StudioWorldPlacement {
    private StudioWorldPlacement() { }
    public enum Grouping {
        ADAPTIVE, WORD, SHORT, MEDIUM, FULL;
        public static Grouping parse(String value) {
            return switch (value.toLowerCase(Locale.ROOT)) {
                case "adaptive", "auto" -> ADAPTIVE;
                case "word", "words", "word_by_word" -> WORD;
                case "short", "short_chunks" -> SHORT;
                case "medium", "long_chunks" -> MEDIUM;
                case "full", "phrase", "whole_line" -> FULL;
                default -> null;
            };
        }
        public ReadingFit fit(double distance, ReadingFit previous, ReadingFit room, int words, long durationMs) {
            return switch (this) {
                case WORD -> ReadingFit.WORD;
                case SHORT -> ReadingFit.SHORT;
                case MEDIUM -> ReadingFit.MEDIUM;
                case FULL -> ReadingFit.FULL;
                case ADAPTIVE -> {
                    var available = ReadingFit.atDistance(distance, previous).limitTo(room);
                    double msPerWord = Math.max(0, durationMs) / (double) Math.max(1, words);
                    var musical = words <= 6 || msPerWord < 240 ? ReadingFit.FULL
                            : words > 9 && msPerWord > 650 ? ReadingFit.SHORT : ReadingFit.MEDIUM;
                    yield available.limitTo(musical);
                }
            };
        }
    }
    public enum Ground {
        STANDING, FLAT, GROUND_SKY, FLAT_SKY;
        public static Ground parse(String value) {
            return switch (value.toLowerCase(Locale.ROOT)) {
                case "ground", "ground_standing" -> STANDING;
                case "ground_flat", "ground_floating" -> FLAT;
                case "ground_sky" -> GROUND_SKY;
                case "ground_flat_sky" -> FLAT_SKY;
                default -> null;
            };
        }
        public boolean switchesToSky() { return this == GROUND_SKY || this == FLAT_SKY; }
        public boolean flat() { return this == FLAT || this == FLAT_SKY; }
    }
    public static final class FlightLatch {
        private boolean initialized, flying, candidate;
        private long since;
        public boolean update(boolean explicitFlight, long nanos) {
            if (!initialized || nanos < since) {
                initialized = true; flying = candidate = explicitFlight; since = nanos;
            }
            if (candidate != explicitFlight) { candidate = explicitFlight; since = nanos; }
            if (candidate != flying && nanos - since >= (candidate ? 180_000_000L : 350_000_000L))
                flying = candidate;
            return flying;
        }
        public void reset() { initialized = false; flying = candidate = false; since = 0; }
    }
    public static double groundTilt(Ground ground, Double requested) {
        return requested == null || !Double.isFinite(requested) ? (ground.flat() ? 90 : 0)
                : Math.clamp(requested, 0, 90);
    }
    /** Vertical half-extent and horizontal footprint of the tilted panel. */
    public record GroundGeometry(double normalY, double normalHorizontal, double verticalHalf,
                                 double footprintHalf, double clearance) { }
    public static GroundGeometry geometry(double degrees, double height, double depth, double margin, double offset) {
        double angle = Math.toRadians(Math.clamp(degrees, 0, 90));
        double vertical = Math.cos(angle), horizontal = Math.sin(angle);
        double halfHeight = height * .5 + margin;
        double halfDepth = Math.max(.025, depth * .5);
        return new GroundGeometry(horizontal, vertical, halfHeight * vertical + halfDepth * horizontal,
                halfHeight * horizontal + halfDepth * vertical, Math.max(.04, offset));
    }
    /** Prefer level surfaces, but tolerate a step without bending or sinking the panel. */
    public static boolean validRelief(double low, double high, double degrees) {
        return Double.isFinite(low) && Double.isFinite(high) && high >= low
                && high - low <= (degrees >= 70 ? .55 : 1.05);
    }
    public static double fovScale(double degrees) {
        if (!Double.isFinite(degrees)) return 1;
        return Math.clamp(Math.tan(Math.toRadians(Math.clamp(degrees, 30, 130) * .5))
                / Math.tan(Math.toRadians(35)), .65, 1.6);
    }
}
