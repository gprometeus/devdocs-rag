package dev.gprometeus.devdocsrag.ingestion;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ContentHashTest {

    @Test
    void matchesKnownSha256() {
        // FIPS 180-2 test vector for "abc"
        assertThat(ContentHash.of(doc("abc")))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @Test
    void hashesUtf8Bytes() {
        // Reference from Python: hashlib.sha256("Привет".encode()).hexdigest()
        assertThat(ContentHash.of(doc("Привет")))
                .isEqualTo("dd679c0b9fd408a04148aa7d30c9df393f67b7227f65693fffe0ed6d0f0ade59");
    }

    @Test
    void dependsOnTextOnly() {
        SourceDocument a = new SourceDocument(SourceType.DOC, "a.adoc", "https://a", "A", "v1", "same text");
        SourceDocument b = new SourceDocument(SourceType.ISSUE, "42", "https://b", "B", "v2", "same text");

        assertThat(ContentHash.of(a)).isEqualTo(ContentHash.of(b)).matches("[0-9a-f]{64}");
    }

    private static SourceDocument doc(String text) {
        return new SourceDocument(SourceType.DOC, "x.adoc", "https://x", "X", "v1", text);
    }
}
