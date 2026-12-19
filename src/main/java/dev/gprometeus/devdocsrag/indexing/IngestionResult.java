package dev.gprometeus.devdocsrag.indexing;

/**
 * Outcome of one ingestion run.
 *
 * @param ok       documents written
 * @param failed   documents skipped because of their own problem (bad vector, oversized text, constraint)
 * @param notTried documents left untouched because the run was aborted; their stored version, if any, stays
 * @param chunks   chunks written
 * @param aborted  the run stopped early because Ollama or Postgres was unreachable
 */
public record IngestionResult(int ok, int failed, int notTried, int chunks, boolean aborted) {

    public static final int EXIT_OK = 0;
    public static final int EXIT_SOME_FAILED = 1;
    public static final int EXIT_ABORTED = 2;

    /**
     * Process exit code for scripts and CI. A partial failure is still a failure. Abort wins over failed
     * documents: after an abort the index is incomplete whatever the failed count is.
     */
    public int exitCode() {
        if (aborted) {
            return EXIT_ABORTED;
        }
        return failed > 0 ? EXIT_SOME_FAILED : EXIT_OK;
    }
}
