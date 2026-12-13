package fi.otsonip.agentic.app.ops;

import fi.otsonip.agentic.core.agent.AgentRegistry;

import java.util.Optional;

/**
 * MC3: organising the team rather than only watching it.
 *
 * <p>Three moves, and each one is a single registry call so that the board can never show a team
 * that the registry does not have: move an agent to another area, give it a budget, or retire it.
 *
 * <p>Moving keeps everything the agent has already spent and its current status. An agent that is
 * moved mid-step is still mid-step; pretending a reorganisation reset its work would make the
 * budget a lie.
 */
public final class AgentOps {

    private final AgentRegistry agents;

    public AgentOps(AgentRegistry agents) {
        this.agents = agents;
    }

    /** Re-registers under a new area, carrying status, task and spent time across. */
    public Optional<AgentRegistry.Agent> move(String id, String area) {
        return agents.get(id).map(existing ->
                agents.register(existing.id(),
                        area == null || area.isBlank() ? existing.area() : area.trim(),
                        existing.owner(), existing.budgetMillis()));
    }

    public Optional<AgentRegistry.Agent> setBudget(String id, long budgetMillis) {
        return agents.get(id).map(existing ->
                agents.register(existing.id(), existing.area(), existing.owner(), Math.max(0, budgetMillis)));
    }

    /** Removes the agent from the registry; the board stops showing it, which is the point. */
    public boolean retire(String id) {
        return agents.remove(id).isPresent();
    }
}
