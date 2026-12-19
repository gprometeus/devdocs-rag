package dev.gprometeus.devdocsrag.embedding;

import dev.gprometeus.devdocsrag.ingestion.chunking.Chunk;
import org.junit.jupiter.api.Test;

import static dev.gprometeus.devdocsrag.embedding.TestChunks.chunk;
import static dev.gprometeus.devdocsrag.embedding.TestChunks.unitVector;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

class EmbeddedChunkTest {

    private final Chunk chunk = chunk(0, 10);

    @Test
    void equalByVectorContentsNotByReference() {
        EmbeddedChunk a = new EmbeddedChunk(chunk, unitVector(1));
        EmbeddedChunk b = new EmbeddedChunk(chunk, unitVector(1));

        assertThat(a).isEqualTo(b).hasSameHashCodeAs(b);
        assertThat(a).isNotEqualTo(new EmbeddedChunk(chunk, unitVector(2)));
    }

    @Test
    void toStringShowsVectorSizeNotValues() {
        assertThat(new EmbeddedChunk(chunk, unitVector(0)))
                .hasToString("EmbeddedChunk[chunk=" + chunk + ", embedding=float[1024]]");
    }

    @Test
    void rejectsNulls() {
        assertThatNullPointerException().isThrownBy(() -> new EmbeddedChunk(null, unitVector(0)));
        assertThatNullPointerException().isThrownBy(() -> new EmbeddedChunk(chunk, null));
    }
}
