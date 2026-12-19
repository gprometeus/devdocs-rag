package dev.gprometeus.devdocsrag.embedding;

import dev.gprometeus.devdocsrag.ingestion.chunking.Chunk;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static dev.gprometeus.devdocsrag.embedding.TestChunks.chunk;
import static org.assertj.core.api.Assertions.assertThat;

class EmbeddingBatcherTest {

    // Small limits keep the cases readable: at most 3 chunks and 100 tokens per batch
    private final EmbeddingBatcher batcher = new EmbeddingBatcher(new EmbeddingProperties(3, 100));

    @Test
    void emptyInputGivesNoBatches() {
        assertThat(batcher.split(List.of())).isEmpty();
    }

    @Test
    void closesBatchAtItemLimit() {
        List<Chunk> chunks = chunks(7, 10);

        assertThat(batcher.split(chunks))
                .extracting(List::size)
                .containsExactly(3, 3, 1);
    }

    @Test
    void closesBatchBeforeTokenLimitIsExceeded() {
        List<Chunk> chunks = List.of(chunk(0, 60), chunk(1, 40), chunk(2, 1));

        // 60 + 40 = 100 fits exactly; the third chunk would make 101
        assertThat(batcher.split(chunks)).containsExactly(
                List.of(chunks.get(0), chunks.get(1)),
                List.of(chunks.get(2)));
    }

    @Test
    void chunkAboveTokenLimitGoesAloneWithoutEmptyBatch() {
        List<Chunk> chunks = List.of(chunk(0, 150), chunk(1, 10), chunk(2, 200));

        assertThat(batcher.split(chunks)).containsExactly(
                List.of(chunks.get(0)),
                List.of(chunks.get(1)),
                List.of(chunks.get(2)));
    }

    @Test
    void keepsOrderAndLosesNothing() {
        List<Chunk> chunks = IntStream.range(0, 20).mapToObj(i -> chunk(i, 5 + i * 7 % 60)).toList();

        List<Chunk> flattened = batcher.split(chunks).stream().flatMap(List::stream).toList();

        assertThat(flattened).containsExactlyElementsOf(chunks);
    }

    private static List<Chunk> chunks(int count, int tokens) {
        return IntStream.range(0, count).mapToObj(i -> chunk(i, tokens)).toList();
    }
}
