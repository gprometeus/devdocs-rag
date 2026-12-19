package dev.gprometeus.devdocsrag.embedding;

import dev.gprometeus.devdocsrag.ingestion.chunking.Chunk;

import java.util.Arrays;
import java.util.Objects;

/**
 * A chunk with the vector of its {@link Chunk#content()}: one row of the chunk table.
 * <p>
 * The array is not copied: it comes straight from the model response and nobody else holds it, and copying
 * 4410 × 1024 floats on every run buys nothing. Do not modify it after construction.
 */
public record EmbeddedChunk(Chunk chunk, float[] embedding) {

    public EmbeddedChunk {
        Objects.requireNonNull(chunk, "chunk");
        Objects.requireNonNull(embedding, "embedding");
    }

    // A record compares an array field by reference; these three compare and print its contents instead

    @Override
    public boolean equals(Object o) {
        return o instanceof EmbeddedChunk(Chunk otherChunk, float[] otherEmbedding)
                && chunk.equals(otherChunk)
                && Arrays.equals(embedding, otherEmbedding);
    }

    @Override
    public int hashCode() {
        return 31 * chunk.hashCode() + Arrays.hashCode(embedding);
    }

    @Override
    public String toString() {
        // 1024 floats would flood a log line or an assertion message: the size is enough
        return "EmbeddedChunk[chunk=" + chunk + ", embedding=float[" + embedding.length + "]]";
    }
}
