package dev.gprometeus.devdocsrag.ingestion.chunking;

import dev.gprometeus.devdocsrag.ingestion.SourceDocument;
import dev.gprometeus.devdocsrag.ingestion.chunking.ChunkStatistics.Distribution;
import dev.gprometeus.devdocsrag.ingestion.chunking.ChunkStatistics.DocumentChunks;
import dev.gprometeus.devdocsrag.ingestion.docs.AsciidocDocumentLoader;
import dev.gprometeus.devdocsrag.ingestion.issue.IssueDocumentLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Chunks every doc page and issue, writes the chunks of each document to its own file
 * ({@code build/chunk-preview/<doc|issue>/<sourceId>.md}), logs chunk and path statistics, then exits.
 * <p>
 * The files make runs comparable: chunking must be deterministic, so two runs over the same input give
 * identical files, and after a change in a loader or the chunker {@code diff -r} shows exactly what moved.
 * <p>
 * Not yet deduplicated by content_hash: that step comes with the indexing pipeline.
 * <p>
 * Usage: {@code ./gradlew bootRun --args='--spring.profiles.active=preview-chunks'}
 * (no database needed, but the tokenizer file must be present: scripts/download-models.sh)
 */
@Component
@Profile("preview-chunks")
public class ChunksPreviewRunner implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(ChunksPreviewRunner.class);

    private static final Path OUTPUT_DIR = Path.of("build", "chunk-preview");
    private static final String FILE_EXTENSION = ".md";
    private static final int EXAMPLES = 5;

    // Ties broken by document and index, so the example lists are the same on every run
    private static final Comparator<Located> LONGEST_PATH_FIRST =
            Comparator.comparingInt((Located c) -> c.chunk().section().length()).reversed()
                    .thenComparing(Located::label);

    /** A chunk with the document it came from, for the example lists. */
    private record Located(SourceDocument document, Chunk chunk) {

        String label() {
            return key(document) + " #" + chunk.index();
        }
    }

    private final AsciidocDocumentLoader docsLoader;
    private final IssueDocumentLoader issueLoader;
    private final MarkdownChunker chunker;
    private final TokenCounter tokenCounter;
    private final ChunkingProperties props;
    private final ConfigurableApplicationContext context;

    public ChunksPreviewRunner(AsciidocDocumentLoader docsLoader, IssueDocumentLoader issueLoader,
                               MarkdownChunker chunker, TokenCounter tokenCounter, ChunkingProperties props,
                               ConfigurableApplicationContext context) {
        this.docsLoader = docsLoader;
        this.issueLoader = issueLoader;
        this.chunker = chunker;
        this.tokenCounter = tokenCounter;
        this.props = props;
        this.context = context;
    }

    @Override
    public void run(String... args) throws IOException {
        List<SourceDocument> documents = new ArrayList<>(docsLoader.load().documents());
        documents.addAll(issueLoader.load());

        long start = System.nanoTime();
        List<DocumentChunks> chunked = documents.stream()
                .map(doc -> new DocumentChunks(doc, chunker.chunk(doc)))
                .toList();
        long millis = (System.nanoTime() - start) / 1_000_000;

        writeChunks(chunked);
        logStatistics(chunked, millis);
        // One-shot profile: shut down instead of keeping the context alive.
        // On failure Spring Boot closes the context and exits with a non-zero code.
        System.exit(SpringApplication.exit(context));
    }

    private void writeChunks(List<DocumentChunks> chunked) throws IOException {
        // Files of documents that are no longer loaded would pass for current output
        deleteTree(OUTPUT_DIR);
        Path base = OUTPUT_DIR.toAbsolutePath().normalize();
        for (DocumentChunks entry : chunked) {
            SourceDocument doc = entry.document();
            Path file = base.resolve(doc.sourceType().name().toLowerCase(Locale.ROOT))
                    .resolve(doc.sourceId() + FILE_EXTENSION)
                    .normalize();
            // sourceId is a page path or an issue number; a ".." in it must not write outside the preview folder
            if (!file.startsWith(base)) {
                throw new IllegalStateException("sourceId escapes the preview folder: " + doc.sourceId());
            }
            Files.createDirectories(file.getParent());
            try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                for (Chunk chunk : entry.chunks()) {
                    writer.write("===== #" + chunk.index() + " | " + chunk.tokenCount() + " tokens | "
                            + chunk.section() + " =====\n");
                    writer.write(chunk.content());
                    writer.write("\n\n");
                }
            }
        }
        log.info("Chunks of {} documents written to {}", chunked.size(), base);
    }

    private void logStatistics(List<DocumentChunks> chunked, long millis) {
        ChunkStatistics stats = ChunkStatistics.of(chunked, tokenCounter, props);
        log.info("Documents: {}, chunks: {}, chunking took {} ms", stats.documents(), stats.chunks(), millis);
        log.info("Chunk tokens {}; below min-tokens ({}): {} ({}%)", format(stats.chunkTokens()),
                props.minTokens(), stats.belowMinTokens(), percent(stats.belowMinTokens(), stats.chunks()));
        log.info("Breadcrumb tokens {}; share of chunk tokens, % {}",
                format(stats.pathTokens()), format(stats.pathSharePercent()));
        log.info("Known deferred defects: path repeats the title: {} chunks, path-dominated chunks: {}",
                stats.pathRepeatsTitle(), stats.pathDominated());

        // Invariants: each of these must be 0, a non-zero number is a chunker bug
        warnIfNonZero(stats.aboveMaxTokens(), "chunks above max-tokens " + props.maxTokens());
        warnIfNonZero(stats.documentsWithoutChunks(), "documents without chunks");
        warnIfNonZero(stats.unclosedFences(), "chunks ending inside a fenced block");

        List<Located> all = chunked.stream()
                .flatMap(entry -> entry.chunks().stream().map(chunk -> new Located(entry.document(), chunk)))
                .toList();
        log.info("Longest paths: {}", examples(all.stream().sorted(LONGEST_PATH_FIRST),
                c -> c.label() + " (" + c.chunk().section().length() + " chars)"));
        log.info("Path-dominated chunks, first {}: {}", EXAMPLES, examples(
                all.stream().filter(c -> ChunkStatistics.isPathDominated(c.chunk())),
                c -> c.label() + " (" + c.chunk().tokenCount() + " tokens)"));
    }

    private static void warnIfNonZero(int count, String what) {
        if (count > 0) {
            log.warn("{}: {}", what, count);
        }
    }

    private static String format(Distribution d) {
        return "p50/p95/p99/max: " + d.p50() + "/" + d.p95() + "/" + d.p99() + "/" + d.max();
    }

    private static String percent(int part, int whole) {
        return whole == 0 ? "0" : String.format(Locale.ROOT, "%.1f", 100.0 * part / whole);
    }

    private static String examples(Stream<Located> chunks, Function<Located, String> describe) {
        return chunks.limit(EXAMPLES).map(describe).collect(Collectors.joining(", "));
    }

    private static String key(SourceDocument doc) {
        return doc.sourceType().name().toLowerCase(Locale.ROOT) + ":" + doc.sourceId();
    }

    private static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        List<Path> paths;
        try (Stream<Path> walk = Files.walk(dir)) {
            // Deepest first: a folder can be deleted only when it is empty
            paths = walk.sorted(Comparator.reverseOrder()).toList();
        }
        for (Path path : paths) {
            Files.delete(path);
        }
    }
}
