package com.krikbuzz.commentary;

import static org.assertj.core.api.Assertions.assertThat;

import com.krikbuzz.feed.BallView;
import com.krikbuzz.feed.ExtraType;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CommentaryTemplatesTest {

    private static BallView ball(int seq, int runs, ExtraType extra, int extraRuns,
            boolean wicket, String wicketKind) {
        return new BallView("ball", seq, "m", 1, 3, 2, "A. Batter", "B. Bowler",
                runs, extra, extraRuns, wicket, wicketKind, true, null);
    }

    private static String lineFor(int seq, int runs, ExtraType extra, int extraRuns,
            boolean wicket, String wicketKind) {
        String line = CommentaryTemplates.line(ball(seq, runs, extra, extraRuns, wicket, wicketKind));
        assertThat(line).isNotBlank();
        assertThat(line).doesNotContain("\n").doesNotContain("\r");
        assertThat(line.length()).isLessThanOrEqualTo(160);
        return line;
    }

    @Test
    void coversEveryBallCategory() {
        assertThat(lineFor(1, 0, ExtraType.NONE, 0, false, null))
                .contains("B. Bowler").contains("A. Batter");
        assertThat(lineFor(2, 1, ExtraType.NONE, 0, false, null)).contains("1");
        assertThat(lineFor(3, 3, ExtraType.NONE, 0, false, null)).contains("3");
        assertThat(lineFor(4, 4, ExtraType.NONE, 0, false, null).toLowerCase()).contains("four");
        assertThat(lineFor(5, 6, ExtraType.NONE, 0, false, null).toLowerCase()).contains("six");
        assertThat(lineFor(6, 0, ExtraType.NONE, 0, true, "bowled"))
                .containsIgnoringCase("wicket").contains("bowled");
        assertThat(lineFor(7, 0, ExtraType.WIDE, 1, false, null).toLowerCase()).contains("wide");
        assertThat(lineFor(8, 0, ExtraType.NOBALL, 1, false, null).toLowerCase())
                .contains("no-ball");
        assertThat(lineFor(9, 0, ExtraType.BYE, 1, false, null).toLowerCase()).contains("bye");
        assertThat(lineFor(10, 0, ExtraType.LEGBYE, 1, false, null).toLowerCase())
                .contains("leg-bye");
    }

    @Test
    void variantsChangeWithSeqAndAreDeterministic() {
        // Dot ball (variant = seq % 3).
        assertThat(lineFor(0, 0, ExtraType.NONE, 0, false, null))
                .isEqualTo(CommentaryTemplates.line(ball(0, 0, ExtraType.NONE, 0, false, null)));
        String v0 = lineFor(0, 4, ExtraType.NONE, 0, false, null);
        String v1 = lineFor(1, 4, ExtraType.NONE, 0, false, null);
        String v2 = lineFor(2, 4, ExtraType.NONE, 0, false, null);
        assertThat(Set.of(v0, v1, v2)).hasSize(3);
        // Seq 3 is the same variant as seq 0.
        assertThat(lineFor(3, 4, ExtraType.NONE, 0, false, null)).isEqualTo(v0);

        List<String> runLines = new ArrayList<>();
        for (int seq = 0; seq < 3; seq++) {
            runLines.add(CommentaryTemplates.line(
                    ball(seq, 2, ExtraType.NONE, 0, false, null)));
        }
        assertThat(new HashSet<>(runLines)).hasSize(3);
    }
}
