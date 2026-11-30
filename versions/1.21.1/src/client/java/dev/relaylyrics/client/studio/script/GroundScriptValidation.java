package dev.relaylyrics.client.studio.script;

import dev.relaylyrics.client.studio.StudioWorldPlacement;
import dev.relaylyrics.client.studio.StudioGroundPhysics;
import java.util.Set;

/** Shared compile-time checks for literals and runtime checks for computed values. */
final class GroundScriptValidation {
    private GroundScriptValidation() { }
    private static final Set<String> NUMERIC=Set.of("ground_tilt","ground_offset","fall_height","fall_duration","gravity","impact_bounce","impact_squash");
    private static final Set<String> FLAGS=Set.of("ground_physics","ground_terrain","impact_shadow","impact_particles","impact_wave");
    private static final Set<String> WORLD_REACTIVE_PREFIXES = Set.of(
            "sky.", "fog.", "screen.", "camera.", "ambient.", "light.", "light_wave.", "highlight.");
    static boolean readOnly(String target,String property) {
        if ("world".equals(target)) {
            if ("enabled".equals(property) || "smooth".equals(property)) return false;
            for (String p : WORLD_REACTIVE_PREFIXES) if (property.startsWith(p)) return false;
            return true;
        }
        return Set.of("player","camera").contains(target)
                || (Set.of("line","phrase").contains(target) && (property.startsWith("ground_") || Set.of("player_flying","player_on_ground","sky_mode","ground_transitioning").contains(property)))
                || ("word".equals(target) && Set.of("landing_lift","landing_impact","landing_squash").contains(property));
    }
    static void validate(String property,ScriptValue value,int line,int col,LyricaScriptException.Kind kind) {
        String error=null;
        if(NUMERIC.contains(property) && (!(value instanceof ScriptValue.Num n) || !Double.isFinite(n.value())))
            error="esperado número finito";
        else if(FLAGS.contains(property) && !(value instanceof ScriptValue.Bool)) error="esperado true ou false";
        else if(property.equals("grouping") && (!(value instanceof ScriptValue.Str t) || StudioWorldPlacement.Grouping.parse(t.value().strip())==null))
            error="use adaptive, word, short, medium ou full";
        else if(property.equals("fall_unit") && (!(value instanceof ScriptValue.Str t) || StudioGroundPhysics.Unit.parse(t.value())==null))
            error="use character, word, chunk ou phrase";
        else if(property.equals("ground_orientation") && (!(value instanceof ScriptValue.Str t) || !Set.of("vertical","standing","horizontal","flat").contains(t.value().strip().toLowerCase(java.util.Locale.ROOT))))
            error="use vertical ou horizontal";
        else if(property.equals("position") && value instanceof ScriptValue.Str t && t.value().strip().toLowerCase(java.util.Locale.ROOT).startsWith("ground") && StudioWorldPlacement.Ground.parse(t.value().strip())==null)
            error="use ground, ground_flat, ground_sky ou ground_flat_sky";
        if(error!=null) throw new LyricaScriptException(kind,line,col,"scene."+property+": "+error);
    }
}
