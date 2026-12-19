package dev.gprometeus.devdocsrag.indexing;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class IngestionResultTest {

    @ParameterizedTest(name = "failed={0}, aborted={1} -> exit {2}")
    @CsvSource({
            "0, false, 0",
            "3, false, 1",
            "0, true,  2",
            "3, true,  2"   // abort wins: the index is incomplete whatever the failed count is
    })
    void exitCode(int failed, boolean aborted, int expected) {
        assertThat(new IngestionResult(5, failed, 0, 10, aborted).exitCode()).isEqualTo(expected);
    }
}
