package dev.gprometeus.devdocsrag.indexing;

import com.pgvector.PGvector;
import dev.gprometeus.devdocsrag.embedding.EmbeddedChunk;
import dev.gprometeus.devdocsrag.ingestion.ContentHash;
import dev.gprometeus.devdocsrag.ingestion.SourceDocument;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Writes a document with its chunks. Not available in the one-shot profiles: they exclude the DataSource.
 */
@Repository
@Profile("!oneshot")
public class DocumentWriter {

    private static final int BATCH_SIZE = 100;

    private final JdbcClient jdbc;
    private final JdbcTemplate jdbcTemplate;

    public DocumentWriter(JdbcClient jdbc, JdbcTemplate jdbcTemplate) {
        this.jdbc = jdbc;
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Replaces the stored version of {@code doc} in one transaction: old chunks go by ON DELETE CASCADE,
     * and on any failure the old version stays. Call it with vectors ready: no model calls inside the transaction.
     *
     * @return id of the new document row
     */
    @Transactional
    public long replace(SourceDocument doc, List<EmbeddedChunk> chunks, String embeddingModel) {
        if (chunks.isEmpty()) {
            // A document without chunks could never be found by search; the chunker always gives at least one
            throw new IllegalArgumentException("No chunks for " + doc.sourceType() + ":" + doc.sourceId());
        }
        jdbc.sql("DELETE FROM document WHERE source_type = :type AND source_id = :sourceId")
                .param("type", doc.sourceType().name())
                .param("sourceId", doc.sourceId())
                .update();

        long documentId = jdbc.sql("""
                        INSERT INTO document (source_type, source_id, source_url, title, source_ref, content_hash)
                        VALUES (:type, :sourceId, :url, :title, :ref, :hash)
                        RETURNING id
                        """)
                .param("type", doc.sourceType().name())
                .param("sourceId", doc.sourceId())
                .param("url", doc.sourceUrl())
                .param("title", doc.title())
                .param("ref", doc.sourceRef())
                .param("hash", ContentHash.of(doc))
                .query(Long.class)
                .single();

        jdbcTemplate.batchUpdate("""
                        INSERT INTO chunk (document_id, chunk_index, content, section, token_count, embedding, embedding_model)
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        """,
                chunks, BATCH_SIZE,
                (ps, ec) -> {
                    ps.setLong(1, documentId);
                    ps.setInt(2, ec.chunk().index());
                    ps.setString(3, ec.chunk().content());
                    ps.setString(4, ec.chunk().section());
                    ps.setInt(5, ec.chunk().tokenCount());
                    // PGvector is a PGobject of type "vector": the driver sends it typed, no CAST in SQL
                    ps.setObject(6, new PGvector(ec.embedding()));
                    ps.setString(7, embeddingModel);
                });
        return documentId;
    }
}
