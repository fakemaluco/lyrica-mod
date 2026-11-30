package dev.relaylyrics.client.studio.animation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java easing & curve evaluator inspired by Adobe After Effects.
 * Supports standard Penner equations, configurable overshoot, Cubic Bezier,
 * and custom [time, value] control-point curves.
 */
public final class EasingCurves {
    private EasingCurves() { }

    public static final List<String> PRESET_NAMES = List.of(
            "linear",
            "easeIn", "easeOut", "easeInOut",
            "easeInCubic", "easeOutCubic", "easeInOutCubic",
            "easeInQuart", "easeOutQuart", "easeInOutQuart",
            "easeInQuint", "easeOutQuint", "easeInOutQuint",
            "easeInSine", "easeOutSine", "easeInOutSine",
            "easeInExpo", "easeOutExpo", "easeInOutExpo",
            "easeInBack", "easeOutBack", "easeInOutBack",
            "easeInElastic", "easeOutElastic", "easeInOutElastic",
            "easeInBounce", "easeOutBounce", "easeInOutBounce"
    );

    public enum Kind {
        NAMED,
        CUBIC_BEZIER,
        CUSTOM_POINTS
    }

    public record EasingSpec(
            Kind kind,
            String name,
            double x1,
            double y1,
            double x2,
            double y2,
            double overshoot,
            List<double[]> points) {

        public static final EasingSpec LINEAR = named("linear", 1.70158);
        public static final EasingSpec EASE_OUT_CUBIC = named("easeOutCubic", 1.70158);

        public static EasingSpec named(String name, double overshoot) {
            String norm = normalizeName(name);
            double ov = Double.isFinite(overshoot) ? Math.clamp(overshoot, 0.0, 10.0) : 1.70158;
            return new EasingSpec(Kind.NAMED, norm, 0, 0, 1, 1, ov, List.of());
        }

        public static EasingSpec cubicBezier(double x1, double y1, double x2, double y2) {
            double cx1 = Math.clamp(Double.isFinite(x1) ? x1 : 0.25, 0.0, 1.0);
            double cy1 = Math.clamp(Double.isFinite(y1) ? y1 : 0.1, -3.0, 4.0);
            double cx2 = Math.clamp(Double.isFinite(x2) ? x2 : 0.25, 0.0, 1.0);
            double cy2 = Math.clamp(Double.isFinite(y2) ? y2 : 1.0, -3.0, 4.0);
            return new EasingSpec(Kind.CUBIC_BEZIER, "bezier", cx1, cy1, cx2, cy2, 1.70158, List.of());
        }

        public static EasingSpec customPoints(List<double[]> rawPoints) {
            List<double[]> sorted = new ArrayList<>();
            if (rawPoints != null) {
                for (double[] pt : rawPoints) {
                    if (pt != null && pt.length >= 2 && Double.isFinite(pt[0]) && Double.isFinite(pt[1])) {
                        sorted.add(new double[]{ Math.clamp(pt[0], 0.0, 1.0), Math.clamp(pt[1], -3.0, 4.0) });
                    }
                }
            }
            sorted.sort(Comparator.comparingDouble(a -> a[0]));
            if (sorted.isEmpty()) return LINEAR;
            if (sorted.get(0)[0] > 0.0) sorted.add(0, new double[]{ 0.0, 0.0 });
            if (sorted.get(sorted.size() - 1)[0] < 1.0) sorted.add(new double[]{ 1.0, 1.0 });
            return new EasingSpec(Kind.CUSTOM_POINTS, "custom", 0, 0, 1, 1, 1.70158, List.copyOf(sorted));
        }

        public double sample(double t) {
            double x = Math.clamp(Double.isFinite(t) ? t : 0.0, 0.0, 1.0);
            return switch (kind) {
                case NAMED -> sampleNamed(name, x, overshoot);
                case CUBIC_BEZIER -> sampleCubicBezier(x1, y1, x2, y2, x);
                case CUSTOM_POINTS -> sampleCustomPoints(points, x);
            };
        }
    }

    public static String normalizeName(String raw) {
        if (raw == null || raw.isBlank()) return "linear";
        String cleaned = raw.strip().toLowerCase(Locale.ROOT).replace("_", "").replace("-", "").replace(" ", "");
        return switch (cleaned) {
            case "linear" -> "linear";
            case "easein", "easeinquad", "in" -> "easeIn";
            case "easeout", "easeoutquad", "out" -> "easeOut";
            case "easeinout", "easeinoutquad", "inout" -> "easeInOut";
            case "easeincubic", "cubic" -> "easeInCubic";
            case "easeoutcubic" -> "easeOutCubic";
            case "easeinoutcubic" -> "easeInOutCubic";
            case "easeinquart", "quart" -> "easeInQuart";
            case "easeoutquart" -> "easeOutQuart";
            case "easeinoutquart" -> "easeInOutQuart";
            case "easeinquint", "quint" -> "easeInQuint";
            case "easeoutquint" -> "easeOutQuint";
            case "easeinoutquint" -> "easeInOutQuint";
            case "easeinsine", "sine" -> "easeInSine";
            case "easeoutsine" -> "easeOutSine";
            case "easeinoutsine" -> "easeInOutSine";
            case "easeinexpo", "expo" -> "easeInExpo";
            case "easeoutexpo" -> "easeOutExpo";
            case "easeinoutexpo" -> "easeInOutExpo";
            case "easeinback", "back" -> "easeInBack";
            case "easeoutback" -> "easeOutBack";
            case "easeinoutback" -> "easeInOutBack";
            case "easeinelastic", "elastic" -> "easeInElastic";
            case "easeoutelastic" -> "easeOutElastic";
            case "easeinoutelastic" -> "easeInOutElastic";
            case "easeinbounce", "bounce" -> "easeInBounce";
            case "easeoutbounce" -> "easeOutBounce";
            case "easeinoutbounce" -> "easeInOutBounce";
            default -> "linear";
        };
    }

    public static double sampleNamed(String canonicalName, double t, double overshoot) {
        double x = Math.clamp(t, 0.0, 1.0);
        double s = Double.isFinite(overshoot) ? overshoot : 1.70158;
        return switch (canonicalName) {
            case "linear" -> x;
            case "easeIn" -> x * x;
            case "easeOut" -> 1.0 - (1.0 - x) * (1.0 - x);
            case "easeInOut" -> x < 0.5 ? 2.0 * x * x : 1.0 - Math.pow(-2.0 * x + 2.0, 2.0) / 2.0;

            case "easeInCubic" -> x * x * x;
            case "easeOutCubic" -> 1.0 - Math.pow(1.0 - x, 3.0);
            case "easeInOutCubic" -> x < 0.5 ? 4.0 * x * x * x : 1.0 - Math.pow(-2.0 * x + 2.0, 3.0) / 2.0;

            case "easeInQuart" -> x * x * x * x;
            case "easeOutQuart" -> 1.0 - Math.pow(1.0 - x, 4.0);
            case "easeInOutQuart" -> x < 0.5 ? 8.0 * Math.pow(x, 4.0) : 1.0 - Math.pow(-2.0 * x + 2.0, 4.0) / 2.0;

            case "easeInQuint" -> x * x * x * x * x;
            case "easeOutQuint" -> 1.0 - Math.pow(1.0 - x, 5.0);
            case "easeInOutQuint" -> x < 0.5 ? 16.0 * Math.pow(x, 5.0) : 1.0 - Math.pow(-2.0 * x + 2.0, 5.0) / 2.0;

            case "easeInSine" -> 1.0 - Math.cos((x * Math.PI) / 2.0);
            case "easeOutSine" -> Math.sin((x * Math.PI) / 2.0);
            case "easeInOutSine" -> -(Math.cos(Math.PI * x) - 1.0) / 2.0;

            case "easeInExpo" -> x == 0.0 ? 0.0 : Math.pow(2.0, 10.0 * x - 10.0);
            case "easeOutExpo" -> x == 1.0 ? 1.0 : 1.0 - Math.pow(2.0, -10.0 * x);
            case "easeInOutExpo" -> {
                if (x == 0.0) yield 0.0;
                if (x == 1.0) yield 1.0;
                yield x < 0.5
                        ? Math.pow(2.0, 20.0 * x - 10.0) / 2.0
                        : (2.0 - Math.pow(2.0, -20.0 * x + 10.0)) / 2.0;
            }

            case "easeInBack" -> (s + 1.0) * x * x * x - s * x * x;
            case "easeOutBack" -> {
                double xm1 = x - 1.0;
                yield 1.0 + (s + 1.0) * xm1 * xm1 * xm1 + s * xm1 * xm1;
            }
            case "easeInOutBack" -> {
                double c2 = s * 1.525;
                yield x < 0.5
                        ? (Math.pow(2.0 * x, 2.0) * ((c2 + 1.0) * 2.0 * x - c2)) / 2.0
                        : (Math.pow(2.0 * x - 2.0, 2.0) * ((c2 + 1.0) * (x * 2.0 - 2.0) + c2) + 2.0) / 2.0;
            }

            case "easeInElastic" -> {
                if (x == 0.0) yield 0.0;
                if (x == 1.0) yield 1.0;
                double c4 = (2.0 * Math.PI) / 3.0;
                yield -Math.pow(2.0, 10.0 * x - 10.0) * Math.sin((x * 10.0 - 10.75) * c4);
            }
            case "easeOutElastic" -> {
                if (x == 0.0) yield 0.0;
                if (x == 1.0) yield 1.0;
                double c4 = (2.0 * Math.PI) / 3.0;
                yield Math.pow(2.0, -10.0 * x) * Math.sin((x * 10.0 - 0.75) * c4) + 1.0;
            }
            case "easeInOutElastic" -> {
                if (x == 0.0) yield 0.0;
                if (x == 1.0) yield 1.0;
                double c5 = (2.0 * Math.PI) / 4.5;
                yield x < 0.5
                        ? -(Math.pow(2.0, 20.0 * x - 10.0) * Math.sin((20.0 * x - 11.125) * c5)) / 2.0
                        : (Math.pow(2.0, -20.0 * x + 10.0) * Math.sin((20.0 * x - 11.125) * c5)) / 2.0 + 1.0;
            }

            case "easeInBounce" -> 1.0 - easeOutBounce(1.0 - x);
            case "easeOutBounce" -> easeOutBounce(x);
            case "easeInOutBounce" -> x < 0.5
                    ? (1.0 - easeOutBounce(1.0 - 2.0 * x)) / 2.0
                    : (1.0 + easeOutBounce(2.0 * x - 1.0)) / 2.0;

            default -> x;
        };
    }

    private static double easeOutBounce(double x) {
        double n1 = 7.5625;
        double d1 = 2.75;
        if (x < 1.0 / d1) {
            return n1 * x * x;
        } else if (x < 2.0 / d1) {
            double t = x - 1.5 / d1;
            return n1 * t * t + 0.75;
        } else if (x < 2.5 / d1) {
            double t = x - 2.25 / d1;
            return n1 * t * t + 0.9375;
        } else {
            double t = x - 2.625 / d1;
            return n1 * t * t + 0.984375;
        }
    }

    public static double sampleCubicBezier(double x1, double y1, double x2, double y2, double x) {
        if (x <= 0.0) return 0.0;
        if (x >= 1.0) return 1.0;
        if (Math.abs(x1 - y1) < 1e-6 && Math.abs(x2 - y2) < 1e-6) return x;

        // Solve Bx(u) = x using Newton-Raphson with bisection fallback.
        double lo = 0.0, hi = 1.0, u = x;
        for (int i = 0; i < 8; i++) {
            double bx = bezierCoord(u, x1, x2) - x;
            if (Math.abs(bx) < 1e-6) break;
            if (bx < 0) lo = u; else hi = u;
            double deriv = bezierDeriv(u, x1, x2);
            if (Math.abs(deriv) > 1e-6) {
                double next = u - bx / deriv;
                u = (next > lo && next < hi) ? next : 0.5 * (lo + hi);
            } else {
                u = 0.5 * (lo + hi);
            }
        }
        return bezierCoord(u, y1, y2);
    }

    private static double bezierCoord(double u, double p1, double p2) {
        double inv = 1.0 - u;
        return 3.0 * inv * inv * u * p1 + 3.0 * inv * u * u * p2 + u * u * u;
    }

    private static double bezierDeriv(double u, double p1, double p2) {
        double inv = 1.0 - u;
        return 3.0 * inv * inv * p1 + 6.0 * inv * u * (p2 - p1) + 3.0 * u * u * (1.0 - p2);
    }

    private static double sampleCustomPoints(List<double[]> points, double x) {
        if (points == null || points.isEmpty()) return x;
        if (x <= points.get(0)[0]) return points.get(0)[1];
        for (int i = 1; i < points.size(); i++) {
            double[] prev = points.get(i - 1);
            double[] curr = points.get(i);
            if (x <= curr[0]) {
                double span = curr[0] - prev[0];
                if (span <= 1e-9) return curr[1];
                double localT = (x - prev[0]) / span;
                return prev[1] + (curr[1] - prev[1]) * localT;
            }
        }
        return points.get(points.size() - 1)[1];
    }
}
