package dev.relaylyrics.client.studio.script;

import dev.relaylyrics.client.studio.composition.WordBounds;
import dev.relaylyrics.client.studio.world.StudioWorldModels;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Immutable runtime value representation for LyricaScript.
 */
public sealed interface ScriptValue permits
        ScriptValue.Num,
        ScriptValue.Str,
        ScriptValue.Bool,
        ScriptValue.ListVal,
        ScriptValue.Vec3Val,
        ScriptValue.WordRefVal,
        ScriptValue.BoundsVal,
        ScriptValue.BlockVal,
        ScriptValue.SurfaceVal,
        ScriptValue.SyncNodeVal,
        ScriptValue.NoneVal {

    record Num(double value) implements ScriptValue {
        public Num {
            if (!Double.isFinite(value)) value = 0.0;
        }
    }

    record Str(String value) implements ScriptValue {
        public Str {
            value = value == null ? "" : value;
        }
    }

    record Bool(boolean value) implements ScriptValue {
        public static final Bool TRUE = new Bool(true);
        public static final Bool FALSE = new Bool(false);

        public static Bool of(boolean value) {
            return value ? TRUE : FALSE;
        }
    }

    record ListVal(List<ScriptValue> elements) implements ScriptValue {
        public ListVal {
            elements = elements == null ? List.of() : List.copyOf(elements);
        }
    }

    record Vec3Val(double x, double y, double z) implements ScriptValue {
        public Vec3Val {
            x = Double.isFinite(x) ? x : 0.0;
            y = Double.isFinite(y) ? y : 0.0;
            z = Double.isFinite(z) ? z : 0.0;
        }
    }

    record WordRefVal(int wordIndex) implements ScriptValue {
        public static final WordRefVal EMPTY = new WordRefVal(-1);

        public boolean exists() {
            return wordIndex >= 0;
        }
    }

    record BoundsVal(WordBounds bounds) implements ScriptValue {
        public BoundsVal {
            bounds = bounds == null ? WordBounds.EMPTY : bounds;
        }
    }

    record BlockVal(StudioWorldModels.BlockSnapshot block) implements ScriptValue {
        public BlockVal {
            block = block == null ? StudioWorldModels.BlockSnapshot.UNLOADED : block;
        }
    }

    record SurfaceVal(StudioWorldModels.SurfaceHit hit, double localX, double localY, double localZ) implements ScriptValue {
        public SurfaceVal {
            hit = hit == null ? StudioWorldModels.SurfaceHit.EMPTY : hit;
        }
    }

    record SyncNodeVal(
            String kind,
            int wordIndex,
            int nodeIndex,
            String text,
            long startMillis,
            long endMillis,
            boolean realTiming) implements ScriptValue {
        public SyncNodeVal {
            kind = kind == null ? "character" : kind;
            text = text == null ? "" : text;
        }
    }

    final class NoneVal implements ScriptValue {
        public static final NoneVal NONE = new NoneVal();
        private NoneVal() { }

        @Override
        public String toString() {
            return "none";
        }
    }

    Map<String, Integer> NAMED_COLORS = Map.ofEntries(
            Map.entry("white", 0xFFFFFF),
            Map.entry("black", 0x000000),
            Map.entry("red", 0xEF4444),
            Map.entry("green", 0x22C55E),
            Map.entry("blue", 0x3B82F6),
            Map.entry("yellow", 0xEAB308),
            Map.entry("cyan", 0x06B6D4),
            Map.entry("magenta", 0xEC4899),
            Map.entry("pink", 0xF472B6),
            Map.entry("purple", 0xA855F7),
            Map.entry("violet", 0x8B5CF6),
            Map.entry("lavender", 0xC4B5FD),
            Map.entry("orange", 0xF97316),
            Map.entry("gold", 0xFACC15),
            Map.entry("gray", 0x9CA3AF),
            Map.entry("grey", 0x9CA3AF)
    );

    default boolean isTruthy() {
        return switch (this) {
            case Bool b -> b.value();
            case Num n -> n.value() != 0.0;
            case Str s -> !s.value().isEmpty();
            case ListVal l -> !l.elements().isEmpty();
            case Vec3Val v -> v.x() != 0.0 || v.y() != 0.0 || v.z() != 0.0;
            case WordRefVal w -> w.exists();
            case BoundsVal b -> b.bounds().width() > 0 || b.bounds().height() > 0;
            case BlockVal b -> b.block().loaded() && !b.block().air();
            case SurfaceVal s -> s.hit().exists();
            case SyncNodeVal sn -> !sn.text().isEmpty();
            case NoneVal ignored -> false;
        };
    }

    default double asNumber(int line, int col) {
        return switch (this) {
            case Num n -> n.value();
            case Bool b -> b.value() ? 1.0 : 0.0;
            default -> throw new LyricaScriptException(
                    LyricaScriptException.Kind.RUNTIME, line, col,
                    "Esperado número, encontrado " + typeName());
        };
    }

    default String asString() {
        return switch (this) {
            case Str s -> s.value();
            case Bool b -> b.value() ? "true" : "false";
            case NoneVal ignored -> "none";
            case Num n -> {
                double v = n.value();
                if (v == Math.rint(v) && Math.abs(v) < 1e12) {
                    yield Long.toString((long) v);
                }
                yield Double.toString(v);
            }
            case ListVal l -> {
                StringBuilder sb = new StringBuilder("[");
                for (int i = 0; i < l.elements().size(); i++) {
                    if (i > 0) sb.append(", ");
                    sb.append(l.elements().get(i).asString());
                }
                yield sb.append(']').toString();
            }
            case Vec3Val v -> "(" + formatNum(v.x()) + ", " + formatNum(v.y()) + ", " + formatNum(v.z()) + ")";
            case WordRefVal w -> w.exists() ? "word#" + w.wordIndex() : "none";
            case BoundsVal b -> "bounds(" + formatNum(b.bounds().width()) + "x" + formatNum(b.bounds().height()) + ")";
            case BlockVal b -> b.block().stateString();
            case SurfaceVal s -> s.hit().exists() ? "surface(" + s.hit().face() + ")" : "surface(none)";
            case SyncNodeVal sn -> sn.text();
        };
    }

    private static String formatNum(double v) {
        return v == Math.rint(v) && Math.abs(v) < 1e12 ? Long.toString((long) v) : Double.toString(v);
    }

    default String typeName() {
        return switch (this) {
            case Num ignored -> "number";
            case Str ignored -> "string";
            case Bool ignored -> "boolean";
            case ListVal ignored -> "list";
            case Vec3Val ignored -> "vec3";
            case WordRefVal ignored -> "word";
            case BoundsVal ignored -> "bounds";
            case BlockVal ignored -> "block";
            case SurfaceVal ignored -> "surface";
            case SyncNodeVal sn -> sn.kind();
            case NoneVal ignored -> "none";
        };
    }

    static boolean equalsValue(ScriptValue a, ScriptValue b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        if (a instanceof Num na && b instanceof Num nb) {
            return Double.compare(na.value(), nb.value()) == 0 || na.value() == nb.value();
        }
        if (a instanceof Bool ba && b instanceof Bool bb) {
            return ba.value() == bb.value();
        }
        if (a instanceof Str sa && b instanceof Str sb) {
            return sa.value().equals(sb.value());
        }
        if (a instanceof Vec3Val va && b instanceof Vec3Val vb) {
            return va.x() == vb.x() && va.y() == vb.y() && va.z() == vb.z();
        }
        if (a instanceof WordRefVal wa && b instanceof WordRefVal wb) {
            return wa.wordIndex() == wb.wordIndex();
        }
        if (a instanceof BoundsVal ba && b instanceof BoundsVal bb) {
            return ba.bounds().equals(bb.bounds());
        }
        if (a instanceof BlockVal ba && b instanceof BlockVal bb) {
            return ba.block().equals(bb.block());
        }
        if (a instanceof SurfaceVal sa && b instanceof SurfaceVal sb) {
            return sa.hit().equals(sb.hit());
        }
        if (a instanceof ListVal la && b instanceof ListVal lb) {
            if (la.elements().size() != lb.elements().size()) return false;
            for (int i = 0; i < la.elements().size(); i++) {
                if (!equalsValue(la.elements().get(i), lb.elements().get(i))) return false;
            }
            return true;
        }
        return a instanceof NoneVal && b instanceof NoneVal;
    }

    static int parseColor(ScriptValue value, int line, int col) {
        if (value instanceof Num n) {
            return ((int) Math.round(n.value())) & 0xFFFFFF;
        }
        if (value instanceof Str s) {
            String raw = s.value().strip().toLowerCase(Locale.ROOT);
            Integer named = NAMED_COLORS.get(raw);
            if (named != null) return named;
            String hex = raw.startsWith("#") ? raw.substring(1)
                    : raw.startsWith("0x") ? raw.substring(2) : raw;
            if (hex.matches("[0-9a-f]{6}")) {
                return Integer.parseInt(hex, 16);
            }
            if (hex.matches("[0-9a-f]{8}")) {
                return (int) (Long.parseLong(hex, 16) & 0xFFFFFFL);
            }
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.RUNTIME, line, col,
                    "Cor inválida: '" + s.value() + "' (use #RRGGBB ou nome válido)");
        }
        throw new LyricaScriptException(
                LyricaScriptException.Kind.RUNTIME, line, col,
                "Cor inválida do tipo " + value.typeName());
    }
}
