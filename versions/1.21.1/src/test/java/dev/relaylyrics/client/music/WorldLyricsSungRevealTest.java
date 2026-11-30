package dev.relaylyrics.client.music;

import dev.relaylyrics.protocol.lyrics.*;
import org.junit.jupiter.api.Test;
import java.util.List;

import static dev.relaylyrics.client.music.WorldLyricsPresentation.*;
import static org.assertj.core.api.Assertions.assertThat;

class WorldLyricsSungRevealTest {
    private static LyricLine line() {
        return new LyricLine(1000, 3000, "Comeram depois", List.of(
                new TimedWord(1000, 1300, "Co"), new TimedWord(1300, 1600, "me", true),
                new TimedWord(1600, 2000, "ram", true), new TimedWord(2200, 3000, " depois")),
                "v1", false, null, null);
    }

    @Test void splitWordAndFollowingWordWaitForTheirOwnTimestampInEveryComposition() {
        var line = line();
        var source = new WorldLyricsPlan.WorldLine(line, LyricAlignment.NORMAL, false);
        var tokens = WorldLyricsPlan.tokens(line, false);
        assertThat(tokens).extracting(WorldLyricsPlan.Token::text).containsExactly("Co", "me", "ram", "depois");
        assertThat(tokens).extracting(WorldLyricsPlan.Token::startsWord).containsExactly(true, false, false, true);
        for (var composition : Composition.values()) {
            var cue = demonstration(source, composition);
            for (boolean animated : List.of(false, true)) {
                for (int index = 0; index < tokens.size(); index++) {
                    var token = tokens.get(index);
                    var window = window(cue, tokens, token.startMillis() - 1, animated);
                    var base = sample(cue, tokens, window, index, token.startMillis() - 1, animated);
                    assertThat(revealSungToken(cue, token, base, token.startMillis() - 1, animated).alpha()).isZero();
                    long now = token.startMillis() + 150;
                    window = window(cue, tokens, now, animated);
                    base = sample(cue, tokens, window, index, now, animated);
                    assertThat(revealSungToken(cue, token, base, now, animated).alpha()).isPositive();
                }
            }
        }
    }

    @Test void eachSyllableGetsItsOwnFallAndSeekingDoesNotLeaveFutureTextVisible() {
        var source = new WorldLyricsPlan.WorldLine(line(), LyricAlignment.NORMAL, false);
        var cue = new Cue("sung", source, Composition.COEXIST, Region.AUTO, Entrance.FALL,
                false, 500, List.of(), List.of());
        var token = WorldLyricsPlan.tokens(line(), false).get(1);
        var base = new Appearance(.7, 0, 1, 0, 0, 0x123456, true);
        var entering = revealSungToken(cue, token, base, 1330, true);
        assertThat(entering.alpha()).isBetween(0.0, base.alpha());
        assertThat(entering.offsetY()).isPositive();
        assertThat(entering.color()).isEqualTo(base.color());
        assertThat(entering.volumetric()).isTrue();
        assertThat(revealSungToken(cue, token, base, 1500, true)).isEqualTo(base);
        assertThat(revealSungToken(cue, token, base, 1200, true).alpha()).isZero();
        assertThat(revealSungToken(cue, token, base, 1330, true)).isEqualTo(entering);
        assertThat(revealSungToken(cue, token, base, 1300, false)).isEqualTo(base);
        var expired = new Appearance(0, 0, 1, 0, 0, -1, false);
        assertThat(revealSungToken(cue, token, expired, 4000, true).alpha()).isZero();
    }
}
