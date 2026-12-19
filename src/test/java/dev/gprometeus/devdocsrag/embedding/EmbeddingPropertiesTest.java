package dev.gprometeus.devdocsrag.embedding;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

/** Binds and validates through Spring, the same way the application does on startup. */
class EmbeddingPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Config.class)
            .withPropertyValues(
                    "devdocs.ingestion.embedding.batch-max-items=32",
                    "devdocs.ingestion.embedding.batch-max-tokens=8192");

    @Test
    void bindsSettings() {
        runner.run(context -> assertThat(context).getBean(EmbeddingProperties.class)
                .isEqualTo(new EmbeddingProperties(32, 8192)));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "devdocs.ingestion.embedding.batch-max-items=0",
            "devdocs.ingestion.embedding.batch-max-tokens=-1"
    })
    void rejectsNonPositiveLimits(String override) {
        runner.withPropertyValues(override)
                .run(context -> assertThat(context).hasFailed());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(EmbeddingProperties.class)
    static class Config {
    }
}
