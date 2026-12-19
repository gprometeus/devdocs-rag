package dev.gprometeus.devdocsrag.embedding;

import dev.gprometeus.devdocsrag.ingestion.chunking.Chunk;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/** Embeds chunks with one Ollama request per batch and checks every vector before it reaches the database. */
@Component
public class ChunkEmbedder {

    private static final Logger log = LoggerFactory.getLogger(ChunkEmbedder.class);

    /** Must match vector(1024) of chunk.embedding in V1__init_schema.sql. */
    static final int DIMENSIONS = 1024;
    /** Ollama /api/embed returns L2-normalized vectors. */
    static final double NORM_TOLERANCE = 1e-3;

    private final EmbeddingModel embeddingModel;
    private final EmbeddingBatcher batcher;

    public ChunkEmbedder(EmbeddingModel embeddingModel, EmbeddingBatcher batcher) {
        this.embeddingModel = embeddingModel;
        this.batcher = batcher;
    }

    /**
     * One embedded chunk per input chunk, in the same order.
     *
     * @throws IllegalStateException when the model returns a wrong number of vectors, a wrong dimension or NaN
     */
    public List<EmbeddedChunk> embed(List<Chunk> chunks) {
        List<EmbeddedChunk> result = new ArrayList<>(chunks.size());
        for (List<Chunk> batch : batcher.split(chunks)) {
            long start = System.nanoTime();
            // Chunk.content already starts with the heading path, so it is embedded as is
            List<float[]> vectors = embeddingModel.embed(batch.stream().map(Chunk::content).toList());
            validate(batch, vectors);
            for (int i = 0; i < batch.size(); i++) {
                result.add(new EmbeddedChunk(batch.get(i), vectors.get(i)));
            }
            log.debug("Embedded batch of {} chunks in {} ms", batch.size(), (System.nanoTime() - start) / 1_000_000);
        }
        return result;
    }

    private static void validate(List<Chunk> batch, List<float[]> vectors) {
        if (vectors.size() != batch.size()) {
            throw new IllegalStateException("Expected %d vectors, got %d".formatted(batch.size(), vectors.size()));
        }
        int notUnit = 0;
        double worstNorm = 1.0;
        for (int i = 0; i < vectors.size(); i++) {
            float[] v = vectors.get(i);
            int index = batch.get(i).index();
            if (v.length != DIMENSIONS) {
                throw new IllegalStateException("Chunk #%d: expected %d dimensions, got %d"
                        .formatted(index, DIMENSIONS, v.length));
            }
            double norm = norm(v, index);
            if (Math.abs(norm - 1.0) > NORM_TOLERANCE) {
                notUnit++;
                if (Math.abs(norm - 1.0) > Math.abs(worstNorm - 1.0)) {
                    worstNorm = norm;
                }
            }
        }
        // Not an error: search still works, only the cosine == dot product shortcut breaks. But it means the
        // model or its settings changed, and one line per batch says so without flooding the log
        if (notUnit > 0) {
            log.warn("{} of {} vectors in the batch are not unit-length (worst norm {}): did the model "
                    + "or its settings change?", notUnit, vectors.size(), worstNorm);
        }
    }

    private static double norm(float[] v, int chunkIndex) {
        double sumSq = 0;   // double: summing 1024 float squares in float loses precision
        for (float x : v) {
            if (!Float.isFinite(x)) {
                throw new IllegalStateException("Chunk #%d: NaN or Infinity in embedding".formatted(chunkIndex));
            }
            sumSq += (double) x * x;
        }
        return Math.sqrt(sumSq);
    }
}
