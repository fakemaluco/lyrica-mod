package dev.relaylyrics.client.studio;

import dev.relaylyrics.protocol.ProtocolCodec;
import org.junit.jupiter.api.Test;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class StudioCommunityTest {
    private static final UUID CODE = UUID.fromString("27c91f06-21f8-4324-8cee-b4b0c5ed019e");

    @Test void catalogUsesCommunityPreviewAndRejectsInvalidRowsAndOffsets() throws Exception {
        var data = ProtocolCodec.mapper().readTree("""
                {"presets":[{"code":"%s","name":"Cream","preview_text":"Uma frase","author":"Creator","author_uuid":"%s","applies":12,"preview":{"typography":"cream","output":"flat","enter":"side","idle":"drift"}},
                            {"code":"1-1-1-1-1","name":"Malformed"},
                            {"code":"%s","name":"Duplicate"}],"next":48}
                """.formatted(CODE, CODE, CODE));
        var page = StudioCommunity.parsePage(data, 24);
        assertEquals(1, page.cards().size());
        assertEquals("Uma frase", page.cards().getFirst().previewText());
        assertEquals("cream", page.cards().getFirst().typography());
        var card = page.cards().getFirst();
        assertEquals("Creator", card.author());
        assertEquals(CODE, card.authorUuid());
        assertEquals(12, card.applies());
        assertEquals(1, StudioCommunity.previewWord(card, 0, 2, 0, false).alpha());
        assertEquals(0, StudioCommunity.previewWord(card, 0, 2, 0, true).alpha());
        assertTrue(StudioCommunity.previewWord(card, 0, 2, 1, true).alpha() > .9);
        assertEquals(48, page.nextOffset());
        assertNull(StudioCommunity.parsePage(data, 0).nextOffset());
    }

    @Test void scriptIsBoundToSelectedCardAndCanRunInTheStudio() throws Exception {
        var data = ProtocolCodec.mapper().readTree("""
                {"preset":{"code":"%s","name":"Cream","script_text":"scene.mode = '3d'"}}
                """.formatted(CODE).replace("'3d'", "\\\"3d\\\""));
        var preset = StudioCommunity.parsePreset(data, CODE);
        assertDoesNotThrow(() -> dev.relaylyrics.client.studio.script.LyricaScriptParser.compile(preset.script()));
        assertThrows(StudioCommunity.RequestError.class, () -> StudioCommunity.parsePreset(data, UUID.randomUUID()));
    }

    @Test void groundPreviewUsesBoundedMetadata() throws Exception {
        var data = ProtocolCodec.mapper().readTree("""
                {"presets":[{"code":"%s","name":"Ground","preview":{"position":"ground_cascade",
                "grouping":"adaptive","groundPhysics":"true","fallUnit":"word","fallHeight":"999",
                "fallDuration":"0.58","impactBounce":"0.2","gravity":"NaN"}}]}
                """.formatted(CODE));
        var card = StudioCommunity.parsePage(data,0).cards().getFirst();
        assertTrue(card.physics().active());
        assertEquals(8.0,card.physics().height(),.00001);
        assertNull(card.physics().gravity());
        assertEquals("adaptive",card.grouping());
        assertTrue(StudioCommunity.previewWord(card,0,3,0,true).y()<0);
        assertEquals(0,StudioCommunity.previewWord(card,0,3,1.5,true).y(),.00001);
        assertEquals(0,StudioCommunity.previewWord(card,0,3,0,false).y(),.00001);
    }

    @Test void cardGridFitsCompactAndExpandedPanels() {
        var compact = StudioCommunity.Grid.fit(190, 95);
        assertEquals(1, compact.pageSize());
        var wide = StudioCommunity.Grid.fit(360, 252);
        assertEquals(9, wide.pageSize());
        assertTrue(wide.cardHeight() * 3 + 12 <= 252);
        assertTrue(wide.cardWidth() * 3 + 12 <= 360);
    }
}
