package dev.gprometeus.devdocsrag.embedding;

import dev.gprometeus.devdocsrag.ingestion.chunking.Chunk;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/** Splits chunks into embedding requests, keeping their order. */
@Component
public class EmbeddingBatcher {

    private final EmbeddingProperties props;

    public EmbeddingBatcher(EmbeddingProperties props) {
        this.props = props;
    }

    public List<List<Chunk>> split(List<Chunk> chunks) {
        List<List<Chunk>> batches = new ArrayList<>();
        List<Chunk> current = new ArrayList<>();
        int currentTokens = 0;

        for (Chunk chunk : chunks) {
            // tokenCount is already the exact count of content, the string that is embedded: no second tokenization
            int tokens = chunk.tokenCount();
            boolean wouldOverflow = current.size() == props.batchMaxItems()
                    || currentTokens + tokens > props.batchMaxTokens();
            if (wouldOverflow && !current.isEmpty()) {   // close the batch, but never an empty one
                batches.add(current);
                current = new ArrayList<>();
                currentTokens = 0;
            }
            current.add(chunk);                           // a chunk above the token limit goes alone
            currentTokens += tokens;
        }
        if (!current.isEmpty()) {
            batches.add(current);
        }
        return batches;
    }
}
