package fi.otsonip.agentic.app.decision;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The decision view is generated, never hand-written: this test recomputes the hash of the source
 * documents and fails when the registry is stale. Same contract the trace compiler will use, applied
 * to the queue that drives the decision walkthrough.
 */
class DecisionsTest {

    @SuppressWarnings("unchecked")
    private Map<String, Object> registry() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/decisions.json")) {
            assertTrue(in != null, "decisions.json puuttuu: aja python tools/decisions.py");
            return new ObjectMapper().readValue(in, Map.class);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void theCommittedViewMatchesTheDocuments() throws Exception {
        Map<String, Object> root = registry();
        List<String> sources = (List<String>) root.get("sources");
        assertTrue(sources != null && !sources.isEmpty(), "sources listed");

        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (String rel : sources.stream().sorted().toList()) {
            Path file = Path.of("..").resolve(rel);
            assertTrue(Files.exists(file), "source missing: " + rel);
            // Normalise CRLF to LF before hashing: the registry is about content, and a Windows
            // checkout and a Linux checkout of the same document must agree.
            digest.update(normalise(Files.readAllBytes(file)));
        }
        assertEquals(hex(digest.digest()), root.get("contentHash"),
                "decisions.json on vanhentunut — aja python tools/decisions.py");
    }

    @Test
    @SuppressWarnings("unchecked")
    void everyDecisionCarriesAnIdTitleAndState() throws Exception {
        List<Map<String, Object>> decisions = (List<Map<String, Object>>) registry().get("decisions");
        assertTrue(decisions.size() >= 20, "the queue and the log are both read");

        Set<String> ids = new HashSet<>();
        for (Map<String, Object> d : decisions) {
            String id = String.valueOf(d.get("id"));
            assertTrue(!id.isBlank(), "id");
            assertTrue(ids.add(id), "duplicate decision id: " + id);
            assertTrue(String.valueOf(d.get("title")).length() > 3, "title for " + id);
            assertTrue(List.of("open", "decided", "proposal").contains(String.valueOf(d.get("state"))),
                    "state for " + id);
            assertTrue(String.valueOf(d.get("source")).startsWith("docs/"), "source for " + id);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    private static byte[] normalise(byte[] raw) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(raw.length);
        for (int i = 0; i < raw.length; i++) {
            // 13 and 10 are carriage return and newline. Numeric literals, because escape sequences
            // written by scripted edits kept turning into real line breaks inside the source.
            if (raw[i] == 13 && i + 1 < raw.length && raw[i + 1] == 10) {
                continue;
            }
            out.write(raw[i]);
        }
        return out.toByteArray();
    }
}
