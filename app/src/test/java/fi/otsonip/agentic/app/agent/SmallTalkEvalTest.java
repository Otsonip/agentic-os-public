package fi.otsonip.agentic.app.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.app.llm.OpenAiCompatibleLlmClient;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * The eval harness, and the first criterion it is allowed to claim: UC-01 T2 — the first answer of a
 * first-run conversation is at most three sentences and ends by offering the next step.
 *
 * <p>Two differences from every other test here, both deliberate:
 *
 * <ul>
 *   <li><b>It needs a real model</b>, so it is excluded from {@code mvn test} by tag and run with
 *       {@code mvn test -Dgroups=eval}. A model that is not pinned is a different product on every
 *       request, which is why the client pins the upstream provider as well as the model.</li>
 *   <li><b>It is run three times and all three must pass.</b> A conversational claim is probabilistic;
 *       reporting "3/3" is honest, while a single green run is a coin toss that happened to land.</li>
 * </ul>
 *
 * <p>Without a key the test fails instead of skipping: an eval that silently does not run is how a
 * green build lies.
 */
@Tag("eval")
class SmallTalkEvalTest {

    private static final String MODEL = System.getenv().getOrDefault("AGENTIC_EVAL_MODEL",
            "deepseek/deepseek-v4.1-flash-1017");
    private static final String PROVIDER = System.getenv().getOrDefault("AGENTIC_EVAL_PROVIDER", "DeepSeek");
    private static final int RUNS = 3;

    private static Llm.Client client() {
        String key = System.getenv("OPENROUTER_API_KEY");
        if (key == null || key.isBlank()) {
            fail("OPENROUTER_API_KEY is not set — an eval that silently does not run is a lie");
        }
        return new OpenAiCompatibleLlmClient(new ObjectMapper(),
                "https://openrouter.ai/api/v1", key, MODEL, PROVIDER);
    }

    /** Sentence-ish split: enough to count what a reader would count, without a parser. */
    private static int sentences(String text) {
        String cleaned = text.replaceAll("\\s+", " ").strip();
        if (cleaned.isEmpty()) {
            return 0;
        }
        String[] parts = cleaned.split("(?<=[.!?])\\s+");
        return parts.length;
    }

    @Test
    void uc01t2_theFirstAnswerIsShortAndOffersTheNextStep() {
        StringBuilder transcript = new StringBuilder();
        int passed = 0;
        for (int run = 1; run <= RUNS; run++) {
            try {
                ConversationHarness chat = ConversationHarness.withModel(client());
                String reply = chat.say("mikä tämä on?");

                int sentenceCount = sentences(reply);
                boolean offersNext = reply.strip().endsWith("?");
                transcript.append("run ").append(run).append(": sentences=").append(sentenceCount)
                        .append(" endsWithQuestion=").append(offersNext)
                        .append(" | ").append(reply.replace("\n", " ")).append('\n');

                if (sentenceCount >= 1 && sentenceCount <= 3 && offersNext) {
                    passed++;
                }
            } catch (RuntimeException e) {
                transcript.append("run ").append(run).append(": failed — ").append(e.getMessage()).append('\n');
            } catch (Exception e) {
                transcript.append("run ").append(run).append(": harness — ").append(e.getMessage()).append('\n');
            }
        }
        System.out.println("UC-01 T2 eval (" + MODEL + " via " + PROVIDER + "):\n" + transcript);

        assertTrue(passed == RUNS,
                "UC-01 T2 must hold in every run, not most of them (" + passed + "/" + RUNS + "):\n" + transcript);
    }

    @Test
    void theModelActuallyAnsweredInFinnish() throws Exception {
        ConversationHarness chat = ConversationHarness.withModel(client());
        String reply = chat.say("mikä tämä on?");
        String lower = reply.toLowerCase(Locale.ROOT);
        List<String> finnishMarkers = List.of("tämä", "on", "ei", "näyt", "halua", "voin", "kyllä");
        assertTrue(finnishMarkers.stream().anyMatch(lower::contains),
                "the answer should be in the language of the request: " + reply);
    }
}
