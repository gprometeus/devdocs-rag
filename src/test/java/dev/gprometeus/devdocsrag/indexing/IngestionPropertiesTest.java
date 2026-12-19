package dev.gprometeus.devdocsrag.indexing;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

/** Binds and validates through Spring, the same way the application does on startup. */
class IngestionPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Config.class);

    @Test
    void limitDefaultsToAll() {
        runner.run(context -> assertThat(context).getBean(IngestionProperties.class)
                .isEqualTo(new IngestionProperties(0)));
    }

    @Test
    void ignoresNestedEmbeddingSettings() {
        // devdocs.ingestion.embedding.* sits under the same prefix but belongs to EmbeddingProperties
        runner.withPropertyValues("devdocs.ingestion.limit=5", "devdocs.ingestion.embedding.batch-max-items=32")
                .run(context -> assertThat(context).getBean(IngestionProperties.class)
                        .isEqualTo(new IngestionProperties(5)));
    }

    @Test
    void rejectsNegativeLimit() {
        runner.withPropertyValues("devdocs.ingestion.limit=-1")
                .run(context -> assertThat(context).hasFailed());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(IngestionProperties.class)
    static class Config {
    }
}
