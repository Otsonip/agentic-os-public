package fi.otsonip.agentic.app.llm;

import fi.otsonip.agentic.app.llm.Llm.Message;
import fi.otsonip.agentic.app.llm.Llm.ToolCall;
import fi.otsonip.agentic.app.llm.Llm.ToolSpec;
import fi.otsonip.agentic.app.llm.Llm.Turn;

import java.util.List;
import java.util.Locale;

/**
 * Deterministic stand-in for a model. Not an AI: a scripted agent that runs the exact same tool
 * protocol, so the harness, the renderer and the tests can be exercised end to end without a key.
 *
 * <p>It is labelled as a stub everywhere it surfaces (UI badge, {@code /api/state}), because a
 * demo that pretends to be a model is worse than no demo.
 */
public final class StubLlmClient implements Llm.Client {

    @Override
    public String provider() {
        return "stub·deterministinen demo";
    }

    @Override
    public Turn chat(List<Message> messages, List<ToolSpec> tools) {
        long toolResults = messages.stream().filter(m -> Llm.TOOL.equals(m.role())).count();
        String lastUser = messages.stream()
                .filter(m -> Llm.USER.equals(m.role()))
                .reduce((a, b) -> b)
                .map(Message::content)
                .orElse("")
                .toLowerCase(Locale.ROOT);

        String graphName = lastUser.contains("tuotanto") || lastUser.contains("linja")
                || lastUser.contains("factory") || lastUser.contains("product")
                ? "tuotanto" : "huoltajuus";

        if (toolResults == 0) {
            return new Turn(null, List.of(new ToolCall("stub-1", "graph.load",
                    "{\"name\":\"" + graphName + "\"}")));
        }
        if (toolResults == 1) {
            return new Turn(null, List.of(new ToolCall("stub-2", "simulate.run", "{}")));
        }
        if (toolResults == 2) {
            return new Turn(null, List.of(new ToolCall("stub-3", "ui.template",
                    "{\"name\":\"scenario\"}")));
        }
        return Turn.text("Done. The view was built from the graph **" + graphName + "**. "
                + "Move the slider — the Monte Carlo runs again with every change "
                + "and P10/P50/P90 update without a new model call.");
    }
}
