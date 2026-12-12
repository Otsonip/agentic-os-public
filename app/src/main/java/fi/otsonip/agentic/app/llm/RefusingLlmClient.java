package fi.otsonip.agentic.app.llm;

import java.util.List;

/**
 * The answer when there is no model at all.
 *
 * <p>This client exists because of a screenshot: with no API key the app used to answer with the
 * deterministic demo, and a person asking "what is this?" got a custody-process graph — plausible,
 * wrong, and impossible to tell apart from a real answer. A product that cannot answer should say
 * so, with the one sentence that fixes it.
 *
 * <p>The demo is still available; it is just no longer what you get by accident. Start with
 * {@code --agentic.llm=stub}.
 */
public final class RefusingLlmClient implements Llm.Client {

    static final String MESSAGE = "no model configured: add an API key in /settings, or start the app "
            + "with --agentic.llm=stub to use the deterministic demo.";

    @Override
    public Llm.Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools) {
        throw new Llm.LlmException(MESSAGE);
    }

    @Override
    public Llm.Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools,
                     java.util.function.Consumer<String> onDelta) {
        throw new Llm.LlmException(MESSAGE);
    }

    @Override
    public String provider() {
        return "none";
    }
}
