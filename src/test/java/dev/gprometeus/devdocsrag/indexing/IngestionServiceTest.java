package dev.gprometeus.devdocsrag.indexing;

import dev.gprometeus.devdocsrag.embedding.ChunkEmbedder;
import dev.gprometeus.devdocsrag.embedding.EmbeddedChunk;
import dev.gprometeus.devdocsrag.ingestion.SourceDocument;
import dev.gprometeus.devdocsrag.ingestion.SourceType;
import dev.gprometeus.devdocsrag.ingestion.chunking.Chunk;
import dev.gprometeus.devdocsrag.ingestion.chunking.MarkdownChunker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.web.client.ResourceAccessException;

import java.util.List;

import static dev.gprometeus.devdocsrag.embedding.TestChunks.chunk;
import static dev.gprometeus.devdocsrag.embedding.TestChunks.unitVector;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Orchestration only: every collaborator is a mock, so each test states one way a run can go. */
@ExtendWith(MockitoExtension.class)
class IngestionServiceTest {

    private static final String MODEL = "bge-m3";

    private final SourceDocument first = doc("first.adoc");
    private final SourceDocument second = doc("second.adoc");
    private final List<Chunk> firstChunks = List.of(chunk(0, 10), chunk(1, 10));
    private final List<Chunk> secondChunks = List.of(chunk(0, 10));

    @Mock
    private MarkdownChunker chunker;
    @Mock
    private ChunkEmbedder embedder;
    @Mock
    private DocumentWriter writer;

    private IngestionService service;

    @BeforeEach
    void setUp() {
        service = new IngestionService(chunker, embedder, writer, MODEL);
    }

    @Test
    void writesEveryDocumentWithItsVectors() {
        when(chunker.chunk(first)).thenReturn(firstChunks);
        when(chunker.chunk(second)).thenReturn(secondChunks);
        when(embedder.embed(firstChunks)).thenReturn(embedded(firstChunks));
        when(embedder.embed(secondChunks)).thenReturn(embedded(secondChunks));

        IngestionResult result = service.ingestAll(List.of(first, second));

        assertThat(result).isEqualTo(new IngestionResult(2, 0, 0, 3, false));
        verify(writer).replace(first, embedded(firstChunks), MODEL);
        verify(writer).replace(second, embedded(secondChunks), MODEL);
    }

    @Test
    void skipsFailedDocumentAndGoesOn() {
        when(chunker.chunk(first)).thenReturn(firstChunks);
        when(chunker.chunk(second)).thenReturn(secondChunks);
        when(embedder.embed(firstChunks)).thenThrow(new IllegalStateException("Expected 2 vectors, got 1"));
        when(embedder.embed(secondChunks)).thenReturn(embedded(secondChunks));

        IngestionResult result = service.ingestAll(List.of(first, second));

        assertThat(result).isEqualTo(new IngestionResult(1, 1, 0, 1, false));
        verify(writer, never()).replace(eq(first), anyList(), any());
        verify(writer).replace(second, embedded(secondChunks), MODEL);
    }

    @Test
    void abortsWhenOllamaIsUnreachable() {
        when(chunker.chunk(first)).thenReturn(firstChunks);
        when(embedder.embed(firstChunks)).thenThrow(new ResourceAccessException("Connection reset by peer"));

        IngestionResult result = service.ingestAll(List.of(first, second));

        // The failing document is not counted as failed: it was never really tried
        assertThat(result).isEqualTo(new IngestionResult(0, 0, 2, 0, true));
        verify(chunker, never()).chunk(second);
        verifyNoInteractions(writer);
    }

    @Test
    void abortsWhenPostgresIsUnreachable() {
        when(chunker.chunk(first)).thenReturn(firstChunks);
        when(embedder.embed(firstChunks)).thenReturn(embedded(firstChunks));
        when(writer.replace(first, embedded(firstChunks), MODEL))
                .thenThrow(new CannotGetJdbcConnectionException("Connection refused"));

        IngestionResult result = service.ingestAll(List.of(first, second));

        assertThat(result).isEqualTo(new IngestionResult(0, 0, 2, 0, true));
        verify(chunker, never()).chunk(second);
    }

    @Test
    void emptyInputIsSuccess() {
        assertThat(service.ingestAll(List.of())).isEqualTo(new IngestionResult(0, 0, 0, 0, false));
    }

    // EmbeddedChunk compares vectors by content, so a fresh list equals the one the mock returned
    private static List<EmbeddedChunk> embedded(List<Chunk> chunks) {
        return chunks.stream().map(c -> new EmbeddedChunk(c, unitVector(c.index()))).toList();
    }

    private static SourceDocument doc(String id) {
        return new SourceDocument(SourceType.DOC, id, "https://docs/" + id, id, "v1", "text of " + id);
    }
}
