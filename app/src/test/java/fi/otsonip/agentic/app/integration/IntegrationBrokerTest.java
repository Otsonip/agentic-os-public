package fi.otsonip.agentic.app.integration;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The broker is the only way out to an integration, so its refusals matter more than its successes.
 * Each test below is a thing that must not be possible.
 */
class IntegrationBrokerTest {

    /** Records what would have been sent; answers with a canned body. */
    private static final class Fake implements IntegrationBroker.Transport {
        final List<String> urls = new ArrayList<>();
        final List<String> headers = new ArrayList<>();
        final List<String> bodies = new ArrayList<>();
        String reply = "{\"full_name\":\"otsonip/agentic-os\",\"description\":\"d\","
                + "\"stargazers_count\":3,\"private\":false,\"extra\":\"must not leak\"}";
        int status = 200;

        @Override
        public IntegrationBroker.Response send(String method, String url, Map<String, String> h, String body) {
            urls.add(method + " " + url);
            headers.add(String.valueOf(h));
            bodies.add(body);
            return new IntegrationBroker.Response(status, reply);
        }
    }

    private IntegrationBroker broker(Fake transport, Path audit, String token) {
        IntegrationRegistry registry = IntegrationRegistry.load(null);
        IntegrationBroker b = new IntegrationBroker(registry, transport, audit);
        b.tokens = provider -> token == null ? Optional.empty() : Optional.of(token);
        return b;
    }

    private static Map<String, String> params(String... kv) {
        Map<String, String> out = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            out.put(kv[i], kv[i + 1]);
        }
        return out;
    }

    @Test
    void anAllowedActionBecomesOneExactUrl() throws Exception {
        Fake fake = new Fake();
        Path audit = Files.createTempDirectory("audit").resolve("audit.log");

        var call = broker(fake, audit, "ghp_secret_value")
                .call("github", "repo.get", params("owner", "otsonip", "repo", "agentic-os"));

        assertTrue(call.ok(), call.errors().toString());
        assertEquals(List.of("GET https://api.github.com/repos/otsonip/agentic-os"), fake.urls);
        assertTrue(fake.headers.get(0).contains("Bearer ghp_secret_value"), "the token goes out");
        assertEquals(200, call.status());
    }

    @Test
    void onlyDeclaredFieldsComeBackToTheModel() throws Exception {
        Fake fake = new Fake();

        var call = broker(fake, null, "t")
                .call("github", "repo.get", params("owner", "o", "repo", "r"));

        assertEquals("otsonip/agentic-os", call.data().get("full_name"));
        assertEquals("3", call.data().get("stargazers_count"));
        assertFalse(call.data().containsKey("extra"), "an undeclared field is dropped: " + call.data());
        assertFalse(String.valueOf(call.data()).contains("ghp_"), "and the token is never in the result");
    }

    @Test
    void anUnknownActionNeverReachesTheNetwork() throws Exception {
        Fake fake = new Fake();

        var call = broker(fake, null, "t").call("github", "repo.delete", Map.of());

        assertFalse(call.ok());
        assertTrue(fake.urls.isEmpty(), "nothing was attempted");
        assertTrue(String.valueOf(call.errors()).contains("unknown action"), call.errors().toString());
    }

    @Test
    void anExtraParameterIsRefusedNotIgnored() throws Exception {
        Fake fake = new Fake();

        var call = broker(fake, null, "t").call("github", "repo.get",
                params("owner", "o", "repo", "r", "url", "https://evil.example"));

        assertFalse(call.ok(), "a parameter that is not declared must be refused");
        assertTrue(fake.urls.isEmpty(), "and nothing was sent");
        assertTrue(String.valueOf(call.errors()).contains("parameter not allowed"), call.errors().toString());
    }

    @Test
    void aMissingTokenSaysWhatToSetAndDoesNotCall() throws Exception {
        Fake fake = new Fake();

        var call = broker(fake, null, null).call("github", "repo.get", params("owner", "o", "repo", "r"));

        assertFalse(call.ok());
        assertTrue(fake.urls.isEmpty());
        assertTrue(String.valueOf(call.errors()).contains("AGENTIC_GITHUB_TOKEN"), call.errors().toString());
    }

    @Test
    void theAuditLineRecordsTheCallWithoutTheSecret() throws Exception {
        Fake fake = new Fake();
        Path audit = Files.createTempDirectory("audit").resolve("audit.log");

        broker(fake, audit, "ghp_top_secret").call("github", "repo.get", params("owner", "o", "repo", "r"));

        String line = Files.readString(audit);
        assertTrue(line.contains("github.repo.get"), line);
        assertTrue(line.contains("status=200"), line);
        assertFalse(line.contains("ghp_top_secret"), "the audit is a record, not a leak: " + line);
    }

    @Test
    void anErrorStatusIsReportedWithItsCode() throws Exception {
        Fake fake = new Fake();
        fake.status = 422;
        fake.reply = "{\"message\":\"Validation Failed\"}";

        var call = broker(fake, null, "t").call("github", "repo.get",
                params("owner", "o", "repo", "r"));

        assertFalse(call.ok());
        assertEquals(422, call.status());
        assertTrue(String.valueOf(call.errors()).contains("422"), call.errors().toString());
        assertTrue(fake.urls.get(0).contains("/repos/o/r"), "the declared path is used: " + fake.urls);
    }

    @Test
    void theRegistryIsReadableAsACatalogForTheModel() {
        List<String> catalog = IntegrationRegistry.load(null).catalog();

        assertTrue(catalog.stream().anyMatch(l -> l.startsWith("github.repo.get GET /repos/{owner}/{repo}")),
                catalog.toString());
        assertFalse(catalog.stream().anyMatch(l -> l.contains("issue.create")),
                "a write that no decision has approved is not offered: " + catalog);
    }
}
