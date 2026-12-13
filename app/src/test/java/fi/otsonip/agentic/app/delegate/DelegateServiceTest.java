package fi.otsonip.agentic.app.delegate;

import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.core.agent.AgentRegistry;
import fi.otsonip.agentic.core.artifact.ArtifactStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DT2: the delegation answers before the work does, three can run at once, and the result lands
 * where the card can find it.
 */
class DelegateServiceTest {

    @TempDir
    Path dir;

    /** Answers after a pause, so "returns before the work is done" is actually observable. */
    private static Llm.Client slowClient(int millis, AtomicInteger concurrent, AtomicInteger peak) {
        return new Llm.Client() {
            @Override
            public Llm.Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools) {
                int now = concurrent.incrementAndGet();
                peak.accumulateAndGet(now, Math::max);
                try {
                    Thread.sleep(millis);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    concurrent.decrementAndGet();
                }
                return Llm.Turn.text("vastaus: " + messages.get(messages.size() - 1).content());
            }

            @Override
            public String provider() {
                return "test";
            }
        };
    }

    private DelegateService service(Llm.Client client, ExecutorService pool) {
        return new DelegateService(client, new AgentRegistry(System::currentTimeMillis, null),
                new ArtifactStore(dir.resolve("artifacts")), pool);
    }

    @Test
    void theCallReturnsBeforeTheAnswerExists() {
        AtomicInteger concurrent = new AtomicInteger();
        AtomicInteger peak = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            DelegateService delegate = service(slowClient(400, concurrent, peak), pool);

            long began = System.currentTimeMillis();
            var started = delegate.start("coder", "kirjoita testi");
            long took = System.currentTimeMillis() - began;

            assertTrue(took < 2_000, "the acceptance criterion is a return under 2 s, took " + took + " ms");
            assertEquals(DelegateService.State.RUNNING, started.state());
            assertEquals(1, delegate.running());

            waitUntil(() -> delegate.running() == 0, 5_000);
            var done = delegate.get(started.id()).orElseThrow();
            assertEquals(DelegateService.State.DONE, done.state());
            assertEquals("vastaus: kirjoita testi", done.answer());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void threeDelegationsRunAtTheSameTimeAndAllFinish() {
        AtomicInteger concurrent = new AtomicInteger();
        AtomicInteger peak = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            DelegateService delegate = service(slowClient(250, concurrent, peak), pool);

            var a = delegate.start("coder", "task a");
            var b = delegate.start("architect", "task b");
            var c = delegate.start("writer", "task c");
            assertEquals(3, delegate.running(), "all three are in flight at once");

            waitUntil(() -> delegate.running() == 0, 5_000);

            assertEquals(3, peak.get(), "and they really ran concurrently, not in a queue");
            assertEquals(List.of(DelegateService.State.DONE, DelegateService.State.DONE,
                            DelegateService.State.DONE),
                    delegate.list().stream().map(DelegateService.Delegation::state).toList(),
                    delegate.list().toString());
            assertEquals(3, delegate.list().size());
            assertTrue(delegate.get(a.id()).isPresent() && delegate.get(b.id()).isPresent()
                    && delegate.get(c.id()).isPresent());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void theAnswerBecomesAnArtifactSoTheCardIsNotTheOnlyRecord() {
        AtomicInteger concurrent = new AtomicInteger();
        AtomicInteger peak = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            ArtifactStore artifacts = new ArtifactStore(dir.resolve("artifacts"));
            DelegateService delegate = new DelegateService(slowClient(1, concurrent, peak),
                    new AgentRegistry(System::currentTimeMillis, null), artifacts, pool);

            var started = delegate.start("reviewer", "tarkista");
            waitUntil(() -> delegate.running() == 0, 5_000);

            var artifact = artifacts.latest("delegate", "reviewer.md").orElseThrow();
            assertEquals(1, artifact.version());
            assertEquals("vastaus: tarkista",
                    artifacts.read("delegate", "reviewer.md", 1).orElseThrow());
            assertNotNull(delegate.get(started.id()).orElseThrow().answer());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aFailureIsAVisibleStateNotASilentEmptyAnswer() {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Llm.Client broken = new Llm.Client() {
                @Override
                public Llm.Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools) {
                    throw new Llm.LlmException("403 FORBIDDEN", null, 403);
                }

                @Override
                public String provider() {
                    return "test";
                }
            };
            DelegateService delegate = service(broken, pool);

            var started = delegate.start("coder", "mahdoton");
            waitUntil(() -> delegate.running() == 0, 5_000);

            var failed = delegate.get(started.id()).orElseThrow();
            assertEquals(DelegateService.State.FAILED, failed.state());
            assertTrue(failed.error().contains("403"), failed.error());
        } finally {
            pool.shutdownNow();
        }
    }

    private static void waitUntil(java.util.function.BooleanSupplier condition, long millis) {
        long deadline = System.currentTimeMillis() + millis;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        throw new AssertionError("condition not met within " + millis + " ms");
    }
}
