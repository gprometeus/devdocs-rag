package dev.gprometeus.devdocsrag.embedding;

import dev.gprometeus.devdocsrag.ingestion.chunking.Chunk;

/** Test data shared by the embedding and indexing tests. */
public final class TestChunks {

    public static final int DIMENSIONS = ChunkEmbedder.DIMENSIONS;

    private TestChunks() {
    }

    /** A chunk whose content is "chunk {index}", so a fake model can tell the texts apart. */
    public static Chunk chunk(int index, int tokens) {
        return new Chunk(index, "Path", "chunk " + index, tokens);
    }

    /** Unit vector with 1 at position {@code hot}: distinct per chunk and of norm exactly 1. */
    public static float[] unitVector(int hot) {
        float[] v = new float[DIMENSIONS];
        v[hot % DIMENSIONS] = 1f;
        return v;
    }
}
