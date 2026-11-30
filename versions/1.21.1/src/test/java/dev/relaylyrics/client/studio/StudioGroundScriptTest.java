package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.studio.script.LyricaScriptParser;
import dev.relaylyrics.client.studio.script.LyricaScriptInterpreter;
import dev.relaylyrics.client.studio.script.LyricaScriptException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StudioGroundScriptTest {
    private StudioContext.LineContext line(boolean flying,long now) {
        var settings=new StudioGroundPhysics.Settings(true,StudioGroundPhysics.Unit.WORD,3.0,.2,.15,1.0,.6,false);
        var ground=new StudioContext.GroundContext(true,!flying,flying,flying,false,!flying,64,1,settings);
        return new StudioContext.LineContext("cue","music",0,1000,now,false,1,8,false,false,"word",ground);
    }
    @Test void sceneConditionsAndProperties() {
        var script=LyricaScriptParser.compile("""
                scene.grouping = "adaptive"
                scene.position = "ground_sky"
                if line.player_flying:
                    scene.ground_physics = false
                else:
                    scene.ground_physics = true
                scene.fall_height = 999
                """);
        assertTrue(script.readsDynamicTime());
        var ground=LyricaScriptInterpreter.executeCue(script,line(false,0)).scene();
        assertEquals(StudioWorldPlacement.Grouping.ADAPTIVE,ground.grouping());
        assertTrue(ground.groundPhysics().active());
        assertEquals(8.0,ground.groundPhysics().height(),.0001);
        assertFalse(LyricaScriptInterpreter.executeCue(script,line(true,0)).scene().groundPhysics().active());
    }
    @Test void wordClockAndSupport() {
        var script=LyricaScriptParser.compile("""
                if line.ground_supported and word.landing_impact > 0:
                    word.color = "#FFAA00"
                """);
        var ctx=new StudioContext.TokenContext(line(false,400),0,0,0,"music",0,1000,.4,.5,false);
        assertEquals(0xFFAA00,LyricaScriptInterpreter.execute(script,ctx).faceColor());
        assertTrue(script.readsDynamicTime());
    }
    @Test void rejectsInvalidLiteralsAndWrites() {
        for(String source:new String[]{"scene.grouping = \"wrong\"","scene.position = \"ground_wrong\"",
                "scene.fall_unit = \"pixel\"","scene.fall_height = \"huge\"","scene.ground_physics = 2",
                "line.ground_height = 90","player.flying = true","word.landing_impact = 1"})
            assertThrows(LyricaScriptException.class,()->LyricaScriptParser.compile(source),source);
        assertThrows(LyricaScriptException.class,()->LyricaScriptParser.compile("#".repeat(65537)));
        var computed=LyricaScriptParser.compile("x = \"bad\"\nscene.fall_height = x");
        assertThrows(LyricaScriptException.class,()->LyricaScriptInterpreter.executeCue(computed,line(false,0)));
    }
}
