package dev.gprometeus.devdocsrag.ingestion.chunking;

import dev.gprometeus.devdocsrag.ingestion.MarkdownFences;
import dev.gprometeus.devdocsrag.ingestion.MarkdownFences.Kind;
import dev.gprometeus.devdocsrag.ingestion.SourceDocument;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Corpus-level numbers of a chunking run, for the chunk preview. Pure computation, so that the definitions
 * ("small", "path repeats the title", "path-dominated") are pinned down by unit tests, not by log reading.
 *
 * @param pathRepeatsTitle chunks whose path has an element after the first one that repeats the document title
 *                         (known deferred defect: an issue h3 equal to the title inside "## Description")
 * @param pathDominated    chunks whose body is shorter than half of the path, in characters: their vector is
 *                         mostly the path (known deferred defect)
 * @param pathSharePercent share of the path in the chunk's tokens, in percent
 */
public record ChunkStatistics(
        int documents,
        int chunks,
        int documentsWithoutChunks,
        Distribution chunkTokens,
        int aboveMaxTokens,
        int belowMinTokens,
        int unclosedFences,
        Distribution pathTokens,
        Distribution pathSharePercent,
        int pathRepeatsTitle,
        int pathDominated
) {

    /** The chunks of one document, kept with it: a list of pairs, not a map, so the order is the input order. */
    public record DocumentChunks(SourceDocument document, List<Chunk> chunks) {

        public DocumentChunks {
            Objects.requireNonNull(document, "document");
            chunks = List.copyOf(chunks);
        }
    }

    /** Nearest-rank percentiles; all zero for no values. */
    public record Distribution(int p50, int p95, int p99, int max) {

        static Distribution of(int[] values) {
            if (values.length == 0) {
                return new Distribution(0, 0, 0, 0);
            }
            int[] sorted = values.clone();
            Arrays.sort(sorted);
            return new Distribution(percentile(sorted, 50), percentile(sorted, 95), percentile(sorted, 99),
                    sorted[sorted.length - 1]);
        }

        // Nearest rank: the smallest value with at least p% of the values at or below it
        private static int percentile(int[] sorted, int p) {
            int rank = (int) Math.ceil(p / 100.0 * sorted.length);
            return sorted[Math.max(rank, 1) - 1];
        }
    }

    /** Counts the path of every chunk once with {@code tokenCounter}; everything else uses the chunk's own numbers. */
    public static ChunkStatistics of(List<DocumentChunks> documents, TokenCounter tokenCounter, ChunkingProperties props) {
        int chunkCount = documents.stream().mapToInt(d -> d.chunks().size()).sum();
        int[] chunkTokens = new int[chunkCount];
        int[] pathTokens = new int[chunkCount];
        int[] pathShare = new int[chunkCount];
        int withoutChunks = 0;
        int aboveMax = 0;
        int belowMin = 0;
        int unclosed = 0;
        int repeatsTitle = 0;
        int dominated = 0;

        int i = 0;
        for (DocumentChunks entry : documents) {
            if (entry.chunks().isEmpty()) {
                withoutChunks++;
            }
            for (Chunk chunk : entry.chunks()) {
                int path = tokenCounter.count(chunk.section());
                chunkTokens[i] = chunk.tokenCount();
                pathTokens[i] = path;
                pathShare[i] = (int) Math.round(100.0 * path / chunk.tokenCount());
                i++;
                if (chunk.tokenCount() > props.maxTokens()) {
                    aboveMax++;
                }
                if (chunk.tokenCount() < props.minTokens()) {
                    belowMin++;
                }
                if (hasUnclosedFence(chunk.content())) {
                    unclosed++;
                }
                if (pathRepeatsTitle(chunk, entry.document().title())) {
                    repeatsTitle++;
                }
                if (isPathDominated(chunk)) {
                    dominated++;
                }
            }
        }
        return new ChunkStatistics(documents.size(), chunkCount, withoutChunks, Distribution.of(chunkTokens),
                aboveMax, belowMin, unclosed, Distribution.of(pathTokens), Distribution.of(pathShare),
                repeatsTitle, dominated);
    }

    /** The content ends inside a fenced block: shown as Markdown, it would turn everything after it into code. */
    static boolean hasUnclosedFence(String content) {
        Kind last = MarkdownFences.scan(content).getLast().kind();
        return last == Kind.FENCE_OPEN || last == Kind.CODE;
    }

    /**
     * An element after the first one repeats the title, by the same rule that lets an h1 replace the title in
     * {@link MarkdownStructureParser}. The first element is skipped: it is the title or the h1 that replaced it.
     */
    static boolean pathRepeatsTitle(Chunk chunk, String title) {
        if (title == null || title.isBlank()) {
            return false;   // repeatsTitle treats a blank title as repeated by anything
        }
        List<String> path = Arrays.asList(chunk.section().split(MarkdownChunker.PATH_SEPARATOR, -1));
        return path.stream().skip(1).anyMatch(element -> MarkdownStructureParser.repeatsTitle(element, title));
    }

    /** Body shorter than half of the path, in characters. A chunk without a path prefix is never path-dominated. */
    static boolean isPathDominated(Chunk chunk) {
        String section = chunk.section();
        if (section.isBlank()) {
            return false;
        }
        int bodyLength = chunk.content().length() - section.length() - MarkdownChunker.BODY_SEPARATOR.length();
        return bodyLength < section.length() / 2;
    }
}
