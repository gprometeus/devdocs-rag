package dev.gprometeus.devdocsrag.indexing;

import dev.gprometeus.devdocsrag.embedding.ChunkEmbedder;
import dev.gprometeus.devdocsrag.embedding.EmbeddedChunk;
import dev.gprometeus.devdocsrag.ingestion.SourceDocument;
import dev.gprometeus.devdocsrag.ingestion.chunking.Chunk;
import dev.gprometeus.devdocsrag.ingestion.chunking.MarkdownChunker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;

import java.util.List;
import java.util.Locale;

/**
 * Chunks, embeds and stores documents. Deliberately not @Transactional: the slow model calls run outside
 * any transaction, and each document is written in its own short one by {@link DocumentWriter#replace}.
 */
@Service
@Profile("!oneshot")
public class IngestionService {

    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);

    private final MarkdownChunker chunker;
    private final ChunkEmbedder embedder;
    private final DocumentWriter writer;
    private final String modelName;

    public IngestionService(MarkdownChunker chunker, ChunkEmbedder embedder, DocumentWriter writer,
                            @Value("${spring.ai.ollama.embedding.model}") String modelName) {
        this.chunker = chunker;
        this.embedder = embedder;
        this.writer = writer;
        this.modelName = modelName;
    }

    /**
     * Ingests every document. A failed document is logged and skipped, the others are still written.
     * <p>
     * When Ollama or Postgres is unreachable the run stops at once: every next document would wait for the
     * same timeout and fail the same way. A read timeout of one slow request counts as unreachable too
     * (same exception), which is right for a single local Ollama: a request that slow means it is stuck.
     */
    public IngestionResult ingestAll(List<SourceDocument> docs) {
        int ok = 0;
        int failed = 0;
        int chunkCount = 0;
        boolean aborted = false;
        long start = System.nanoTime();

        for (SourceDocument doc : docs) {
            try {
                List<Chunk> chunks = chunker.chunk(doc);
                List<EmbeddedChunk> embedded = embedder.embed(chunks);   // outside any transaction
                writer.replace(doc, embedded, modelName);                // short transaction
                ok++;
                chunkCount += chunks.size();
            } catch (ResourceAccessException | DataAccessResourceFailureException e) {
                // ResourceAccessException: I/O error of the RestClient that Spring AI uses to call Ollama.
                // DataAccessResourceFailureException: no connection to Postgres (CannotGetJdbcConnectionException).
                // Neither is this document's fault, so it is not counted as failed: it was never really tried.
                log.error("Aborting ingestion at {}:{}: {} is unreachable", doc.sourceType(), doc.sourceId(),
                        e instanceof ResourceAccessException ? "Ollama" : "Postgres", e);
                aborted = true;
                break;
            } catch (RuntimeException e) {
                failed++;
                log.error("Failed to ingest {}:{}", doc.sourceType(), doc.sourceId(), e);
            }
        }
        IngestionResult result = new IngestionResult(ok, failed, docs.size() - ok - failed, chunkCount, aborted);
        double seconds = (System.nanoTime() - start) / 1e9;
        // Logged on abort too: it shows how far the run got
        log.info("Ingestion {}: docs ok={} failed={} not tried={}, chunks={}, {} s, {} chunks/s",
                aborted ? "ABORTED" : "done", result.ok(), result.failed(), result.notTried(), result.chunks(),
                String.format(Locale.ROOT, "%.1f", seconds),
                String.format(Locale.ROOT, "%.1f", chunkCount / Math.max(seconds, 1e-9)));
        return result;
    }
}
