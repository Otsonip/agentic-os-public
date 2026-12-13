package fi.otsonip.agentic.app.llm;

import fi.otsonip.agentic.app.auth.CurrentUser;
import fi.otsonip.agentic.app.auth.KeyVault;
import fi.otsonip.agentic.app.auth.UserStore;
import fi.otsonip.agentic.app.llm.Llm.LlmException;
import fi.otsonip.agentic.app.llm.Llm.Turn;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LlmRouterTest {

    @TempDir
    Path dir;

    private ModelCatalog catalog;
    private UserStore users;
    private KeyVault vault;
    private final CurrentUser anonymous = new CurrentUser();
    private final List<String> called = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        catalog = new ModelCatalog(dir.toString(), "m1,m2,m3");
        users = new UserStore(dir.toString(), new BCryptPasswordEncoder(4));
        vault = new KeyVault(dir.toString(), "");
    }

    private Llm.Client ok(String text) {
        return new Llm.Client() {
            @Override
            public Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools) {
                return Turn.text(text);
            }

            @Override
            public String provider() {
                return "ok";
            }
        };
    }

    private Llm.Client failing(int status) {
        return new Llm.Client() {
            @Override
            public Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools) {
                throw new LlmException("boom " + status, null, status);
            }

            @Override
            public String provider() {
                return "failing";
            }
        };
    }

    private Llm.Client blankCompletion() {
        return new Llm.Client() {
            @Override
            public Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools) {
                return new Turn("   ", List.of());
            }

            @Override
            public String provider() {
                return "blank";
            }
        };
    }

    private LlmRouter router(Map<String, Llm.Client> byModel, String envKey) {
        return new LlmRouter(catalog, users, vault, anonymous, envKey, ok("stub"),
                Duration.ofMinutes(5), (model, key) -> {
                    called.add(model);
                    return byModel.getOrDefault(model, failing(429));
                });
    }

    @Test
    void failsOverOnRateLimit() {
        LlmRouter router = router(Map.of("m1", failing(429), "m2", ok("vastaus m2:lta")), "sk-test");

        Turn turn = router.chat(List.of(), List.of());

        assertEquals("vastaus m2:lta", turn.content());
        assertEquals(List.of("m1", "m2"), called);
        assertTrue(router.provider().endsWith("m2"), "the UI must show which model actually answered");
    }

    @Test
    void staleCatalogEntryFailsOver() {
        LlmRouter router = router(Map.of("m1", failing(404), "m2", ok("toinen")), "sk-test");
        assertEquals("toinen", router.chat(List.of(), List.of()).content());
    }

    @Test
    void doesNotRetryBadRequests() {
        LlmRouter router = router(Map.of("m1", failing(401)), "sk-test");

        LlmException e = assertThrows(LlmException.class, () -> router.chat(List.of(), List.of()));

        assertEquals(401, e.status());
        assertEquals(List.of("m1"), called, "a bad key fails the same way on every model");
    }

    @Test
    void reportsWhenEveryModelIsBusy() {
        LlmRouter router = router(Map.of("m1", failing(429), "m2", failing(402)), "sk-test");

        LlmException e = assertThrows(LlmException.class, () -> router.chat(List.of(), List.of()));

        assertEquals(429, e.status());
        assertEquals(List.of("m1", "m2", "m3"), called);
        assertTrue(e.getMessage().contains("m1"), "the error should name what was tried");
    }

    @Test
    void coolsDownAModelThatFailed() {
        LlmRouter router = router(Map.of("m1", failing(429), "m2", ok("ok")), "sk-test");
        router.chat(List.of(), List.of());
        called.clear();

        router.chat(List.of(), List.of());

        assertEquals(List.of("m2"), called, "a rate-limited model should be skipped while cooling down");
    }

    @Test
    void emptyCompletionCountsAsFailure() {
        LlmRouter router = router(Map.of("m1", blankCompletion(), "m2", ok("ok")), "sk-test");

        assertEquals("ok", router.chat(List.of(), List.of()).content());
    }

    @Test
    void fallsBackToStubWithoutAnyKey() {
        LlmRouter router = router(Map.of(), "");

        assertEquals("stub", router.chat(List.of(), List.of()).content());
        assertTrue(called.isEmpty(), "without a key no provider should be called");
    }

    @Test
    void usesTheUsersOwnKeyAndModel() throws Exception {
        UserStore.User u = users.create("u1", "salasana12345", null, UserStore.ROLE_USER);
        users.saveSettings(new UserStore.Settings(u.id(), "FIXED_FREE", "m3",
                vault.encrypt(u.id(), "sk-user-key"), "key1", "2026-12-01T00:00:00Z", 0, 0, null));

        CurrentUser loggedIn = new CurrentUser() {
            @Override
            public String username() {
                return "u1";
            }
        };
        Map<String, String> keysSeen = new HashMap<>();
        LlmRouter router = new LlmRouter(catalog, users, vault, loggedIn, "", ok("stub"),
                Duration.ofMinutes(5), (model, key) -> {
                    keysSeen.put(model, key);
                    return ok("ok " + model);
                });

        assertEquals("ok m3", router.chat(List.of(), List.of()).content());
        assertEquals("sk-user-key", keysSeen.get("m3"), "the per-user key must win over the environment");
        assertEquals(1, users.settings(u.id()).turns(), "a successful turn is recorded against the user");
    }

    @Test
    void aPinnedModelIsTheOnlyOneTried() throws Exception {
        UserStore.User u = users.create("u2", "salasana12345", null, UserStore.ROLE_USER);
        users.saveSettings(new UserStore.Settings(u.id(), "FIXED_FREE", "m2",
                vault.encrypt(u.id(), "sk-user-key"), "key2", "2026-12-01T00:00:00Z", 0, 0, null));
        CurrentUser loggedIn = new CurrentUser() {
            @Override
            public String username() {
                return "u2";
            }
        };
        LlmRouter router = new LlmRouter(catalog, users, vault, loggedIn, "", ok("stub"),
                Duration.ofMinutes(5), (model, key) -> {
                    called.add(model);
                    return failing(429);
                });

        assertThrows(LlmException.class, () -> router.chat(List.of(), List.of()));
        assertEquals(List.of("m2"), called,
                "a pinned model is a decision, not a hint — it must not quietly become another model");
    }

    private Llm.Client speaksThenFails() {
        return new Llm.Client() {
            @Override
            public Llm.Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools) {
                throw new LlmException("boom", null, 429);
            }

            @Override
            public Llm.Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools,
                                 java.util.function.Consumer<String> onDelta) {
                onDelta.accept("osittainen");
                throw new LlmException("cut mid-answer", null, 429);
            }

            @Override
            public String provider() {
                return "speaks";
            }
        };
    }

    @Test
    void aModelThatHasSpokenIsNotReplacedMidAnswer() {
        LlmRouter router = router(Map.of("m1", speaksThenFails(), "m2", ok("toinen vastaus")), "sk-test");
        List<String> deltas = new ArrayList<>();

        assertThrows(LlmException.class, () -> router.chat(List.of(), List.of(), deltas::add));

        assertEquals(List.of("osittainen"), deltas, "the user already read the first model's words");
        assertEquals(List.of("m1"), called,
                "appending a second model to the same bubble would be a sentence with two authors");
    }

    @Test
    void aFailoverBeforeTheFirstFragmentStillHappens() {
        LlmRouter router = router(Map.of("m1", failing(429), "m2", ok("vastaus")), "sk-test");
        List<String> deltas = new ArrayList<>();

        Turn turn = router.chat(List.of(), List.of(), deltas::add);

        assertEquals("vastaus", turn.content());
        assertEquals(List.of("vastaus"), deltas, "the default implementation hands over the whole answer once");
        assertEquals(List.of("m1", "m2"), called);
    }

    @Test
    void autoModeStillWalksTheFreeChain() {
        LlmRouter router = router(Map.of(), "sk-test");

        assertEquals(List.of("m1", "m2", "m3"), router.resolve().models(),
                "AUTO is where the chain belongs: the point there is to survive a busy endpoint");
    }
}
