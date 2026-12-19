package dev.gprometeus.devdocsrag.indexing;

import com.pgvector.PGvector;
import dev.gprometeus.devdocsrag.TestcontainersConfiguration;
import dev.gprometeus.devdocsrag.embedding.EmbeddedChunk;
import dev.gprometeus.devdocsrag.ingestion.ContentHash;
import dev.gprometeus.devdocsrag.ingestion.SourceDocument;
import dev.gprometeus.devdocsrag.ingestion.SourceType;
import dev.gprometeus.devdocsrag.ingestion.chunking.Chunk;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;
import java.util.List;
import java.util.Random;

import static dev.gprometeus.devdocsrag.embedding.TestChunks.DIMENSIONS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Against real Postgres with pgvector (Testcontainers) and the real Flyway schema: the vector type,
 * the constraints, ON DELETE CASCADE and the transaction can only be checked there.
 * <p>
 * The @JdbcTest slice starts only JDBC, transactions and Flyway, not Ollama or the web layer. Its default
 * test transaction is switched off: replace() must commit or roll back on its own, which is what is tested.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)   // the container, not H2
@Import({TestcontainersConfiguration.class, DocumentWriter.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class DocumentWriterIntegrationTest {

    private static final String MODEL = "bge-m3";

    @Autowired
    private DocumentWriter writer;
    @Autowired
    private JdbcClient jdbc;

    private final SourceDocument doc = new SourceDocument(SourceType.DOC, "api/chat.adoc",
            "https://docs.spring.io/spring-ai/reference/api/chat.html", "Chat", "v2.0.1", "Chat text");

    @BeforeEach
    void cleanDatabase() {
        // No test transaction to roll back, so each test starts from empty tables; chunks go by cascade
        jdbc.sql("DELETE FROM document").update();
    }

    @Test
    void writesDocumentAndChunks() {
        long id = writer.replace(doc, List.of(embedded(0, "first"), embedded(1, "second")), MODEL);

        assertThat(jdbc.sql("SELECT source_type, source_id, source_url, title, source_ref, content_hash "
                        + "FROM document WHERE id = ?").param(id)
                .query((rs, n) -> List.of(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getString(6)))
                .single())
                .containsExactly("DOC", doc.sourceId(), doc.sourceUrl(), doc.title(), doc.sourceRef(),
                        ContentHash.of(doc));

        assertThat(jdbc.sql("SELECT chunk_index, content, section, token_count, embedding_model "
                        + "FROM chunk WHERE document_id = ? ORDER BY chunk_index").param(id)
                .query((rs, n) -> tuple(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getInt(4), rs.getString(5)))
                .list())
                .containsExactly(
                        tuple(0, "first", "Path", 7, MODEL),
                        tuple(1, "second", "Path", 7, MODEL));
    }

    @Test
    void storesVectorWithoutLoss() throws SQLException {
        // Arbitrary floats, not round numbers: they must survive the text round trip bit for bit
        float[] vector = randomVector(42);
        long id = writer.replace(doc, List.of(new EmbeddedChunk(chunk(0, "text"), vector)), MODEL);

        String stored = jdbc.sql("SELECT embedding::text FROM chunk WHERE document_id = ?").param(id)
                .query(String.class).single();

        assertThat(new PGvector(stored).toArray()).containsExactly(vector);
    }

    @Test
    void replaceSwapsOldVersionInsteadOfAdding() {
        long oldId = writer.replace(doc, List.of(embedded(0, "a"), embedded(1, "b"), embedded(2, "c")), MODEL);

        long newId = writer.replace(doc, List.of(embedded(0, "new")), MODEL);

        assertThat(newId).isNotEqualTo(oldId);
        assertThat(count("SELECT count(*) FROM document")).isEqualTo(1);
        assertThat(jdbc.sql("SELECT content FROM chunk").query(String.class).list()).containsExactly("new");
    }

    @Test
    void keepsOldVersionWhenWriteFails() {
        long oldId = writer.replace(doc, List.of(embedded(0, "old")), MODEL);

        // Two chunks with index 0 break UNIQUE(document_id, chunk_index) in the middle of the batch,
        // after the DELETE and the document INSERT have already run
        assertThatExceptionOfType(DuplicateKeyException.class).isThrownBy(() ->
                writer.replace(doc, List.of(embedded(0, "new"), embedded(0, "duplicate")), MODEL));

        assertThat(jdbc.sql("SELECT id FROM document").query(Long.class).list()).containsExactly(oldId);
        assertThat(jdbc.sql("SELECT content FROM chunk").query(String.class).list()).containsExactly("old");
    }

    @Test
    void rejectsEmptyChunksAndKeepsOldVersion() {
        long oldId = writer.replace(doc, List.of(embedded(0, "old")), MODEL);

        assertThatIllegalArgumentException().isThrownBy(() -> writer.replace(doc, List.of(), MODEL));

        assertThat(jdbc.sql("SELECT id FROM document").query(Long.class).list()).containsExactly(oldId);
    }

    @Test
    void writesMoreChunksThanOneJdbcBatch() {
        // DocumentWriter sends 100 rows per JDBC batch; 250 rows take three batches in one transaction
        List<EmbeddedChunk> chunks = java.util.stream.IntStream.range(0, 250)
                .mapToObj(i -> embedded(i, "chunk " + i)).toList();

        long id = writer.replace(doc, chunks, MODEL);

        assertThat(count("SELECT count(*) FROM chunk WHERE document_id = " + id)).isEqualTo(250);
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }

    private static EmbeddedChunk embedded(int index, String content) {
        return new EmbeddedChunk(chunk(index, content), randomVector(index));
    }

    private static Chunk chunk(int index, String content) {
        return new Chunk(index, "Path", content, 7);
    }

    /** Seeded, so a failure is reproducible. */
    private static float[] randomVector(long seed) {
        Random random = new Random(seed);
        float[] v = new float[DIMENSIONS];
        for (int i = 0; i < v.length; i++) {
            v[i] = random.nextFloat() * 2 - 1;
        }
        return v;
    }
}
