package dev.gprometeus.devdocsrag.embedding;

import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Limits of one embedding request to Ollama. Both apply: the item count alone lets 32 long chunks
 * add up to ~27k tokens at once.
 *
 * @param batchMaxItems  texts per request
 * @param batchMaxTokens sum of chunk tokens per request; a single larger chunk still goes alone
 */
@Validated
@ConfigurationProperties(prefix = "devdocs.ingestion.embedding")
public record EmbeddingProperties(
        @Positive int batchMaxItems,
        @Positive int batchMaxTokens
) {
}
