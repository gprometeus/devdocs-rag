package dev.gprometeus.devdocsrag.ingestion.chunking;

import dev.gprometeus.devdocsrag.ingestion.SourceDocument;
import dev.gprometeus.devdocsrag.ingestion.SourceType;
import dev.gprometeus.devdocsrag.ingestion.chunking.ChunkStatistics.Distribution;
import dev.gprometeus.devdocsrag.ingestion.chunking.ChunkStatistics.DocumentChunks;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ChunkStatisticsTest {

    private static final TokenCounter WORDS = text -> text.isBlank() ? 0 : text.strip().split("\\s+").length;
    private static final ChunkingProperties PROPS = new ChunkingProperties(Path.of("unused"), 20, 30, 8, 5);

    @Test
    void countsSizesInvariantsAndPathMetrics() {
        SourceDocument doc = doc("Fix it");
        List<DocumentChunks> input = List.of(
                new DocumentChunks(doc, List.of(
                        chunk(0, "Issue #1: Fix it", "a b c d e f g h i j"),               // 4 + 10 = 14 tokens
                        chunk(1, "Issue #1: Fix it › Description › Fix it", "x"),         // 10 tokens; repeats title, path-dominated
                        chunk(2, "Issue #1: Fix it", "```java\nint x;"))),                // unclosed fence
                new DocumentChunks(doc("Empty"), List.of()));

        ChunkStatistics stats = ChunkStatistics.of(input, WORDS, PROPS);

        assertThat(stats.documents()).isEqualTo(2);
        assertThat(stats.chunks()).isEqualTo(3);
        assertThat(stats.documentsWithoutChunks()).isEqualTo(1);
        assertThat(stats.aboveMaxTokens()).isZero();
        assertThat(stats.belowMinTokens()).isEqualTo(1);   // only #2: 4 path words + 3 body words = 7 < 8
        assertThat(stats.unclosedFences()).isEqualTo(1);
        assertThat(stats.pathRepeatsTitle()).isEqualTo(1);
        assertThat(stats.pathDominated()).isEqualTo(1);
        assertThat(stats.pathTokens().max()).isEqualTo(9);   // "Issue #1: Fix it › Description › Fix it"
    }

    @Test
    void distributionUsesNearestRank() {
        int[] values = new int[100];
        for (int i = 0; i < 100; i++) {
            values[i] = 100 - i;   // unsorted on purpose
        }

        assertThat(Distribution.of(values)).isEqualTo(new Distribution(50, 95, 99, 100));
        assertThat(Distribution.of(new int[] {7})).isEqualTo(new Distribution(7, 7, 7, 7));
        assertThat(Distribution.of(new int[0])).isEqualTo(new Distribution(0, 0, 0, 0));
    }

    @Test
    void firstPathElementIsNotARepeatAndBlankTitleNeverRepeats() {
        assertThat(ChunkStatistics.pathRepeatsTitle(chunk(0, "Fix it › Setup", "body"), "Fix it")).isFalse();
        assertThat(ChunkStatistics.pathRepeatsTitle(chunk(0, "Issue #1 › Description", "body"), "")).isFalse();
        assertThat(ChunkStatistics.pathRepeatsTitle(chunk(0, "Issue #1 › Bug: Fix it", "body"), "Fix it")).isTrue();
    }

    @Test
    void pathDominatedComparesBodyWithHalfOfPath() {
        String path = "a".repeat(20);

        assertThat(ChunkStatistics.isPathDominated(chunk(0, path, "b".repeat(9)))).isTrue();
        assertThat(ChunkStatistics.isPathDominated(chunk(0, path, "b".repeat(10)))).isFalse();
    }

    @Test
    void closedFenceIsNotReported() {
        assertThat(ChunkStatistics.hasUnclosedFence("path\n\n```java\nint x;\n```")).isFalse();
        assertThat(ChunkStatistics.hasUnclosedFence("path\n\n```java\nint x;")).isTrue();
    }

    private static SourceDocument doc(String title) {
        return new SourceDocument(SourceType.ISSUE, "1", "https://example/1", title, "s", "text");
    }

    private static Chunk chunk(int index, String section, String body) {
        String content = section + MarkdownChunker.BODY_SEPARATOR + body;
        return new Chunk(index, section, content, WORDS.count(content));
    }
}
