package dev.relaylyrics.client.studio;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class StudioEditorHelpTest {
    @Test void noticesIgnoreCommentsAndOfferCompatibleSpelling() {
        var notices = StudioEditorHelp.notices("""
                # add_trail(4)
                word.tracking = 0.3
                set_grain(0.4)
                scene.see_through = true
                """);
        assertThat(notices).extracting(StudioEditorHelp.Notice::key)
                .containsExactly("alias", "unsupported", "walls_require_2d");
        assertThat(notices).extracting(StudioEditorHelp.Notice::line).containsExactly(2, 3, 4);
    }

    @Test void completesPropertiesAndAcceptsThe2dCombination() {
        String draft = "scene.see";
        assertThat(StudioEditorHelp.completions(draft, draft.length())).containsExactly("_through");
        assertThat(StudioEditorHelp.notices("""
                scene.mode = "2d_fixed"
                scene.see_through = true
                """)).isEmpty();
    }
}
