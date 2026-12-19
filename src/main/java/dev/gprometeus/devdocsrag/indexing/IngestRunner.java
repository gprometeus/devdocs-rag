package dev.gprometeus.devdocsrag.indexing;

import dev.gprometeus.devdocsrag.ingestion.SourceDocument;
import dev.gprometeus.devdocsrag.ingestion.docs.AsciidocDocumentLoader;
import dev.gprometeus.devdocsrag.ingestion.issue.IssueDocumentLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Loads every doc page and issue, embeds the chunks and writes them to Postgres, then exits.
 * Re-running replaces each document in place, so the run is safe to repeat.
 * <p>
 * Needs Postgres and Ollama with bge-m3. Exit codes: see {@link IngestionResult#exitCode()}.
 * <p>
 * Usage: {@code ./gradlew bootRun --args='--spring.profiles.active=ingest'};
 * add {@code --devdocs.ingestion.limit=5} to ingest only the first 5 documents (smoke run).
 * <p>
 * Kept thin on purpose: it calls System.exit, so it cannot run in a test. The logic it relies on
 * ({@link IngestionService}, {@link IngestionResult#exitCode()}) is tested on its own.
 */
@Component
@Profile("ingest")
public class IngestRunner implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(IngestRunner.class);

    private final AsciidocDocumentLoader docsLoader;
    private final IssueDocumentLoader issueLoader;
    private final IngestionService ingestion;
    private final IngestionProperties props;
    private final ConfigurableApplicationContext context;

    public IngestRunner(AsciidocDocumentLoader docsLoader, IssueDocumentLoader issueLoader,
                        IngestionService ingestion, IngestionProperties props,
                        ConfigurableApplicationContext context) {
        this.docsLoader = docsLoader;
        this.issueLoader = issueLoader;
        this.ingestion = ingestion;
        this.props = props;
        this.context = context;
    }

    @Override
    public void run(String... args) {
        List<SourceDocument> documents = new ArrayList<>(docsLoader.load().documents());
        documents.addAll(issueLoader.load());
        if (props.limit() > 0 && props.limit() < documents.size()) {
            log.info("Limited to the first {} of {} documents", props.limit(), documents.size());
            documents = documents.subList(0, props.limit());
        }

        IngestionResult result = ingestion.ingestAll(documents);

        // One-shot run: shut down instead of keeping the context alive
        System.exit(SpringApplication.exit(context, result::exitCode));
    }
}
