package dev.gprometeus.devdocsrag.ingestion;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** SHA-256 of a document text as 64 lowercase hex characters: the format of the document.content_hash column. */
public final class ContentHash {

    private ContentHash() {
    }

    public static String of(SourceDocument doc) {
        try {
            // MessageDigest is not thread-safe, so a new instance per call instead of a shared field
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(doc.text().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            // Every Java platform must provide SHA-256, so this is unreachable
            throw new IllegalStateException(e);
        }
    }
}
