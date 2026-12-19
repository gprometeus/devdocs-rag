package dev.gprometeus.devdocsrag.embedding;

import dev.gprometeus.devdocsrag.ingestion.chunking.Chunk;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.util.List;
import java.util.stream.IntStream;

import static dev.gprometeus.devdocsrag.embedding.TestChunks.DIMENSIONS;
import static dev.gprometeus.devdocsrag.embedding.TestChunks.chunk;
import static dev.gprometeus.devdocsrag.embedding.TestChunks.unitVector;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class ChunkEmbedderTest {

    @Mock
    private EmbeddingModel model;

    // Two chunks per batch, so five chunks take three requests
    private ChunkEmbedder embedder(EmbeddingModel model) {
        return new ChunkEmbedder(model, new EmbeddingBatcher(new EmbeddingProperties(2, 10_000)));
    }

    @Test
    void mapsEachVectorToItsChunkAcrossBatches() {
        // The fake model derives the vector from the text: "chunk 3" gets a 1 at position 3
        when(model.embed(anyList())).thenAnswer(call -> {
            List<String> texts = call.getArgument(0);
            return texts.stream().map(t -> unitVector(Integer.parseInt(t.substring("chunk ".length())))).toList();
        });
        List<Chunk> chunks = chunks(5);

        List<EmbeddedChunk> result = embedder(model).embed(chunks);

        verify(model, times(3)).embed(anyList());
        assertThat(result).containsExactlyElementsOf(
                chunks.stream().map(c -> new EmbeddedChunk(c, unitVector(c.index()))).toList());
    }

    @Test
    void sendsContentUnchanged() {
        when(model.embed(anyList())).thenReturn(List.of(unitVector(0)));
        Chunk chunk = new Chunk(0, "A › B", "A › B\n\nbody", 5);

        embedder(model).embed(List.of(chunk));

        // The path is already in content: nothing may be prepended again
        verify(model).embed(List.of("A › B\n\nbody"));
    }

    @Test
    void emptyInputCallsNoModel() {
        assertThat(embedder(model).embed(List.of())).isEmpty();
        verifyNoInteractions(model);
    }

    @Test
    void rejectsWrongVectorCount() {
        when(model.embed(anyList())).thenReturn(List.of(unitVector(0)));

        assertThatIllegalStateException()
                .isThrownBy(() -> embedder(model).embed(chunks(2)))
                .withMessage("Expected 2 vectors, got 1");
    }

    @Test
    void rejectsWrongDimensions() {
        when(model.embed(anyList())).thenReturn(List.of(new float[768]));

        assertThatIllegalStateException()
                .isThrownBy(() -> embedder(model).embed(chunks(1)))
                .withMessage("Chunk #0: expected 1024 dimensions, got 768");
    }

    @Test
    void rejectsNonFiniteValues() {
        float[] broken = unitVector(0);
        broken[5] = Float.NaN;
        when(model.embed(anyList())).thenReturn(List.of(broken));

        assertThatIllegalStateException()
                .isThrownBy(() -> embedder(model).embed(chunks(1)))
                .withMessageContaining("NaN or Infinity");
    }

    @Test
    void warnsOncePerBatchAboutNonUnitVectors(CapturedOutput output) {
        float[] doubled = new float[DIMENSIONS];
        doubled[0] = 2f;
        float[] tripled = new float[DIMENSIONS];
        tripled[1] = 3f;
        when(model.embed(anyList())).thenReturn(List.of(doubled, tripled));

        List<EmbeddedChunk> result = embedder(model).embed(chunks(2));

        assertThat(result).hasSize(2);   // a warning, not an error
        assertThat(output.getOut())
                .containsOnlyOnce("vectors in the batch are not unit-length")
                .contains("2 of 2", "worst norm 3.0");
    }

    private static List<Chunk> chunks(int count) {
        return IntStream.range(0, count).mapToObj(i -> chunk(i, 10)).toList();
    }
}
