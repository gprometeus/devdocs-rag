package dev.gprometeus.devdocsrag.indexing;

import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Settings of the ingest run. Embedding batch limits live in their own record under
 * {@code devdocs.ingestion.embedding}; this record does not bind them.
 *
 * @param limit ingest only the first {@code limit} documents, for a smoke run; 0 means all
 */
@Validated
@ConfigurationProperties(prefix = "devdocs.ingestion")
public record IngestionProperties(@PositiveOrZero int limit) {
}
