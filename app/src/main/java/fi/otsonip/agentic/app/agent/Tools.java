package fi.otsonip.agentic.app.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.core.coord.Claim;
import fi.otsonip.agentic.core.coord.ClaimRegistry;
import fi.otsonip.agentic.core.coord.MessageBus;
import fi.otsonip.agentic.app.render.Bindings;
import fi.otsonip.agentic.app.render.SurfaceFactory;
import fi.otsonip.agentic.core.graph.ProcessGraph;
import fi.otsonip.agentic.core.protocol.UiProtocol.Component;
import fi.otsonip.agentic.core.protocol.UiProtocol.Patch;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.registry.UiValidator;
import fi.otsonip.agentic.core.sandbox.Sandbox;
import fi.otsonip.agentic.core.sandbox.WorkspaceFs;
import fi.otsonip.agentic.core.sim.SimulationEngine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The tool contract handed to the model.
 *
 * <p>Every capability the agent has is one entry here. There is no ambient authority: a model can
 * only do what a tool allows, every argument is validated before use, and every result is a JSON
 * string that goes back into the conversation.
 *
 * <p>Failure is a first-class result: a rejected surface returns {@code {"ok":false,"errors":[…]}
 * so the model can repair it in the next turn instead of the user seeing a broken screen.
 */
public final class Tools {

    private final ObjectMapper mapper;
    private final ComponentRegistry registry;
    private final UiValidator validator;
    private final SimulationEngine engine;
    private final Map<String, ProcessGraph> demoGraphs;
    private final WorkspaceFs workspace;
    private final Coordinator coordinator;
    private final fi.otsonip.agentic.app.governance.Governance governance;
    /** DT2: null in tests that do not care about delegation. */
    private final fi.otsonip.agentic.app.delegate.DelegateService delegates;
    /** DT5: null in tests that do not care about memory across sessions. */
    private final fi.otsonip.agentic.core.memory.Memory memory;
    /** W5.1: null when no sandbox is configured — and then the sandbox tools are not offered at all. */
    public fi.otsonip.agentic.core.sandbox.Sandbox sandbox;
    /** Pre-baked dependencies: requests are data, approval writes the lockfile, a rebuild installs. */
    public fi.otsonip.agentic.core.sandbox.SandboxDeps sandboxDeps;

    /**
     * Progressive disclosure: when true the prompt carries only the always-on handles plus whatever the
     * model has searched out this session. Default false so the change is opt-in and nothing silently
     * loses a tool it was relying on.
     */
    public boolean progressiveTools;
    /** FR-0048: the ledger, so the agent can propose from numbers instead of opinion. */
    public fi.otsonip.agentic.app.state.Db opsDb;

    /** The repository's own procedures, indexed by description; loaded only when asked. */
    private fi.otsonip.agentic.core.skill.SkillLibrary skills =
            fi.otsonip.agentic.core.skill.SkillLibrary.empty();
    /** Which tools are always in the list: the handles for finding the rest, and the one that draws. */
    private static final java.util.Set<String> ALWAYS = java.util.Set.of(
            "search.tools", "plan.scope", "ui.render", "report.draft", "self.status", "self.describe",
            "self.view");
    private fi.otsonip.agentic.core.tool.ToolIndex toolIndex;
    /** What the product knows about itself; null in tests that do not exercise self-description. */
    private final SelfKnowledge self;
    /** Null until wired: without a store the tool is not offered at all, so it cannot half-work. */
    private fi.otsonip.agentic.app.report.ReportStore reports;
    /** Null until wired: without a broker there is no way to reach an integration at all. */
    private fi.otsonip.agentic.app.integration.IntegrationBroker integrations;
    /** 17 sections of three acts, shipped with the jar; there is no legal network call at query time. */
    private final fi.otsonip.agentic.core.legal.LegalLibrary legal =
            fi.otsonip.agentic.core.legal.LegalLibrary.bundled();
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(Tools.class);

    /** Tests and offline tools: no version history, no persistence, no budgets. */
    public Tools(ObjectMapper mapper, ComponentRegistry registry, UiValidator validator,
                 SimulationEngine engine, Map<String, ProcessGraph> demoGraphs, WorkspaceFs workspace,
                 Coordinator coordinator) {
        this(mapper, registry, validator, engine, demoGraphs, workspace, coordinator, null);
    }

    public Tools(ObjectMapper mapper, ComponentRegistry registry, UiValidator validator,
                 SimulationEngine engine, Map<String, ProcessGraph> demoGraphs, WorkspaceFs workspace,
                 Coordinator coordinator, fi.otsonip.agentic.app.governance.Governance governance) {
        this(mapper, registry, validator, engine, demoGraphs, workspace, coordinator, governance, null);
    }

    public Tools(ObjectMapper mapper, ComponentRegistry registry, UiValidator validator,
                 SimulationEngine engine, Map<String, ProcessGraph> demoGraphs, WorkspaceFs workspace,
                 Coordinator coordinator, fi.otsonip.agentic.app.governance.Governance governance,
                 fi.otsonip.agentic.app.delegate.DelegateService delegates) {
        this(mapper, registry, validator, engine, demoGraphs, workspace, coordinator, governance, delegates, null);
    }

    public Tools(ObjectMapper mapper, ComponentRegistry registry, UiValidator validator,
                 SimulationEngine engine, Map<String, ProcessGraph> demoGraphs, WorkspaceFs workspace,
                 Coordinator coordinator, fi.otsonip.agentic.app.governance.Governance governance,
                 fi.otsonip.agentic.app.delegate.DelegateService delegates,
                 fi.otsonip.agentic.core.memory.Memory memory) {
        this(mapper, registry, validator, engine, demoGraphs, workspace, coordinator, governance,
                delegates, memory, null);
    }

    public Tools(ObjectMapper mapper, ComponentRegistry registry, UiValidator validator,
                 SimulationEngine engine, Map<String, ProcessGraph> demoGraphs, WorkspaceFs workspace,
                 Coordinator coordinator, fi.otsonip.agentic.app.governance.Governance governance,
                 fi.otsonip.agentic.app.delegate.DelegateService delegates,
                 fi.otsonip.agentic.core.memory.Memory memory, SelfKnowledge self) {
        this.mapper = mapper;
        this.registry = registry;
        this.validator = validator;
        this.engine = engine;
        this.demoGraphs = Map.copyOf(demoGraphs);
        this.workspace = workspace;
        this.coordinator = coordinator;
        this.governance = governance;
        this.delegates = delegates;
        this.memory = memory;
        this.self = self;
    }

    public Map<String, ProcessGraph> demoGraphs() {
        return demoGraphs;
    }

    /** Wiring hook for the report store; returns this so the bean definition stays one expression. */
    public Tools reportStore(fi.otsonip.agentic.app.report.ReportStore store) {
        this.reports = store;
        return this;
    }

    /** Wiring hook for the integration broker; no broker, no integration tools. */
    public Tools integrations(fi.otsonip.agentic.app.integration.IntegrationBroker broker) {
        this.integrations = broker;
        return this;
    }

    public List<Llm.ToolSpec> specs() {
        List<Llm.ToolSpec> out = new ArrayList<>();
        out.add(new Llm.ToolSpec("search.tools",
                "Finds the tools this session does not carry in its list yet. Ask in plain words what you "
                        + "want to do; the answer names the matching tools with their arguments, and they "
                        + "become callable on your next turn. Search before saying you cannot do something.",
                Map.of("type", "object",
                        "properties", Map.of(
                                "query", Map.of("type", "string", "maxLength", 300),
                                "limit", Map.of("type", "integer", "minimum", 1, "maximum", 8)),
                        "required", List.of("query"))));
        out.add(new Llm.ToolSpec("ui.judge",
                "Reads the current surface as a tree and answers with numbers: unreachable components, "
                        + "dangling children, cycles, empty containers, depth, fan-out, text length and "
                        + "blocks that repeat identically. Use it after rendering and before saying the "
                        + "view is done. It cannot see pixels; margins and collisions need the browser.",
                Map.of("type", "object",
                        "properties", Map.of("minText", Map.of("type", "integer", "minimum", 80,
                                "maximum", 20000)))));
        out.add(new Llm.ToolSpec("graph.load",
                "Latches a named demo process graph as the active model. Use this before simulating.",
                Map.of("type", "object",
                        "properties", Map.of("name", Map.of("type", "string",
                                "enum", new ArrayList<>(demoGraphs.keySet()))),
                        "required", List.of("name"))));
        out.add(new Llm.ToolSpec("graph.write",
                "Replaces the active process graph with a JSON graph you author (domain-agnostic).",
                Map.of("type", "object",
                        "properties", Map.of("graph", Map.of("type", "object")),
                        "required", List.of("graph"))));
        out.add(new Llm.ToolSpec("simulate.run",
                "Runs the deterministic Monte-Carlo simulation on the active graph and returns P10/P50/P90.",
                Map.of("type", "object",
                        "properties", Map.of(
                                "iterations", Map.of("type", "integer", "minimum", 100, "maximum", 200000),
                                "seed", Map.of("type", "integer")))));
        out.add(new Llm.ToolSpec("ui.render",
                "Renders a complete surface. Components are validated against the component library.",
                Map.of("type", "object",
                        "properties", Map.of("surface", Map.of("type", "object")),
                        "required", List.of("surface"))));
        out.add(new Llm.ToolSpec("ui.patch",
                "Applies ops (add/replace/set_props/set_children/remove) to the current surface.",
                Map.of("type", "object",
                        "properties", Map.of("ops", Map.of("type", "array")),
                        "required", List.of("ops"))));
        out.add(new Llm.ToolSpec("trace.export",
                "Writes the compiled trace into the workspace as json or markdown, with its hash. "
                        + "Refuses when the trace has a broken citation.",
                Map.of("type", "object",
                        "properties", Map.of(
                                "format", Map.of("enum", List.of("json", "md")),
                                "path", Map.of("type", "string", "maxLength", 160)))));
        out.add(new Llm.ToolSpec("scene.fromGraph",
                "Builds the 3D scene of the active graph (topology = graph, height = criticality), "
                        + "stores it, and returns its id. Use when the space is the process itself.",
                Map.of("type", "object",
                        "properties", Map.of("id", Map.of("type", "string", "maxLength", 64)))));
        out.add(new Llm.ToolSpec("scene.emit",
                "Stores an authored 3D scene and returns its id. The scene is validated as data; "
                        + "GET /api/scene/{id} serves exactly what was stored.",
                Map.of("type", "object",
                        "properties", Map.of("scene", Map.of("type", "object")),
                        "required", List.of("scene"))));
        out.add(new Llm.ToolSpec("decide.record",
                "Records a decision into docs/FEATURES.md: removes it from the queue and appends a dated "
                        + "line to the log. Idempotent per (id, day); refuses unknown ids.",
                Map.of("type", "object",
                        "properties", Map.of(
                                "id", Map.of("type", "string", "maxLength", 16),
                                "option", Map.of("type", "string", "maxLength", 200),
                                "why", Map.of("type", "string", "maxLength", 300)),
                        "required", List.of("id", "option"))));
        out.add(new Llm.ToolSpec("ui.time_travel",
                "Reads the history of a generated view: list versions, diff two of them, or check one out. "
                        + "Returns facts only — no HTML, no model prose.",
                Map.of("type", "object",
                        "properties", Map.of(
                                "action", Map.of("type", "string", "enum", List.of("list", "diff", "checkout")),
                                "viewId", Map.of("type", "string", "maxLength", 120),
                                "version", Map.of("type", "integer", "minimum", 1),
                                "from", Map.of("type", "integer", "minimum", 1),
                                "to", Map.of("type", "integer", "minimum", 1),
                                "mode", Map.of("type", "string", "enum", List.of("preserve_matching", "reset"))),
                        "required", List.of("action"))));
        out.add(new Llm.ToolSpec("ui.template",
                "Renders a built-in surface template for the active graph. Templates: scenario.",
                Map.of("type", "object",
                        "properties", Map.of("name", Map.of("type", "string", "enum", List.of("scenario"))))));
        out.add(new Llm.ToolSpec("ui.lua",
                "Renders a view from a sandboxed Lua module: the module returns a table with "
                        + "build(ctx) -> {root, components}. Use it only when the JSON tools cannot "
                        + "express the shape or its logic; everything it produces is validated like "
                        + "any other surface.",
                Map.of("type", "object",
                        "properties", Map.of(
                                "reason", Map.of("type", "string", "maxLength", 120),
                                "source", Map.of("type", "string", "maxLength", 20000)),
                        "required", List.of("source"))));
        out.add(new Llm.ToolSpec("legal.search",
                "Searches the bundled Finnish statutes (17 sections of three acts on child custody) and "
                        + "renders the result in whichever form the presentation rules choose — cards, "
                        + "split, tree, timeline, table or report. Every quote is verbatim and carries a "
                        + "Finlex address. Use this instead of describing law from memory.",
                Map.of("type", "object", "properties", Map.of(
                        "query", Map.of("type", "string", "maxLength", 200),
                        "limit", Map.of("type", "integer", "minimum", 1, "maximum", 40),
                        "form", Map.of("type", "string",
                                "enum", List.of("cards", "split", "tree", "timeline", "table", "report"))),
                        "required", List.of("query"))));
        out.add(new Llm.ToolSpec("ui.test",
                "Checks the current surface for failures a model cannot see: placeholders left in, "
                        + "empty text or values, unresolved $bindings, dead buttons, charts without "
                        + "series. Returns {passed, findings[]}.",
                Map.of("type", "object", "properties", Map.of())));
        out.add(new Llm.ToolSpec("view.set",
                "Switches the projection of the current surface: \"2d\" (flat composition) or \"3d\" "
                        + "(spatial scene). Components that declare both projections re-render from the same data.",
                Map.of("type", "object",
                        "properties", Map.of("mode", Map.of("type", "string", "enum", List.of("2d", "3d"))),
                        "required", List.of("mode"))));
        out.add(new Llm.ToolSpec("claim.acquire",
                "Takes a lease on an area so no other agent can write it. Areas: graph:<id>, "
                        + "surface:<id>, file:<path>. Returns a fence token; keep it for release.",
                Map.of("type", "object",
                        "properties", Map.of(
                                "area", Map.of("type", "string", "maxLength", 200),
                                "mode", Map.of("type", "string", "enum", List.of("exclusive", "shared")),
                                "ttlSeconds", Map.of("type", "integer", "minimum", 5, "maximum", 3600)),
                        "required", List.of("area"))));
        out.add(new Llm.ToolSpec("claim.release",
                "Releases a lease you hold. Requires the fence you were given.",
                Map.of("type", "object",
                        "properties", Map.of("area", Map.of("type", "string"),
                                "fence", Map.of("type", "integer")),
                        "required", List.of("area", "fence"))));
        out.add(new Llm.ToolSpec("msg.send",
                "Sends a typed message to another agent (or \"*\" to broadcast).",
                Map.of("type", "object",
                        "properties", Map.of(
                                "to", Map.of("type", "string", "maxLength", 80),
                                "topic", Map.of("type", "string", "maxLength", 120),
                                "kind", Map.of("type", "string", "enum", List.of("request", "response", "notify")),
                                "correlationId", Map.of("type", "string", "maxLength", 80),
                                "payload", Map.of("type", "string", "maxLength", 4000)),
                        "required", List.of("to", "topic"))));
        out.add(new Llm.ToolSpec("msg.inbox",
                "Drains your mailbox and returns the messages addressed to you, oldest first.",
                Map.of("type", "object", "properties", Map.of())));
        out.add(new Llm.ToolSpec("coord.status",
                "Current leases, agents and recent messages — use before touching shared areas.",
                Map.of("type", "object", "properties", Map.of())));
        out.add(new Llm.ToolSpec("ui.describe_components",
                "Returns the full component library: ids, categories and props JSON Schemas.",
                Map.of("type", "object", "properties", Map.of())));
        out.add(new Llm.ToolSpec("self.status",
                "What this system can do right now: the tools it offers, component types, demo graphs, "
                        + "bundled law and the limits that are real. Use it instead of guessing what you are.",
                Map.of("type", "object", "properties", Map.of())));
        out.add(new Llm.ToolSpec("host.fs.write",
                "Writes a UTF-8 text file into the harness workspace on this host. This is not a container: a running sandbox has its own files and its own tools.",
                Map.of("type", "object",
                        "properties", Map.of("path", Map.of("type", "string"),
                                "content", Map.of("type", "string")),
                        "required", List.of("path", "content"))));
        out.add(new Llm.ToolSpec("host.fs.read",
                "Reads a text file from the harness workspace on this host (not from inside a sandbox).",
                Map.of("type", "object",
                        "properties", Map.of("path", Map.of("type", "string")),
                        "required", List.of("path"))));
        out.add(new Llm.ToolSpec("self.view",
                "Draws the system describing itself: loads the built-in \"architecture\" or "
                        + "\"lifecycle\" graph, simulates it and renders the standard view. Use this "
                        + "when the person asks to SEE what this is, instead of loading a demo graph.",
                Map.of("type", "object",
                        "properties", Map.of("which", Map.of("type", "string",
                                "enum", List.of("architecture", "lifecycle"))),
                        "required", List.of("which"))));
        if (reports != null) {
            // The agent's way of saying "I am stuck". The situation is attached by the tool, not by
            // the model: a model asked to describe its failure would describe it wrongly.
            out.add(new Llm.ToolSpec("report.file",
                    "File a bug or feature report when you cannot finish the task. The conversation,"
                            + " the tool trace and the session state are attached automatically, so"
                            + " the body can be one short sentence.",
                    Map.of("type", "object",
                            "properties", Map.of(
                                    "kind", Map.of("type", "string",
                                            "enum", List.of("bug", "feature", "question")),
                                    "title", Map.of("type", "string"),
                                    "body", Map.of("type", "string"),
                                    "area", Map.of("type", "string")),
                            "required", List.of("kind", "title"))));
            // W1.4: the draft is the model's half of an interactive report. It fills the fields the
            // person would fill; nothing is stored until the person approves it through report.file.
            out.add(new Llm.ToolSpec("report.draft",
                    "Fill a bug/feature/question draft without filing it. Use this when a person is about "
                            + "to report something: the fields are proposed, the person sees and approves "
                            + "them, and only then does anything reach the queue.",
                    Map.of("type", "object",
                            "properties", Map.of(
                                    "kind", Map.of("type", "string",
                                            "enum", List.of("bug", "feature", "question")),
                                    "title", Map.of("type", "string"),
                                    "body", Map.of("type", "string"),
                                    "area", Map.of("type", "string")),
                            "required", List.of("kind", "title"))));
        }
        if (integrations != null) {
            Map<String, Object> intSchema = Map.of("type", "object",
                    "properties", Map.of(
                            "provider", Map.of("type", "string"),
                            "action", Map.of("type", "string"),
                            "params", Map.of("type", "object")),
                    "required", List.of("provider", "action"));
            out.add(new Llm.ToolSpec("int.read",
                    "Read from a declared integration (GET actions only). The token stays in the"
                            + " harness; you choose provider, action and the declared parameters.",
                    intSchema));
            out.add(new Llm.ToolSpec("int.write",
                    "Write to a declared integration (POST/PATCH actions only). Requires a human"
                            + " confirmation of the action in the conversation.",
                    intSchema));
        }
        out.add(new Llm.ToolSpec("plan.scope",
                "Check whether a change is small enough to start: list the files you intend to touch."
                        + " Returns ok | split | too_big with the areas you would cross and a batching"
                        + " proposal. Call it before a multi-file change, and show a split to the user"
                        + " before writing.",
                Map.of("type", "object",
                        "properties", Map.of(
                                "request", Map.of("type", "string"),
                                "files", Map.of("type", "array",
                                        "items", Map.of("type", "string"))),
                        "required", List.of("files"))));
        out.add(new Llm.ToolSpec("self.describe",
                "What this system is, what it can do, what it will not claim, and which views it can "
                        + "offer of itself. Use it instead of guessing about yourself.",
                Map.of("type", "object", "properties", Map.of())));
        out.add(new Llm.ToolSpec("memory.previous",
                "Where the last session stopped: its topic and the last turns, from disk. Use it when "
                        + "the person says 'jatketaan' or refers to something from before this session.",
                Map.of("type", "object", "properties", Map.of())));
        out.add(new Llm.ToolSpec("search.skills",
                "Finds the repository's own procedures (how to run tests, how egress is shaped, how "
                        + "surfaces are judged). Descriptions are searchable; the body arrives only when "
                        + "you load one. Search here before inventing a workflow.",
                Map.of("type", "object",
                        "properties", Map.of(
                                "query", Map.of("type", "string", "maxLength", 200),
                                "limit", Map.of("type", "integer", "minimum", 1, "maximum", 6)),
                        "required", List.of("query"))));
        out.add(new Llm.ToolSpec("skill.load",
                "Loads one skill's body by name. Read it before acting; it is the repository's own "
                        + "written-down procedure, not a suggestion.",
                Map.of("type", "object",
                        "properties", Map.of("name", Map.of("type", "string", "maxLength", 80)),
                        "required", List.of("name"))));
        out.add(new Llm.ToolSpec("search.memory",
                "Searches earlier sessions' transcripts for a phrase or topic and answers with short "
                        + "quotes and where they came from. The memory is not in your prompt; this is how "
                        + "you reach it — search before asking the person to repeat themselves.",
                Map.of("type", "object",
                        "properties", Map.of(
                                "query", Map.of("type", "string", "maxLength", 200),
                                "limit", Map.of("type", "integer", "minimum", 1, "maximum", 8)),
                        "required", List.of("query"))));
        out.add(new Llm.ToolSpec("ops.propose",
                "Reads the efficiency ledger and drafts one proposal with the numbers behind it: which "
                        + "tool fails, in which class, and what would change it. It changes nothing — the "
                        + "draft must be filed by a person.",
                Map.of("type", "object", "properties", Map.of())));
        out.add(new Llm.ToolSpec("report.link",
                "Records which feature a filed report produced, so that 'where did this come from' has an "
                        + "answer later. The link lives beside the report, not in the register.",
                Map.of("type", "object",
                        "properties", Map.of(
                                "report", Map.of("type", "string", "maxLength", 40),
                                "feature", Map.of("type", "string", "maxLength", 12)),
                        "required", List.of("report", "feature"))));
        out.add(new Llm.ToolSpec("agent.delegate",
                "Hands a task to another role and returns at once with a handle. The answer arrives "
                        + "as an artifact and on the delegation card; do not wait for it in the same turn.",
                Map.of("type", "object",
                        "properties", Map.of("role", Map.of("type", "string"),
                                "task", Map.of("type", "string")),
                        "required", List.of("role", "task"))));
        out.add(new Llm.ToolSpec("agent.delegations",
                "The delegations started so far: role, task, state and the answer when it is done.",
                Map.of("type", "object", "properties", Map.of())));
        out.add(new Llm.ToolSpec("host.fs.list",
                "Lists files in the harness workspace on this host (not inside a sandbox).",
                Map.of("type", "object",
                        "properties", Map.of("path", Map.of("type", "string")))));
        if (sandbox != null) {
            out.add(new Llm.ToolSpec("sandbox.exec",
                    "Runs a shell command inside the sandbox container, in /work, and returns exit code, "
                            + "stdout and stderr. The container has no network unless one was configured, "
                            + "no write access outside /work, and is killed at the timeout.",
                    Map.of("type", "object",
                            "properties", Map.of(
                                    "command", Map.of("type", "string"),
                                    "timeoutSeconds", Map.of("type", "integer")),
                            "required", List.of("command"))));
            out.add(new Llm.ToolSpec("sandbox.fs.write",
                    "Writes a UTF-8 file into the sandbox workspace, which the container sees as /work.",
                    Map.of("type", "object",
                            "properties", Map.of("path", Map.of("type", "string"),
                                    "content", Map.of("type", "string")),
                            "required", List.of("path", "content"))));
            out.add(new Llm.ToolSpec("sandbox.fs.read",
                    "Reads a text file from the sandbox workspace (what the container sees as /work).",
                    Map.of("type", "object",
                            "properties", Map.of("path", Map.of("type", "string")),
                            "required", List.of("path"))));
            if (sandboxDeps != null) {
                out.add(new Llm.ToolSpec("sandbox.deps.request",
                        "Ask for a dependency to be added to the sandbox image. This queues a request for a "
                                + "person to approve: nothing is installed, and the running container does not "
                                + "change. Say why you need it — the reason is what gets reviewed.",
                        Map.of("type", "object",
                                "properties", Map.of(
                                        "package", Map.of("type", "string"),
                                        "version", Map.of("type", "string"),
                                        "reason", Map.of("type", "string")),
                                "required", List.of("package", "reason"))));
            }
            out.add(new Llm.ToolSpec("sandbox.fs.list",
                    "Lists files in the sandbox workspace.",
                    Map.of("type", "object",
                            "properties", Map.of("path", Map.of("type", "string")))));
        }
        return out;
    }

    /**
     * One valid call per tool, for the repair loop. Written by hand rather than generated: an
     * example is the shortest correct sentence about a tool, and a generator would produce the
     * schema again — which the model already has and already ignored.
     */
    private static final Map<String, String> EXAMPLES = Map.ofEntries(
            Map.entry("graph.load", "{\"name\":\"huoltajuus\"}"),
            Map.entry("graph.write", "{\"name\":\"oma\",\"nodes\":[{\"id\":\"a\",\"title\":\"Alku\","
                    + "\"meanDays\":5,\"sdDays\":1}]}"),
            Map.entry("simulate.run", "{}"),
            Map.entry("ui.template", "{\"name\":\"scenario\"}"),
            Map.entry("ui.render", "{\"surface\":{\"schemaVersion\":\"1.0\",\"surfaceId\":\"s1\","
                    + "\"root\":\"root\",\"components\":{\"root\":{\"id\":\"root\",\"type\":\"Text\","
                    + "\"props\":{\"value\":\"hei\"},\"children\":[]}}}}"),
            Map.entry("host.fs.write", "{\"path\":\"muistiinpano.md\",\"content\":\"# Otsikko\"}"),
            Map.entry("host.fs.read", "{\"path\":\"muistiinpano.md\"}"),
            Map.entry("host.fs.list", "{\"path\":\".\"}"),
            Map.entry("agent.delegate", "{\"role\":\"coder\",\"task\":\"kirjoita testi\"}"),
            Map.entry("msg.send", "{\"to\":\"coder\",\"topic\":\"task\",\"payload\":\"start\"}"),
            Map.entry("self.status", "{}"));

    /** The example for a tool, or an empty object when there is no example yet. */
    public String example(String tool) {
        return EXAMPLES.getOrDefault(tool, "{}");
    }

    /** The argument names a tool accepts, for a correction that says what to change. */
    public String argumentNames(String tool) {
        for (Llm.ToolSpec spec : specs()) {
            if (spec.name().equals(tool)) {
                Object props = spec.parameters().get("properties");
                if (props instanceof Map<?, ?> map) {
                    return String.join(", ", map.keySet().stream().map(String::valueOf).toList());
                }
                return "(no arguments)";
            }
        }
        return "(unknown tool)";
    }

    /** Executes one tool call and returns the JSON result fed back to the model. */
    public String execute(AgentSession session, Llm.ToolCall call) {
        long started = System.nanoTime();
        // Irreversible tools are a property of the tool, not a sentence in a package: refused here unless this
        // installation has enabled them, whatever the caller believed it was allowed to do.
        String irreversible = fi.otsonip.agentic.core.policy.Irreversible.refusal(call.name(),
                Boolean.parseBoolean(System.getProperty("agentic.irreversible", System.getenv().getOrDefault("AGENTIC_IRREVERSIBLE", "false"))));
        if (irreversible != null) {
            audit(session, call, "DENY", irreversible, "irreversible", false, started);
            return fail(List.of(irreversible));
        }
        String evidence = evidenceRefusal(session, call);
        if (evidence != null) {
            audit(session, call, "DENY", evidence, "evidence", false, started);
            return fail(List.of(evidence));
        }
        if (governance != null && governance.guard() != null) {
            var gate = governance.guard().check(session.agentId(), call.name(), System.currentTimeMillis());
            if (gate.denied()) {
                audit(session, call, "DENY", gate.reason(), gate.budget(), false, started);
                return fail(List.of(gate.reason()));
            }
        }
        String result;
        try {
            JsonNode args = Llm.parseOrEmpty(mapper, call.arguments());
            result = switch (call.name()) {
                case "graph.load" -> loadGraph(session, args.path("name").asText());
                case "graph.write" -> writeGraph(session, args.path("graph"));
                case "simulate.run" -> simulate(session, args);
                case "ui.render" -> renderSurface(session, args.path("surface"));
                case "ui.patch" -> patchSurface(session, args.path("ops"));
                case "ui.template" -> template(session, args.path("name").asText("scenario"));
                case "ui.time_travel" -> timeTravel(session, args);
                case "decide.record" -> decideRecord(session, args);
                case "scene.emit" -> sceneEmit(args);
                case "scene.fromGraph" -> sceneFromGraph(session, args);
                case "trace.export" -> traceExport(args);
                case "ui.lua" -> luaSurface(session, args);
                case "ui.test" -> testSurface(session);
                case "legal.search" -> legalSearch(session, args);
                case "view.set" -> setView(session, args.path("mode").asText("2d"));
                case "claim.acquire" -> claimAcquire(session, args);
                case "claim.release" -> claimRelease(session, args);
                case "msg.send" -> msgSend(session, args);
                case "msg.inbox" -> msgInbox(session);
                case "coord.status" -> coordStatus();
                case "ui.describe_components" -> ok(Map.of("library", registry.describe()),
                        "component library");
                case "self.status" -> selfStatus();
                case "agent.delegate" -> delegate(args);
                case "memory.previous" -> previousSession(session);
                case "search.memory" -> searchMemory(session, args);
                case "search.skills" -> searchSkills(args);
                case "skill.load" -> loadSkill(args);
                case "self.describe" -> describeSelf();
                case "report.file" -> fileReport(session, args);
                case "report.draft" -> draftReport(args);
                case "report.link" -> linkReport(args);
                case "ops.propose" -> proposeFromLedger();
                case "search.tools" -> searchTools(session, args);
                case "ui.judge" -> judgeSurface(session, args);
                case "plan.scope" -> planScope(args);
                case "int.read" -> integrationCall(args, true);
                case "int.write" -> integrationCall(args, false);
                case "self.view" -> selfView(session, args.path("which").asText("architecture"));
                case "agent.delegations" -> delegations();
                case "host.fs.write" -> fsWrite(session, args);
                case "host.fs.read" -> fsRead(session, args);
                case "host.fs.list" -> fsList(args);
                case "sandbox.exec" -> sandboxExec(session, args);
                case "sandbox.deps.request" -> sandboxDepsRequest(session, args);
                case "sandbox.fs.write" -> sandboxFsWrite(session, args);
                case "sandbox.fs.read" -> sandboxFsRead(args);
                case "sandbox.fs.list" -> sandboxFsList(args);
                default -> fail(List.of("unknown tool: " + call.name()));
            };
        } catch (WorkspaceFs.SandboxException e) {
            audit(session, call, "ALLOW", "sandbox: " + e.getMessage(), false, started);
            return fail(List.of("sandbox: " + e.getMessage()));
        } catch (Exception e) {
            audit(session, call, "ALLOW", e.getClass().getSimpleName() + ": " + e.getMessage(), false, started);
            return fail(List.of(e.getClass().getSimpleName() + ": " + e.getMessage()));
        }
        audit(session, call, "ALLOW", null, result.contains("\"ok\":true"), started);
        return result;
    }

    /** Starts the budget for one request. Called by the agent loop at the top of a turn. */
    public void beginTurn(AgentSession session) {
        if (governance != null && governance.guard() != null) {
            governance.guard().beginTurn(session.agentId(), System.currentTimeMillis());
        }
    }

    /**
     * A write has to say what it is based on. Default is every write ({@code agentic.evidence=all}); an installation
     * that finds it too heavy narrows it to irreversible tools, and the ledger records which mode was in force
     * through the reason.
     */
    private String evidenceRefusal(AgentSession session, Llm.ToolCall call) {
        return evidenceRefusalFor(call.name(), call.arguments(), evidenceMode, !session.untrusted().isEmpty());
    }

    /**
     * The boundary itself, in a form a test can call without building a whole Tools: a write tool with no claim,
     * or with a claim whose evidence is the producer's own word, is refused here and nowhere else.
     */
    static String evidenceRefusalFor(String tool, String argumentsJson,
                                     fi.otsonip.agentic.core.policy.EvidenceRule.Mode mode) {
        return evidenceRefusalFor(tool, argumentsJson, mode, false);
    }

    static String evidenceRefusalFor(String tool, String argumentsJson,
                                     fi.otsonip.agentic.core.policy.EvidenceRule.Mode mode, boolean tainted) {
        // A tool is in scope if it writes, or if it cannot be undone: `integration.call` is not a write tool and
        // still leaves the machine, which is exactly the case the irreversible rule exists for.
        boolean writes = fi.otsonip.agentic.core.policy.PolicyGuard.Policy.defaultWrites().contains(tool);
        boolean irreversible = fi.otsonip.agentic.core.policy.Irreversible.isIrreversible(tool);
        if (!writes && !irreversible) {
            return null;
        }
        if (mode == fi.otsonip.agentic.core.policy.EvidenceRule.Mode.IRREVERSIBLE && !irreversible) {
            return null;
        }
        var args = Llm.parseOrEmpty(new com.fasterxml.jackson.databind.ObjectMapper(), argumentsJson);
        java.util.List<fi.otsonip.agentic.core.policy.EvidenceRule.Evidence> evidence = new java.util.ArrayList<>();
        for (var e : args.path("evidence")) {
            evidence.add(new fi.otsonip.agentic.core.policy.EvidenceRule.Evidence(
                    e.path("kind").asText(""), e.path("ref").asText(""), e.path("hash").asText("")));
        }
        return fi.otsonip.agentic.core.policy.EvidenceRule.refusal(tool,
                args.path("claim").asText(""), evidence, mode, tainted);
    }

    /** Read once: a setting that changes mid-run would make two halves of one turn follow different rules. */
    private static volatile fi.otsonip.agentic.core.policy.EvidenceRule.Mode evidenceMode =
            fi.otsonip.agentic.core.policy.EvidenceRule.Mode.parse(
                    System.getProperty("agentic.evidence", System.getenv().getOrDefault("AGENTIC_EVIDENCE", "all")));

    /** Tests only: the suite's other tests predate the rule, so they run narrowed and this one widens it. */
    static void evidenceModeForTest(fi.otsonip.agentic.core.policy.EvidenceRule.Mode mode) {
        evidenceMode = mode;
    }

    private void audit(AgentSession session, Llm.ToolCall call, String decision, String reason,
                       boolean ok, long startedNanos) {
        audit(session, call, decision, reason, "", ok, startedNanos);
    }

    private void audit(AgentSession session, Llm.ToolCall call, String decision, String reason, String budget,
                       boolean ok, long startedNanos) {
        if (governance == null || governance.audit() == null) {
            return;
        }
        long ms = Math.max(0, (System.nanoTime() - startedNanos) / 1_000_000);
        // Provenance, second half: a call made after the session read a file names the file. A write that cannot
        // say what it had seen is a write nobody can trace back to the sentence that caused it.
        String sources = String.join(",", session.untrusted());
        governance.audit().record(session.userId(), session.id(), session.agentId(),
                call.name(), decision, reason, budget, ok, ms, call.arguments(), sources);
    }

    private String loadGraph(AgentSession session, String name) {
        ProcessGraph g = demoGraphs.get(name);
        if (g == null) {
            return fail(List.of("no such graph: " + name + " (available: " + demoGraphs.keySet() + ")"));
        }
        session.graph(g);
        session.overrides().clear();
        session.result(null);
        return ok(Map.of("graphId", g.id(), "title", String.valueOf(g.title()),
                "nodes", g.nodes().size(), "unit", g.unit()), "loaded graph " + g.id());
    }

    private String writeGraph(AgentSession session, JsonNode node) throws Exception {
        ProcessGraph g = mapper.treeToValue(node, ProcessGraph.class);
        var validation = fi.otsonip.agentic.core.graph.GraphValidator.validate(g);
        if (!validation.ok()) {
            return fail(validation.errors());
        }
        String conflict = guard(session, "graph:" + g.id());
        if (conflict != null) {
            return conflict;
        }
        session.graph(g);
        session.overrides().clear();
        session.result(null);
        return ok(Map.of("graphId", g.id(), "nodes", g.nodes().size()), "graph accepted");
    }

    private String simulate(AgentSession session, JsonNode args) {
        if (session.graph() == null) {
            return fail(List.of("no active graph: call graph.load or graph.write first"));
        }
        // A picture of this system has no duration distribution: simulating it would produce P10/P50
        // and a histogram for something that was never a process. Refusing here is what keeps a map
        // a map even when the model reaches for the familiar scenario recipe.
        if (self != null && self.structureOnly(session.graph().id())) {
            return fail(List.of("graph '" + session.graph().id() + "' is a structure map, not a process "
                    + "to sample — do not simulate it. Use self.view {\"which\":\""
                    + session.graph().id() + "\"} to draw it."));
        }
        int iterations = args.hasNonNull("iterations") ? args.get("iterations").asInt() : session.iterations();
        long seed = args.hasNonNull("seed") ? args.get("seed").asLong() : session.seed();
        session.iterations(iterations);
        session.seed(seed);
        SimulationEngine.Result r = engine.run(session.graph(), session.overrides(),
                new SimulationEngine.Config(iterations, seed, null));
        session.result(r);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("seed", r.seed());
        payload.put("iterations", r.iterations());
        payload.put("unit", r.unit());
        payload.put("p10", SurfaceFactory.round(r.project().p10()));
        payload.put("p50", SurfaceFactory.round(r.project().p50()));
        payload.put("p90", SurfaceFactory.round(r.project().p90()));
        payload.put("latencyMicros", SurfaceFactory.round(r.latencyMicros()));
        payload.put("criticalPath", r.criticalPath());
        payload.put("bottlenecks", r.bottlenecks());
        payload.put("cost", r.expectedCost());
        return ok(payload, "simulated");
    }

    private String renderSurface(AgentSession session, JsonNode node) throws Exception {
        Surface surface = mapper.treeToValue(node, Surface.class);
        var errors = surfaceErrors(session, surface);
        if (errors != null) {
            return fail(errors);
        }
        // Surfaces are session-local state, so the area is scoped by agent: two users working on
        // the same graph must not fight over their own screens. Shared resources (files, graphs)
        // are the ones that need cross-agent arbitration.
        String conflict = guard(session, "surface:" + session.agentId() + "/" + surface.surfaceId());
        if (conflict != null) {
            return conflict;
        }
        session.surface(surface);
        recordVersion(session, surface, "ui.render");
        return ok(Map.of("components", surface.components().size(), "root", String.valueOf(surface.root())),
                "surface rendered");
    }

    /**
     * Validation that matches the renderer: a surface is accepted if it is well-formed either as
     * written (literal props) or once its bindings are resolved (array/number props that only exist
     * at render time). Errors from the resolved form win because they describe what would actually
     * be drawn.
     */
    private java.util.List<String> surfaceErrors(AgentSession session, Surface surface) {
        var raw = validator.validate(surface);
        if (raw.ok()) {
            return null;
        }
        var resolved = validator.validate(rendered(session, surface));
        return resolved.ok() ? null : resolved.errors();
    }

    /**
     * The surface as it will actually be rendered: bindings resolved against the current
     * simulation. The stored surface stays raw, which is what keeps what-if sliders live.
     */
    private Surface rendered(AgentSession session, Surface surface) {
        if (session.result() == null || surface == null || surface.components().isEmpty()) {
            return surface;
        }
        Bindings bindings = SurfaceFactory.bindings(session.result());
        Map<String, Component> resolved = new LinkedHashMap<>();
        for (Map.Entry<String, Component> e : surface.components().entrySet()) {
            Component c = e.getValue();
            if (c == null) {
                continue;
            }
            Object props = bindings.resolve(c.props());
            @SuppressWarnings("unchecked")
            Map<String, Object> mapped = props instanceof Map<?, ?> m
                    ? (Map<String, Object>) m : c.props();
            resolved.put(e.getKey(), new Component(c.id(), c.type(), mapped, c.children()));
        }
        return new Surface(surface.schemaVersion(), surface.surfaceId(), surface.root(), resolved);
    }

    private String patchSurface(AgentSession session, JsonNode ops) throws Exception {
        String conflict = guard(session, "surface:" + session.agentId() + "/"
                + session.surface().surfaceId());
        if (conflict != null) {
            return conflict;
        }
        Patch patch = new Patch(session.surface().surfaceId(), mapper.convertValue(ops,
                mapper.getTypeFactory().constructCollectionType(List.class,
                        fi.otsonip.agentic.core.protocol.UiProtocol.Op.class)));
        Surface next = session.surface().apply(patch);
        var errors = surfaceErrors(session, next);
        if (errors != null) {
            return fail(errors);
        }
        session.surface(next);
        recordVersion(session, next, "ui.patch");
        return ok(Map.of("components", next.components().size()), "surface patched");
    }

    /**
     * The trace as a file in the workspace. No clock, no ordering by hash map: the same documents
     * must produce the same bytes, otherwise the export cannot be diffed.
     */
    private String traceExport(JsonNode args) {
        if (workspace == null) {
            return fail(List.of("no workspace in this mode"));
        }
        if (!Boolean.parseBoolean(System.getProperty("agentic.trace.enabled", "true"))) {
            return fail(List.of("trace is disabled (agentic.trace.enabled=false)"));
        }
        String format = args.path("format").asText("json");
        if (!"json".equals(format) && !"md".equals(format)) {
            return fail(List.of("format must be json or md"));
        }
        java.nio.file.Path root = java.nio.file.Path.of(System.getProperty("agentic.trace.root", "."));
        var model = new fi.otsonip.agentic.core.trace.TraceCompiler(root)
                .compile(fi.otsonip.agentic.app.render.TraceFactory.SOURCES);
        String path = args.path("path").asText("");
        if (path.isBlank()) {
            path = "trace/" + (model.artifacts().isEmpty() ? "trace" : "coordination") + "." + format;
        }
        String content = "json".equals(format)
                ? fi.otsonip.agentic.core.trace.TraceExport.json(model)
                : fi.otsonip.agentic.core.trace.TraceExport.markdown(model);
        try {
            workspace.write(path, content);
        } catch (RuntimeException e) {
            return fail(List.of("could not write " + path + ": " + e.getMessage()));
        }
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("path", path);
        out.put("hash", fi.otsonip.agentic.core.trace.TraceCompiler.hash(model));
        out.put("artifacts", model.artifacts().size());
        out.put("gaps", model.gaps().size());
        return ok(out, "trace exported to " + path);
    }

    /**
     * The graph is not re-authored for 3D, it is re-projected — so this tool takes no geometry at
     * all. Height carries criticality, the floor carries depth, and the topology is the graph's.
     */
    private String sceneFromGraph(AgentSession session, JsonNode args) {
        if (session.graph() == null || session.result() == null) {
            return fail(List.of("no graph or simulation: call graph.load and simulate.run first"));
        }
        String id = args.path("id").asText("");
        if (id.isBlank()) {
            id = slug(session.graph().id()) + "-3d";
        }
        if (!fi.otsonip.agentic.app.state.SceneFiles.isValidId(id)) {
            return fail(List.of("scene id must be a slug (a-z, 0-9, . _ -), got: '" + id + "'"));
        }
        Bindings bindings = SurfaceFactory.bindings(session.result());
        Map<String, Double> crit = numbers(bindings.all().get("criticality"));
        Map<String, Double> p50 = numbers(bindings.all().get("p50"));
        var built = fi.otsonip.agentic.core.scene.SceneFromGraph.of(session.graph(), crit, p50);
        var model = new fi.otsonip.agentic.core.scene.Scene.Model(id, built.title(),
                built.nodes(), built.camera(), built.up(), built.unit());
        try {
            fi.otsonip.agentic.app.state.SceneFiles.save(
                    fi.otsonip.agentic.app.state.SceneFiles.root(), id, model);
        } catch (java.io.IOException e) {
            return fail(List.of("could not store scene: " + e.getMessage()));
        }
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("sceneId", id);
        out.put("nodes", model.nodes().size());
        return ok(out, "scene " + id + " built from " + session.graph().id());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Double> numbers(Object value) {
        Map<String, Double> out = new java.util.LinkedHashMap<>();
        if (value instanceof Map<?, ?> m) {
            for (var e : m.entrySet()) {
                if (e.getValue() instanceof Number n) {
                    out.put(String.valueOf(e.getKey()), n.doubleValue());
                }
            }
        }
        return out;
    }

    private static String slug(String raw) {
        String s = raw == null ? "" : raw.toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-").replaceAll("(^-+|-+$)", "");
        return s.isBlank() ? "scene" : s.substring(0, Math.min(48, s.length()));
    }

    /**
     * Stores a scene the model authored. The id is the handle a viewer uses, so it is a filename
     * and nothing else: a scene id may not contain a path, and an unknown shape is refused here
     * rather than rendered later.
     */
    private String sceneEmit(JsonNode args) {
        JsonNode scene = args.path("scene");
        if (!scene.isObject()) {
            return fail(List.of("scene must be a JSON object"));
        }
        fi.otsonip.agentic.core.scene.Scene.Model model;
        try {
            model = fi.otsonip.agentic.core.scene.SceneJson.read(scene);
        } catch (IllegalArgumentException e) {
            return fail(List.of(e.getMessage()));
        }
        if (!fi.otsonip.agentic.app.state.SceneFiles.isValidId(model.id())) {
            return fail(List.of("scene.id must be a slug (a-z, 0-9, . _ -), got: '" + model.id() + "'"));
        }
        if (model.nodes().isEmpty()) {
            return fail(List.of("scene has no nodes"));
        }
        try {
            fi.otsonip.agentic.app.state.SceneFiles.save(
                    fi.otsonip.agentic.app.state.SceneFiles.root(), model.id(), model);
        } catch (java.io.IOException e) {
            return fail(List.of("could not store scene: " + e.getMessage()));
        }
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("sceneId", model.id());
        out.put("nodes", model.nodes().size());
        out.put("camera", Map.of("yaw", model.camera().yaw(), "pitch", model.camera().pitch(),
                "zoom", model.camera().zoom()));
        return ok(out, "scene " + model.id() + " stored");
    }

    /**
     * Writes a decision into the document that owns it. The tool is the only path by which the
     * agent may change the queue — and it can only move a row that already exists.
     */
    /** FR-0048: measure → propose → a person decides. The tool stops at "propose". */
    private String proposeFromLedger() {
        if (opsDb == null) {
            return fail(List.of("no ledger is configured (agentic.data-dir)"));
        }
        var draft = new fi.otsonip.agentic.app.ops.Proposal().draft(opsDb);
        if (draft.empty()) {
            return ok(Map.of("empty", true, "note", "the ledger has no finding worth a draft"),
                    "nothing to propose: the numbers are quiet");
        }
        // The draft is recorded so that "nobody acted on it" is visible as a number, not as a silence.
        fi.otsonip.agentic.app.ops.ProposalLedger.drafted(opsDb, java.time.Instant.now(), "agent",
                draft.title(), draft.evidence().size());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("title", draft.title());
        payload.put("body", draft.body());
        payload.put("evidence", draft.evidence());
        payload.put("changed", false);
        return ok(payload, "drafted a proposal from " + draft.evidence().size() + " measurement(s); nothing was changed");
    }

    /** FR-0038: the report names the feature it produced; the register stays free of runtime data. */
    private String linkReport(JsonNode args) {
        if (reports == null) {
            return fail(List.of("no report store is configured"));
        }
        String reportId = args.path("report").asText("").trim();
        String feature = args.path("feature").asText("").trim();
        if (reports.find(reportId).isEmpty()) {
            return fail(List.of("no report " + reportId));
        }
        try {
            var links = new fi.otsonip.agentic.app.report.ReportLinks(reports.directory())
                    .add(reportId, feature);
            return ok(Map.of("report", reportId, "features", links),
                    reportId + " produced " + String.join(", ", links));
        } catch (IllegalArgumentException e) {
            return fail(List.of(e.getMessage()));
        } catch (java.io.IOException e) {
            return fail(List.of("could not write the link: " + e.getMessage()));
        }
    }

    private String decideRecord(AgentSession session, JsonNode args) {
        java.nio.file.Path docs = java.nio.file.Path.of(
                System.getProperty("agentic.docs-dir", "docs"));
        var log = new fi.otsonip.agentic.app.decision.DecisionLog(docs.resolve("FEATURES.md"));
        var result = log.record(args.path("id").asText(""), args.path("option").asText(""),
                args.path("why").asText(""), session.userId(), java.time.LocalDate.now());
        if (!result.ok()) {
            return fail(List.of(result.message()));
        }
        Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("id", args.path("id").asText(""));
        payload.put("already", result.already());
        return ok(payload, result.message());
    }

    /**
     * Time travel for the model: the same facts the browser bar shows, so the agent and the human
     * read the same history. Returns data, never a rendered surface.
     */
    private String timeTravel(AgentSession session, JsonNode args) {
        if (governance == null || governance.versions() == null) {
            return fail(List.of("no version history in this mode (offline/test tools)"));
        }
        if (session.userId() == null) {
            return fail(List.of("time travel needs a signed-in user"));
        }
        String action = args.path("action").asText("list");
        String viewId = args.path("viewId").asText("");
        if (viewId.isBlank()) {
            var current = session.surface();
            if (current == null || current.surfaceId() == null || current.surfaceId().isBlank()) {
                return fail(List.of("viewId is required when no surface has been rendered yet"));
            }
            viewId = current.surfaceId();
        }
        try {
            var versions = governance.versions();
            switch (action) {
                case "list" -> {
                    var window = versions.window(session.userId(), viewId).orElse(null);
                    if (window == null) {
                        return fail(List.of("no versions for view " + viewId));
                    }
                    List<Map<String, Object>> items = new ArrayList<>();
                    for (var v : window.versions()) {
                        Map<String, Object> item = new java.util.LinkedHashMap<>();
                        item.put("version", v.version());
                        item.put("parent", v.parentVersion());
                        item.put("author", v.author() == null ? null : v.author().type());
                        item.put("reason", v.reason());
                        item.put("components", v.surface() == null ? 0 : v.surface().components().size());
                        item.put("createdAt", String.valueOf(v.createdAt()));
                        items.add(item);
                    }
                    Map<String, Object> out = new java.util.LinkedHashMap<>();
                    out.put("viewId", viewId);
                    out.put("active", window.activeVersion());
                    out.put("head", window.headVersion());
                    out.put("revision", window.revision());
                    out.put("lineage", lineage(window));
                    out.put("versions", items);
                    return ok(out, "history for " + viewId);
                }
                case "diff" -> {
                    int from = args.path("from").asInt(0);
                    int to = args.path("to").asInt(0);
                    List<Map<String, Object>> entries = new ArrayList<>();
                    for (var e : versions.diff(session.userId(), viewId, from, to)) {
                        Map<String, Object> item = new java.util.LinkedHashMap<>();
                        item.put("change", e.change().name());
                        item.put("symbol", e.symbol());
                        item.put("componentId", e.componentId());
                        item.put("detail", e.detail());
                        entries.add(item);
                    }
                    var window = versions.window(session.userId(), viewId).orElse(null);
                    String fingerprintFrom = window == null ? null
                            : window.version(from).map(v -> v.inputFingerprint()).orElse(null);
                    String fingerprintTo = window == null ? null
                            : window.version(to).map(v -> v.inputFingerprint()).orElse(null);
                    Map<String, Object> out = new java.util.LinkedHashMap<>();
                    out.put("from", from);
                    out.put("to", to);
                    out.put("input", inputVerdict(fingerprintFrom, fingerprintTo));
                    out.put("entries", entries);
                    return ok(out, entries.size() + " changes");
                }
                case "checkout" -> {
                    int version = args.path("version").asInt(0);
                    var transfer = "reset".equalsIgnoreCase(args.path("mode").asText("preserve_matching"))
                            ? fi.otsonip.agentic.core.version.UiVersionManager.StateTransfer.RESET
                            : fi.otsonip.agentic.core.version.UiVersionManager.StateTransfer.PRESERVE_MATCHING;
                    var window = versions.checkout(session.userId(), viewId, version, transfer);
                    Map<String, Object> out = new java.util.LinkedHashMap<>();
                    out.put("active", window.activeVersion());
                    out.put("head", window.headVersion());
                    out.put("revision", window.revision());
                    out.put("restoredFields", window.state().size());
                    return ok(out, "checked out v" + version);
                }
                default -> {
                    return fail(List.of("unknown action: " + action));
                }
            }
        } catch (IllegalArgumentException e) {
            return fail(List.of(e.getMessage() == null ? "time travel failed" : e.getMessage()));
        }
    }

    /**
     * Did the numbers change because the input changed? "unknown" is an honest answer for versions
     * recorded before the fingerprint existed, and for views that were never simulated.
     */
    private static String inputVerdict(String from, String to) {
        if (from == null || to == null) {
            return "unknown";
        }
        return from.equals(to) ? "same" : "changed";
    }

    /** Active version back to its root, oldest first; a DAG walk, bounded for safety. */
    private static List<Integer> lineage(fi.otsonip.agentic.core.version.UiVersionManager.Window window) {
        Map<Integer, Integer> parents = new java.util.HashMap<>();
        for (var v : window.versions()) {
            parents.put(v.version(), v.parentVersion());
        }
        List<Integer> out = new ArrayList<>();
        Integer cursor = window.activeVersion();
        while (cursor != null && parents.containsKey(cursor) && out.size() < 64) {
            out.add(0, cursor);
            cursor = parents.get(cursor);
        }
        return out;
    }

    /**
     * Best effort by contract: a timeline entry is worth having, never worth failing a turn over.
     * Background runs have no user, and the store may be unwritable — both simply mean no entry.
     */
    private int recordVersion(AgentSession session, Surface surface, String reason) {
        return recordVersion(session, surface, reason, null);
    }

    private int recordVersion(AgentSession session, Surface surface, String reason, String luaSource) {
        if (governance == null || governance.versions() == null || surface == null || session.userId() == null) {
            return 0;
        }
        try {
            var window = governance.versions().record(session.userId(), surface.surfaceId(), surface, reason,
                    null, luaSource, fingerprint(session));
            return window == null ? 0 : window.activeVersion();
        } catch (RuntimeException e) {
            log.warn("could not record {} for {}: {}", reason, surface.surfaceId(), e.toString());
            return 0;
        }
    }

    /**
     * What the numbers were computed from, or null when nothing was simulated yet. A version without
     * a fingerprint says "only the view changed"; one with it can explain why the numbers moved.
     */
    private String fingerprint(AgentSession session) {
        if (session.graph() == null || session.result() == null) {
            return null;
        }
        try {
            return fi.otsonip.agentic.core.version.InputFingerprint.of(session.graph(),
                    session.result().seed(), session.result().iterations(), session.overrides());
        } catch (RuntimeException e) {
            log.warn("could not fingerprint input: {}", e.toString());
            return null;
        }
    }

    /**
     * The second door: a Lua module builds the same Surface the JSON tools would. Everything after
     * the sandbox is shared — same validator, same recorder, same renderer.
     */
    private String luaSurface(AgentSession session, JsonNode args) {
        String source = args.path("source").asText("");
        var built = new fi.otsonip.agentic.core.gen.lua.LuaSurfaceProducer()
                .build(session.surface().surfaceId(), source, session.overrides());
        if (!built.ok()) {
            return fail(built.errors());
        }
        Surface surface = built.surface();
        var errors = surfaceErrors(session, surface);
        if (errors != null) {
            return fail(errors);
        }
        session.surface(surface);
        int version = recordVersion(session, surface, "ui.lua", source);
        return ok(Map.of("components", surface.components().size(), "version", version),
                "lua surface rendered");
    }

    /**
     * The deterministic test harness: render the current surface exactly as the browser would and
     * report what a model otherwise cannot see (placeholders, empty values, dead buttons, unresolved
     * bindings). Geometry needs a real DOM and is not claimed here.
     */
    private String testSurface(AgentSession session) {
        Surface surface = session.surface();
        if (surface == null || surface.components().isEmpty()) {
            return fail(List.of("nothing to test: the surface is empty"));
        }
        Bindings bindings = session.result() == null ? Bindings.empty() : SurfaceFactory.bindings(session.result());
        String html = new fi.otsonip.agentic.app.render.UiRenderer()
                .render(surface, fi.otsonip.agentic.app.render.UiRenderer.Context.of(bindings, session.locale()));
        var report = fi.otsonip.agentic.app.render.SurfaceCheck.check(surface, html, bindings);
        return ok(Map.of(
                "passed", report.passed(),
                "findings", report.asList(),
                "components", surface.components().size()), report.summary());
    }

    /**
     * Legal search: the corpus decides the hits, the rules decide the form. The model names the
     * question; it does not get to pick which of the six surfaces the answer deserves unless it says
     * so explicitly, and even then the surface goes through the validator like any other.
     */
    private String legalSearch(AgentSession session, JsonNode args) {
        String query = args.path("query").asText("").strip();
        if (query.isEmpty()) {
            return fail(List.of("query is required"));
        }
        int limit = args.hasNonNull("limit") ? Math.max(1, Math.min(40, args.get("limit").asInt())) : 10;
        fi.otsonip.agentic.core.legal.LegalForm form = null;
        if (args.hasNonNull("form")) {
            try {
                form = fi.otsonip.agentic.core.legal.LegalForm.valueOf(
                        args.get("form").asText().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return fail(List.of("unknown form: " + args.get("form").asText()));
            }
        }
        List<fi.otsonip.agentic.core.legal.LegalLibrary.Hit> hits = legal.search(query, limit);
        if (hits.isEmpty()) {
            return fail(List.of("no statute in the corpus matches \"" + query + "\""));
        }
        var presentation = fi.otsonip.agentic.core.legal.LegalPresenter.present(query, hits, form);
        var errors = surfaceErrors(session, presentation.surface());
        if (errors != null) {
            return fail(errors);
        }
        session.surface(presentation.surface());
        int version = recordVersion(session, presentation.surface(), "legal.search");
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("form", presentation.form().slug());
        payload.put("label", presentation.form().label());
        payload.put("reason", presentation.reason());
        payload.put("hits", hits.size());
        payload.put("acts", fi.otsonip.agentic.core.legal.LegalForm.acts(hits));
        payload.put("surfaceId", presentation.surface().surfaceId());
        payload.put("version", version);
        List<Map<String, Object>> refs = new ArrayList<>();
        for (var h : hits) {
            refs.add(Map.of(
                    "locator", h.statute().locator(),
                    "title", h.statute().title(),
                    "url", h.statute().url()));
        }
        payload.put("statutes", refs);
        return ok(payload, "rendered " + presentation.form().slug() + ": " + presentation.reason());
    }

    private String template(AgentSession session, String name) {
        if ("scenario".equals(name) && session.graph() != null
                && self != null && self.structureOnly(session.graph().id())) {
            return fail(List.of("the scenario template simulates; graph '" + session.graph().id()
                    + "' is a structure map. Use self.view {\"which\":\"" + session.graph().id()
                    + "\"} — it draws nodes and connections with no numbers."));
        }
        if ("trace".equals(name)) {
            if (!Boolean.parseBoolean(System.getProperty("agentic.trace.enabled", "true"))) {
                return fail(List.of("trace is disabled (agentic.trace.enabled=false)"));
            }
            java.nio.file.Path root = java.nio.file.Path.of(System.getProperty("agentic.trace.root", "."));
            try {
                var model = new fi.otsonip.agentic.core.trace.TraceCompiler(root)
                        .compile(fi.otsonip.agentic.app.render.TraceFactory.SOURCES);
                Surface built = fi.otsonip.agentic.app.render.TraceFactory.surface(model);
                session.surface(built);
                recordVersion(session, built, "ui.template");
                return ok(Map.of("template", "trace", "artifacts", model.artifacts().size(),
                        "gaps", model.gaps().size()), "trace rendered");
            } catch (IllegalArgumentException e) {
                return fail(List.of(e.getMessage()));
            }
        }
        if ("decision".equals(name)) {
            try {
                Surface built = fi.otsonip.agentic.app.render.DecisionFactory.surface();
                session.surface(built);
                recordVersion(session, built, "ui.template");
                return ok(Map.of("template", "decision"), "decision view rendered");
            } catch (IllegalStateException e) {
                return fail(List.of(e.getMessage()));
            }
        }
        if (session.graph() == null) {
            return fail(List.of("no active graph: call graph.load first"));
        }
        if ("map".equals(name)) {
            // A structure map needs no simulation: there is nothing to measure in a layer diagram,
            // and inventing percentiles for one is exactly the mistake the scenario template made.
            Surface map = fi.otsonip.agentic.app.render.SurfaceFactory.map(session.graph());
            session.surface(map);
            recordVersion(session, map, "ui.template");
            return ok(Map.of("template", "map", "graph", session.graph().id()), "map rendered");
        }
        if (session.result() == null) {
            return fail(List.of("no simulation yet: call simulate.run first"));
        }
        if (!"scenario".equals(name)) {
            return fail(List.of("unknown template: " + name));
        }
        Surface built = SurfaceFactory.scenario(session.graph(), session.result());
        session.surface(built);
        recordVersion(session, built, "ui.template");
        return ok(Map.of("template", "scenario"), "template rendered");
    }

    private String setView(AgentSession session, String mode) {
        if (!"2d".equals(mode) && !"3d".equals(mode)) {
            return fail(List.of("mode must be '2d' or '3d', got: " + mode));
        }
        session.viewMode(mode);
        return ok(Map.of("mode", mode), "view set to " + mode);
    }

    /**
     * W5.x: a dependency request is a queue entry, not an install. The tool cannot write the lockfile and
     * cannot rebuild an image; a person decides, and the build consumes the result.
     */
    private String sandboxDepsRequest(AgentSession session, JsonNode args) {
        if (sandboxDeps == null) {
            return fail(List.of("no sandbox image is configured: set agentic.sandbox.image"));
        }
        String pkg = args.path("package").asText("").trim();
        String version = args.path("version").asText("latest").trim();
        String reason = args.path("reason").asText("").trim();
        if (pkg.isBlank()) {
            return fail(List.of("package is required"));
        }
        if (reason.isBlank()) {
            return fail(List.of("reason is required: it is what the person reviews"));
        }
        try {
            var request = sandboxDeps.request(pkg, version, reason, "agent:" + session.agentId());
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("id", request.id());
            data.put("package", request.packageName());
            data.put("version", request.version());
            data.put("state", request.state().name().toLowerCase());
            data.put("installed", false);
            return ok(data, "requested " + request.packageName() + "==" + request.version()
                    + " (id " + request.id() + ") — queued for approval; the running sandbox is unchanged");
        } catch (java.io.IOException e) {
            return fail(List.of("could not record the request: " + e.getMessage()));
        }
    }

    /** W5.2: one command, one container, one timeout. Nothing survives the call. */
    private String sandboxExec(AgentSession session, JsonNode args) {
        if (sandbox == null) {
            return fail(List.of("no sandbox is configured: set agentic.sandbox.image"));
        }
        String command = args.path("command").asText("");
        if (command.isBlank()) {
            return fail(List.of("missing parameter: command"));
        }
        String conflict = guard(session, "sandbox:" + command);
        if (conflict != null) {
            return conflict;
        }
        int timeout = args.path("timeoutSeconds").asInt(120);
        Sandbox.Outcome outcome = sandbox.exec(command, timeout);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("exit", outcome.exit());
        data.put("stdout", outcome.stdout());
        data.put("stderr", outcome.stderr());
        data.put("ms", outcome.ms());
        String summary = outcome.ok() ? "exit 0" : "exit " + outcome.exit();
        return ok(data, summary);
    }

    private String sandboxFsWrite(AgentSession session, JsonNode args) {
        if (sandbox == null) {
            return fail(List.of("no sandbox is configured: set agentic.sandbox.image"));
        }
        String conflict = guard(session, "sandbox:file:" + args.path("path").asText());
        if (conflict != null) {
            return conflict;
        }
        sandbox.files().write(args.path("path").asText(), args.path("content").asText(""));
        return ok(Map.of("path", args.path("path").asText(), "where", "/work"), "written in the sandbox");
    }

    private String sandboxFsRead(JsonNode args) {
        if (sandbox == null) {
            return fail(List.of("no sandbox is configured: set agentic.sandbox.image"));
        }
        return ok(Map.of("path", args.path("path").asText(),
                "content", sandbox.files().read(args.path("path").asText())), "read from the sandbox");
    }

    private String sandboxFsList(JsonNode args) {
        if (sandbox == null) {
            return fail(List.of("no sandbox is configured: set agentic.sandbox.image"));
        }
        return ok(Map.of("path", args.path("path").asText("."),
                "files", sandbox.files().list(args.path("path").asText("."))), "listed");
    }

    private String fsWrite(AgentSession session, JsonNode args) {
        requireWorkspace();
        String conflict = guard(session, "file:" + args.path("path").asText());
        if (conflict != null) {
            return conflict;
        }
        workspace.write(args.path("path").asText(), args.path("content").asText(""));
        return ok(Map.of("path", args.path("path").asText(), "bytes",
                args.path("content").asText("").length()), "written");
    }

    private String fsRead(AgentSession session, JsonNode args) {
        requireWorkspace();
        String path = args.path("path").asText();
        if (!workspace.exists(path)) {
            return fail(List.of("no such file: " + path));
        }
        // A file the agent reads is content nobody in this system vouches for: it can contain instructions.
        session.sawUntrusted("sandbox:" + path);
        return ok(Map.of("path", path, "content", workspace.read(path)), "read");
    }

    private String fsList(JsonNode args) {
        requireWorkspace();
        return ok(Map.of("entries", workspace.list(args.path("path").asText("."))), "listed");
    }

    // ------------------------------------------------------------------ coordination

    /**
     * The write gate. Every mutating tool goes through this before it touches anything.
     * Returns a failure payload when another agent owns the area, {@code null} when the write
     * may proceed.
     */
    private String guard(AgentSession session, String area) {
        try {
            coordinator.guard(area, session.agentId());
            return null;
        } catch (ClaimRegistry.ClaimConflictException e) {
            return fail(List.of("konflikti: " + e.getMessage(),
                    "wait or choose another area; do not retry at the same instant"));
        }
    }

    private String claimAcquire(AgentSession session, JsonNode args) {
        String area = args.path("area").asText();
        if (area.isBlank()) {
            return fail(List.of("area is required"));
        }
        Claim.Mode mode = "shared".equalsIgnoreCase(args.path("mode").asText(""))
                ? Claim.Mode.SHARED : Claim.Mode.EXCLUSIVE;
        long ttl = args.hasNonNull("ttlSeconds")
                ? Math.max(5, args.get("ttlSeconds").asLong()) * 1000L
                : ClaimRegistry.DEFAULT_TTL_MILLIS;
        try {
            Claim c = coordinator.claim(area, session.agentId(), mode, ttl);
            return ok(Map.of("area", c.area(), "owner", c.owner(),
                    "mode", c.mode().name().toLowerCase(Locale.ROOT),
                    "fence", c.fence(),
                    "ttlSeconds", Math.max(0, (c.expiresAt() - System.currentTimeMillis()) / 1000)),
                    "claimed " + area);
        } catch (ClaimRegistry.ClaimConflictException e) {
            return fail(List.of("konflikti: " + e.getMessage()));
        }
    }

    private String claimRelease(AgentSession session, JsonNode args) {
        String area = args.path("area").asText();
        long fence = args.path("fence").asLong();
        boolean released = coordinator.release(area, session.agentId(), fence);
        return released
                ? ok(Map.of("area", area, "fence", fence), "released")
                : fail(List.of("you do not own the area " + area + " with this fence token"));
    }

    private String msgSend(AgentSession session, JsonNode args) {
        String to = args.path("to").asText();
        String topic = args.path("topic").asText();
        MessageBus.Kind kind = switch (args.path("kind").asText("notify").toLowerCase(Locale.ROOT)) {
            case "request" -> MessageBus.Kind.REQUEST;
            case "response" -> MessageBus.Kind.RESPONSE;
            default -> MessageBus.Kind.NOTIFY;
        };
        MessageBus.Message m = coordinator.bus().send(session.agentId(), to, topic, kind,
                args.path("correlationId").asText(null), args.path("payload").asText(""));
        return ok(Map.of("id", m.id(), "seq", m.seq(), "to", to, "topic", topic), "sent");
    }

    private String msgInbox(AgentSession session) {
        var messages = coordinator.bus().drain(session.agentId());
        return ok(Map.of("count", messages.size(), "messages", messages), "inbox");
    }

    /**
     * The only tools a conversation may use: they read, they never build. Offering them on a talk
     * turn is what lets "what can you do" be answered from data instead of from imagination.
     */
    private static final List<String> TALK_SAFE = List.of("self.status", "self.describe", "report.file",
            // W1.4: drafting a report is conversation — it stores nothing and the person approves it.
            "report.draft",
            // Reading an integration is conversation, not building: "hae githubista repo tiedot" must
            // not require a build turn. Writing does — int.write stays out of this list on purpose.
            "int.read");

    /**
     * What this turn may call. In progressive mode that is the always-on handles plus this session's
     * grants — the catalog can grow to hundreds and the prompt stays the same size.
     */
    public List<Llm.ToolSpec> specsFor(AgentSession session) {
        if (!progressiveTools || session == null) {
            return specs();
        }
        List<Llm.ToolSpec> all = specs();
        java.util.Set<String> names = new java.util.LinkedHashSet<>(ALWAYS);
        names.addAll(session.grantedTools());
        return all.stream().filter(spec -> names.contains(spec.name())).toList();
    }

    public List<Llm.ToolSpec> selfSpecs() {
        return specs().stream().filter(s -> TALK_SAFE.contains(s.name())).toList();
    }

    /**
     * One call that draws the system as itself. The three-step demo (load, simulate, template) is
     * still the general path; this exists because "show me what you are" should not depend on the
     * model guessing which of four graphs to load — it guessed wrong in a live run and burned the
     * repair budget doing it.
     */
    private String selfView(AgentSession session, String which) {
        String name = "lifecycle".equals(which) ? "lifecycle" : "architecture";
        if (!demoGraphs.containsKey(name)) {
            return fail(List.of("self graph is not available: " + name));
        }
        String loaded = loadGraph(session, name);
        if (!loaded.contains("\"ok\":true")) {
            return loaded;
        }
        // No simulate.run here on purpose: a map has no durations to sample, and calling one would
        // put P10/P50/P90 back on screen for a picture that is not a scenario.
        String rendered = template(session, "map");
        if (!rendered.contains("\"ok\":true")) {
            return rendered;
        }
        // The model describes what it is given. Handing it the real nodes — and saying plainly that
        // nothing was simulated — is what stops an answer full of invented phase names and timings.
        var graph = session.graph();
        List<String> labels = new ArrayList<>();
        for (var node : graph.nodes()) {
            labels.add(node.label() == null ? node.id() : node.label());
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("graph", name);
        payload.put("title", graph.title());
        payload.put("drawn", true);
        payload.put("simulated", false);
        payload.put("nodes", labels);
        payload.put("edges", graph.nodes().stream().mapToInt(n -> n.children().size()).sum());
        payload.put("next", "answer the user now using these labels; there are no timings, no "
                + "percentiles and no simulation, so do not mention any");
        return ok(payload, "structure map rendered: " + name);
    }

    /**
     * The agent's own report: what it was doing, what it tried, and where it stopped.
     *
     * <p>The trace and the run state come from the session rather than from the model's description of
     * them — a stuck model is the last thing that should be asked to summarise its own failure. The
     * body is whatever it wants to add, one sentence is enough.
     */
    /**
     * W1.4: a draft is data, not a filing. It validates the fields a real report needs and returns them;
     * the store is untouched, so "the model proposed it" and "it exists" stay different states.
     */
    private String draftReport(JsonNode args) {
        if (reports == null) {
            return fail(List.of("reporting is not configured in this session"));
        }
        String kind = args.path("kind").asText("").trim();
        String title = args.path("title").asText("").trim();
        String body = args.path("body").asText("").trim();
        String area = args.path("area").asText("").trim();
        List<String> problems = new ArrayList<>();
        if (!fi.otsonip.agentic.app.report.Report.KINDS.contains(kind)) {
            problems.add("kind must be one of " + fi.otsonip.agentic.app.report.Report.KINDS);
        }
        if (title.isBlank()) {
            problems.add("title is required");
        }
        if (!problems.isEmpty()) {
            return fail(problems);
        }
        Map<String, Object> draft = new LinkedHashMap<>();
        draft.put("kind", kind);
        draft.put("title", title);
        draft.put("body", body);
        draft.put("area", area);
        draft.put("source", "agent");
        draft.put("saved", false);
        // Held in memory for the dialog to prefill; nothing is written, so a draft cannot look filed.
        reports.putDraft(draft);
        return ok(Map.of("draft", draft, "saved", false, "next",
                "draft only: nothing is stored. Show it to the person; when they approve, call report.file "
                        + "with the same fields."), "draft ready (not saved)");
    }

    private String fileReport(AgentSession session, JsonNode args) {
        if (reports == null) {
            return fail(List.of("reporting is not configured in this session"));
        }
        String kind = args.path("kind").asText("").trim();
        String title = args.path("title").asText("").trim();
        List<String> problems = new ArrayList<>();
        if (!fi.otsonip.agentic.app.report.Report.KINDS.contains(kind)) {
            problems.add("kind must be one of " + fi.otsonip.agentic.app.report.Report.KINDS);
        }
        if (title.isBlank()) {
            problems.add("title is required");
        }
        if (!problems.isEmpty()) {
            return fail(problems);
        }
        List<fi.otsonip.agentic.app.report.Report.Step> trace = new ArrayList<>();
        for (AgentSession.ToolTrace t : session.traces()) {
            trace.add(new fi.otsonip.agentic.app.report.Report.Step(t.name(), t.ok(), t.durationMs(),
                    t.result() == null ? "" : t.result().substring(0, Math.min(200, t.result().length()))));
        }
        // What the model saw first, the visible transcript second: a report filed before the turn's
        // message list was populated still has to say what was asked.
        String lastUser = null;
        for (int i = session.messages().size() - 1; i >= 0 && lastUser == null; i--) {
            var m = session.messages().get(i);
            if ("user".equals(m.role()) && m.content() != null && !m.content().startsWith("[Answer in")) {
                lastUser = m.content();
            }
        }
        if (lastUser == null) {
            var chat = session.chat();
            for (int i = chat.size() - 1; i >= 0; i--) {
                if ("user".equals(chat.get(i).role())) {
                    lastUser = chat.get(i).text();
                    break;
                }
            }
        }
        try {
            var stored = reports.save(new fi.otsonip.agentic.app.report.Report(
                    null, kind, "agent", null, title, args.path("body").asText(""),
                    args.path("area").asText("other"),
                    new fi.otsonip.agentic.app.report.Report.Build(
                            System.getProperty("agentic.build.sha", ""), "", session.locale().getLanguage()),
                    "/chat",
                    new fi.otsonip.agentic.app.report.Report.Viewport(0, 0),
                    null, null,
                    new fi.otsonip.agentic.app.report.Report.Run(session.id(),
                            session.graph() == null ? null : session.graph().id(),
                            session.surface() == null ? null : session.surface().surfaceId(),
                            lastUser, session.traces().size()),
                    trace, Map.of("turns", session.traces().size()), List.of()), null);
            return ok(Map.of("id", stored.id(), "stored", true,
                    "next", "tell the user the report id and that the state went with it"), "report filed");
        } catch (IllegalArgumentException e) {
            return fail(List.of(e.getMessage().split("; ")));
        }
    }

    /**
     * Before writing, measure. The thresholds live in system properties so a demo can be strict and a
     * workshop can be loose without a rebuild; the defaults are the ones agreed in the plan.
     */
    /**
     * Reads and writes go through the same broker; the tool name only decides which methods it may
     * use, so a GET can never be performed by the "write" tool and a POST never by "read".
     */
    private String integrationCall(JsonNode args, boolean readOnly) {
        if (integrations == null) {
            return fail(List.of("no integration is configured in this session"));
        }
        String provider = args.path("provider").asText("");
        String action = args.path("action").asText("");
        Map<String, String> params = new LinkedHashMap<>();
        args.path("params").fields().forEachRemaining(e -> params.put(e.getKey(), e.getValue().asText()));

        var known = integrations.registry().provider(provider).flatMap(p -> p.action(action));
        if (known.isPresent()) {
            boolean isRead = "GET".equals(known.get().method());
            if (readOnly && !isRead) {
                return fail(List.of(action + " is a write; use int.write and confirm it with the user"));
            }
            if (!readOnly && isRead) {
                return fail(List.of(action + " is a read; use int.read"));
            }
        }
        var call = integrations.call(provider, action, params);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("provider", call.provider());
        payload.put("action", call.action());
        payload.put("status", call.status());
        payload.put("ms", call.ms());
        payload.putAll(call.data());
        if (call.ok()) {
            return ok(payload, provider + "." + action + " ok (" + call.status() + ")");
        }
        return fail(call.errors().isEmpty() ? List.of("integration call failed") : call.errors());
    }

    private String planScope(JsonNode args) {
        List<String> files = new ArrayList<>();
        for (JsonNode f : args.path("files")) {
            files.add(f.asText(""));
        }
        if (files.isEmpty()) {
            return fail(List.of("files is required: list the files the change would touch"));
        }
        int maxFiles = Integer.getInteger("agentic.scope-max-files", 8);
        int maxAreas = Integer.getInteger("agentic.scope-max-areas", 2);
        var result = ScopeAnalysis.analyze(files, maxFiles, maxAreas, path -> {
            try {
                return java.nio.file.Files.exists(workspace.resolve(path));
            } catch (RuntimeException e) {
                return false;
            }
        });
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("verdict", result.verdict());
        payload.put("files", result.files());
        payload.put("areas", result.areas());
        payload.put("byArea", result.byArea());
        payload.put("existing", result.existing());
        payload.put("missing", result.missing());
        payload.put("batches", result.batches());
        payload.put("advice", result.advice());
        payload.put("limits", Map.of("maxFiles", maxFiles, "maxAreas", maxAreas));
        return ok(payload, result.advice());
    }

    private String describeSelf() {
        if (self == null || self.isEmpty()) {
            return fail(List.of("self knowledge is not loaded in this session"));
        }
        try {
            return mapper.writeValueAsString(self.describe(mapper));
        } catch (Exception e) {
            return fail(List.of("self knowledge could not be serialised"));
        }
    }

    /** DT5: the tail of the last session that is not this one. Empty is a real answer. */
    private String previousSession(AgentSession session) {
        if (memory == null) {
            return fail(List.of("memory is not available in this session"));
        }
        var previous = memory.previous(session.userId(), session.id());
        if (previous.isEmpty()) {
            return ok(Map.of("found", false), "no earlier sessions");
        }
        var found = previous.get();
        List<Map<String, Object>> turns = new ArrayList<>();
        for (var turn : found.turns()) {
            turns.add(Map.of("role", turn.role(), "text", turn.text()));
        }
        return ok(Map.of("found", true, "session", found.id(), "topic", found.topic(),
                "startedAt", found.startedAt().toString(), "turns", turns),
                "previous session: " + found.topic());
    }

    /** DT2: starts the work and answers in milliseconds; the card and the artifact carry the result. */
    private String delegate(JsonNode args) {
        if (delegates == null) {
            return fail(List.of("delegation is not available in this session"));
        }
        String role = args.path("role").asText("").trim();
        String task = args.path("task").asText("").trim();
        if (role.isEmpty() || task.isEmpty()) {
            return fail(List.of("role and task are both required"));
        }
        var started = delegates.start(role, task);
        return ok(Map.of("id", started.id(), "role", started.role(),
                "state", started.state().name().toLowerCase(), "running", delegates.running()),
                "delegation started; the answer arrives as an artifact and on the card");
    }

    private String delegations() {
        if (delegates == null) {
            return fail(List.of("delegation is not available in this session"));
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (var d : delegates.list()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", d.id());
            row.put("role", d.role());
            row.put("task", d.task());
            row.put("state", d.state().name().toLowerCase());
            row.put("millis", d.millis());
            if (d.answer() != null) {
                row.put("answer", d.answer());
            }
            if (d.error() != null) {
                row.put("error", d.error());
            }
            rows.add(row);
        }
        return ok(Map.of("delegations", rows), rows.size() + " delegations");
    }

    private String selfStatus() {
        List<String> tools = new ArrayList<>();
        for (Llm.ToolSpec spec : specs()) {
            tools.add(spec.name());
        }
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("tools", tools);
        facts.put("toolCount", tools.size());
        facts.put("componentTypes", registry.ids().size());
        facts.put("graphs", new ArrayList<>(demoGraphs.keySet()));
        facts.put("legalSections", legal.size());
        facts.put("workspace", workspace != null);
        facts.put("budgets", governance != null);
        facts.put("limits", List.of(
                "every capability is a tool; there is no ambient authority",
                "writes land only inside the configured workspace",
                "no token streaming: the answer arrives as phases, not characters"));
        return ok(facts, "self");
    }

    private String coordStatus() {
        return ok(Map.of("agents", coordinator.agents(),
                "claims", coordinator.claims().snapshot(),
                "recentMessages", coordinator.bus().log(20)), "coord");
    }

    private void requireWorkspace() {
        if (workspace == null) {
            throw new WorkspaceFs.SandboxException("workspace is not configured");
        }
    }

    /**
     * How much prompt the tool list costs, in characters. The estimator is deliberately crude — the real
     * tokenizer belongs to the model — but it is the same crude number on both sides of the comparison,
     * which is what makes the comparison honest.
     */
    public static int schemaChars(List<Llm.ToolSpec> specs) {
        int total = 0;
        for (Llm.ToolSpec spec : specs) {
            total += spec.name().length() + (spec.description() == null ? 0 : spec.description().length())
                    + String.valueOf(spec.parameters()).length();
        }
        return total;
    }

    private synchronized fi.otsonip.agentic.core.tool.ToolIndex index() {
        if (toolIndex == null) {
            java.util.List<fi.otsonip.agentic.core.tool.ToolIndex.Entry> entries = new ArrayList<>();
            for (Llm.ToolSpec spec : specs()) {
                String kind = spec.name().contains(".") ? spec.name().substring(0, spec.name().indexOf('.'))
                        : "core";
                java.util.Set<String> tags = new java.util.LinkedHashSet<>();
                for (String part : spec.name().split("[.\\-]")) {
                    tags.add(part);
                }
                tags.add(kind);
                entries.add(new fi.otsonip.agentic.core.tool.ToolIndex.Entry(spec.name(),
                        spec.description() == null ? "" : spec.description(), tags, kind, "read",
                        ALWAYS.contains(spec.name())));
            }
            toolIndex = new fi.otsonip.agentic.core.tool.ToolIndex(entries);
        }
        return toolIndex;
    }

    /**
     * The catalog search. It answers with names but grants nothing it could not already offer: a tool
     * that is not in {@link #specs()} (no sandbox, no integration) is never granted, because retrieval
     * must not become a way around the boundary the list enforces.
     */
    /**
     * Memory search: the transcript is on disk, not in the prompt. Lexical on purpose — the same rule as
     * the tool catalog — and quoted, so the model cannot mistake a paraphrase for what was said.
     */
    private String searchMemory(AgentSession session, JsonNode args) {
        String query = args.path("query").asText("").trim();
        int limit = Math.max(1, Math.min(8, args.path("limit").asInt(5)));
        if (query.isBlank()) {
            return fail(List.of("query is required: say what you are looking for"));
        }
        if (memory == null) {
            return fail(List.of("no transcript store is configured"));
        }
        java.util.Set<String> terms = fi.otsonip.agentic.core.tool.ToolIndex.terms(query);
        java.util.List<Map<String, Object>> hits = new ArrayList<>();
        for (var s2 : memory.all(session.userId())) {
            for (var turn : s2.turns()) {
                String text = turn.text() == null ? "" : turn.text();
                if (text.isBlank()) {
                    continue;
                }
                int score = 0;
                String lower = text.toLowerCase(java.util.Locale.ROOT);
                for (String term : terms) {
                    int at = -1;
                    while ((at = lower.indexOf(term, at + 1)) >= 0) {
                        score++;
                    }
                }
                if (score == 0) {
                    continue;
                }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("session", s2.id());
                row.put("role", turn.role());
                row.put("when", turn.at() == null ? null : turn.at().toString());
                row.put("quote", text.length() > 240 ? text.substring(0, 240) + "…" : text);
                row.put("score", score);
                hits.add(row);
            }
        }
        hits.sort((a, b) -> Integer.compare((Integer) b.get("score"), (Integer) a.get("score")));
        java.util.List<Map<String, Object>> top = hits.size() > limit ? hits.subList(0, limit) : hits;
        if (top.isEmpty()) {
            return ok(Map.of("hits", List.of(), "note", "nothing in earlier sessions matches that"),
                    "no match in memory");
        }
        return ok(Map.of("hits", top, "note", "quotes are verbatim from the transcript"),
                top.size() + " quote(s) found");
    }

    public void skills(fi.otsonip.agentic.core.skill.SkillLibrary library) {
        this.skills = library == null ? fi.otsonip.agentic.core.skill.SkillLibrary.empty() : library;
    }

    private String searchSkills(JsonNode args) {
        String query = args.path("query").asText("").trim();
        if (query.isBlank()) {
            return fail(List.of("query is required: say what you are trying to do"));
        }
        int limit = Math.max(1, Math.min(6, args.path("limit").asInt(4)));
        java.util.List<Map<String, Object>> rows = new ArrayList<>();
        for (var skill : skills.search(query, limit)) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("name", skill.name());
            row.put("description", skill.description());
            row.put("tags", skill.tags());
            rows.add(row);
        }
        if (rows.isEmpty()) {
            return ok(Map.of("skills", List.of(), "available", skills.size(),
                            "note", "nothing matched; do not invent a procedure because of this"),
                    "no skill matched");
        }
        return ok(Map.of("skills", rows,
                        "note", "load the one you need with skill.load {name}"),
                rows.size() + " skill(s) found");
    }

    private String loadSkill(JsonNode args) {
        String name = args.path("name").asText("").trim();
        var skill = skills.get(name);
        if (skill.isEmpty()) {
            return fail(List.of("no skill named '" + name + "'",
                    "available: " + skills.all().stream().map(var2 -> var2.name()).toList()));
        }
        String body = skill.get().body();
        boolean truncated = body.length() > 8000;
        if (truncated) {
            body = body.substring(0, 8000) + "\n\n[truncated: the skill continues, read it from the file]";
        }
        return ok(Map.of("name", skill.get().name(), "body", body,
                        "file", skill.get().file().toString(), "bytes", skill.get().bytes()),
                "loaded " + skill.get().name() + (truncated ? " (truncated)" : ""));
    }

    /** Tree-level judgement of what is on screen; the rendered half is `tools/layout-check.mjs`. */
    private String judgeSurface(AgentSession session, JsonNode args) {
        var verdict = new fi.otsonip.agentic.app.render.UiJudge()
                .judge(session.surface(), args.path("minText").asInt(1200));
        java.util.List<Map<String, Object>> findings = new ArrayList<>();
        for (var f : verdict.findings()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", f.id());
            row.put("kind", f.kind());
            row.put("measured", f.measured());
            row.put("want", f.want());
            row.put("text", f.text());
            findings.add(row);
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("clean", verdict.clean());
        payload.put("findings", findings);
        payload.put("components", verdict.components());
        payload.put("depth", verdict.depth());
        payload.put("textChars", verdict.textChars());
        return ok(payload, fi.otsonip.agentic.app.render.UiJudge.summary(verdict));
    }

    private String searchTools(AgentSession session, JsonNode args) {
        String query = args.path("query").asText("").trim();
        if (query.isBlank()) {
            return fail(List.of("query is required: say what you want to do"));
        }
        // The answer widens with the question: a two-word ask gets three names, a sentence gets six.
        // A caller may override, but the default is proportional so a vague search cannot flood the turn.
        int words = (int) java.util.Arrays.stream(query.split("\\s+")).filter(w -> w.length() > 2).count();
        int suggested = Math.min(8, Math.max(3, words + 1));
        int limit = args.has("limit") ? Math.max(1, Math.min(8, args.path("limit").asInt(suggested)))
                : suggested;
        java.util.Set<String> callable = specs().stream().map(Llm.ToolSpec::name)
                .collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new));
        java.util.List<Map<String, Object>> found = new ArrayList<>();
        for (var hit : index().search(query, limit)) {
            if (!callable.contains(hit.name())) {
                continue;   // known to the catalog, not available in this configuration
            }
            session.grantTool(hit.name());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("name", hit.name());
            row.put("args", java.util.Map.of());
            row.put("why", hit.matchedTerms());
            found.add(row);
        }
        if (found.isEmpty()) {
            return ok(Map.of("tools", List.of(),
                            "note", "nothing matched; the catalog has " + callable.size()
                                    + " tools you can also ask about by name"),
                    "no tool matched that description");
        }
        return ok(Map.of("tools", found, "granted", session.grantedTools(),
                        "note", "these are callable from your next turn; call the one you need now"),
                found.size() + " tool(s) found");
    }

    private String ok(Map<String, ?> payload, String message) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", true);
        m.put("message", message);
        m.putAll(payload);
        try {
            return mapper.writeValueAsString(m);
        } catch (Exception e) {
            return "{\"ok\":true}";
        }
    }

    private String fail(List<String> errors) {
        try {
            return mapper.writeValueAsString(Map.of("ok", false, "errors", errors));
        } catch (Exception e) {
            return "{\"ok\":false,\"errors\":[\"unserializable error\"]}";
        }
    }
}
