package fi.otsonip.agentic.app.coord;

import fi.otsonip.agentic.app.agent.AgentService;

/**
 * Runs one workflow step as a real agent turn.
 *
 * <p>Each agent gets its own session ({@code runner:<workflow>:<agent>}), so its conversation,
 * its surfaces and its tool traces are separate — exactly like two humans working in parallel.
 * The step's text is the instruction; whatever the agent answers becomes the step summary, so a
 * failed or bogus step is visible in the run report instead of silently "succeeding".
 */
public final class LlmStepHandler implements AgentRunner.Handler {

    private final AgentService agentService;
    private final int maxSummary;

    public LlmStepHandler(AgentService agentService) {
        this(agentService, 240);
    }

    public LlmStepHandler(AgentService agentService, int maxSummary) {
        this.agentService = agentService;
        this.maxSummary = maxSummary;
    }

    @Override
    public String execute(AgentRunner.StepContext context) {
        String prompt = """
                You are step "%s" (%s) of the workflow "%s".
                Do the step now: make the tool calls it needs and answer in one sentence with what you did.
                Do not ask for details and do not explain the plan — act.""".formatted(
                context.stepId(), context.title(), context.workflowId());
        String answer = agentService.chat("runner:" + context.workflowId() + ":" + context.agent(), prompt);
        String summary = answer == null ? "" : answer.replaceAll("\\s+", " ").trim();
        return summary.length() <= maxSummary ? summary : summary.substring(0, maxSummary - 1) + "…";
    }
}
