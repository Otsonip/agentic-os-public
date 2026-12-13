package fi.otsonip.agentic.app.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import fi.otsonip.agentic.app.agent.AgentService;
import fi.otsonip.agentic.app.agent.Tools;
import fi.otsonip.agentic.app.coord.AgentRunner;
import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.app.coord.LlmStepHandler;
import fi.otsonip.agentic.app.coord.WorkflowService;
import fi.otsonip.agentic.app.auth.CurrentUser;
import fi.otsonip.agentic.app.auth.KeyVault;
import fi.otsonip.agentic.app.auth.UserStore;
import fi.otsonip.agentic.app.docs.DocsService;
import fi.otsonip.agentic.app.i18n.AgenticLocaleResolver;
import fi.otsonip.agentic.app.i18n.Messages;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.app.llm.LlmRouter;
import fi.otsonip.agentic.app.llm.ModelCatalog;
import fi.otsonip.agentic.app.llm.StubLlmClient;
import fi.otsonip.agentic.app.render.UiRenderer;
import fi.otsonip.agentic.core.graph.ProcessGraph;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.registry.UiValidator;
import fi.otsonip.agentic.core.sandbox.WorkspaceFs;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

@Configuration
@EnableConfigurationProperties(AgenticProperties.class)
public class AgenticConfig {

    private static final Logger log = LoggerFactory.getLogger(AgenticConfig.class);

    public record DemoGraphs(Map<String, ProcessGraph> byName) {
    }

    @Bean
    public ComponentRegistry componentRegistry() {
        return ComponentRegistry.standard();
    }

    /**
     * One wrapper for all user-visible copy. Keep using {@code Messages} everywhere instead of
     * injecting {@code MessageSource} directly, so the missing-key behaviour stays identical.
     */
    @Bean
    public Messages messages(org.springframework.context.MessageSource source) {
        return new Messages(source);
    }

    /** Language resolution: user setting > cookie > Accept-Language > fi. See docs/I18N.md. */
    @Bean(name = "localeResolver")
    public org.springframework.web.servlet.LocaleResolver localeResolver(UserStore users) {
        return new AgenticLocaleResolver(users);
    }

    @Bean
    public UiValidator uiValidator(ComponentRegistry registry) {
        return new UiValidator(registry);
    }

    @Bean
    public SimulationEngine simulationEngine() {
        return new SimulationEngine();
    }

    @Bean
    public UiRenderer uiRenderer() {
        return new UiRenderer();
    }

    @Bean
    public fi.otsonip.agentic.app.render.ChatSurfaceBuilder chatSurfaceBuilder(UiRenderer renderer, Messages messages) {
        return new fi.otsonip.agentic.app.render.ChatSurfaceBuilder(renderer, messages);
    }

    @Bean
    public Llm.Client llmClient(AgenticProperties props, ObjectMapper mapper, UserStore users,
                                KeyVault vault, ModelCatalog catalog, CurrentUser currentUser) {
        if ("stub".equals(props.llmModeOr())) {
            // The demo is opt-in. It used to be the default whenever the key was missing, which meant
            // a plausible answer with no model behind it — the worst kind of success.
            log.warn("LLM: deterministic demo (agentic.llm=stub) — answers are canned, not a model");
            return new StubLlmClient();
        }
        // No key is a refusal with an instruction, not a silent demo.
        LlmRouter router = new LlmRouter(mapper, catalog, users, vault, currentUser,
                props.apiKey(), props.baseUrlOr(), new fi.otsonip.agentic.app.llm.RefusingLlmClient(),
                java.time.Duration.ofMinutes(5));
        if (props.hasKey()) {
            // A fingerprint, never the key: enough to tell two keys apart in a log, useless to anyone
            // who reads the log. Without it, "which key is the app using" is unanswerable.
            log.info("LLM: auto free chain with environment key fallback @ {} (key sha256:{})",
                    props.baseUrlOr(), fingerprint(props.apiKey()));
        } else {
            log.warn("No API key: chat will refuse with instructions until one is added in /settings "
                    + "or the app is started with --agentic.llm=stub.");
        }
        return router;
    }

    private static String fingerprint(String key) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(key.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 4; i++) {
                sb.append(String.format("%02x", digest[i]));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            return "unknown";
        }
    }

    /**
     * One broker for the whole app: the registry is data, the transport is the only way out, and the
     * audit file is where a call leaves a trace that is not the token.
     */
    @Bean
    public fi.otsonip.agentic.app.integration.IntegrationBroker integrationBroker(
            @Value("${agentic.data-dir:./data}") String dataDir) {
        var broker = new fi.otsonip.agentic.app.integration.IntegrationBroker(
                fi.otsonip.agentic.app.integration.IntegrationRegistry.load(dataDir),
                fi.otsonip.agentic.app.integration.IntegrationBroker.httpTransport(),
                java.nio.file.Path.of(dataDir, "integrations-audit.log"));
        log.info("integrations: {} action(s) declared, egress: {}",
                broker.registry().catalog().size(), broker.policy().describe());
        return broker;
    }

    @Bean
    public DemoGraphs demoGraphs(AgenticProperties props, ObjectMapper mapper) throws IOException {
        Map<String, ProcessGraph> graphs = new LinkedHashMap<>();
        for (String name : props.demoGraphsOr()) {
            ClassPathResource resource = new ClassPathResource("demo/" + name + ".json");
            if (!resource.exists()) {
                throw new IllegalStateException("missing demo graph on the classpath: demo/" + name + ".json");
            }
            try (InputStream in = resource.getInputStream()) {
                graphs.put(name, mapper.readValue(in, ProcessGraph.class));
            }
        }
        return new DemoGraphs(Map.copyOf(graphs));
    }

    @Bean
    public WorkspaceFs workspaceFs(AgenticProperties props) throws IOException {
        WorkspaceFs fs = new WorkspaceFs(Path.of(props.workspaceRootOr()));
        log.info("sandbox workspace: {}", fs.root());
        return fs;
    }

    /**
     * Finds the repository root by walking up from the working directory until a {@code docs/}
     * folder appears — so the app can be launched from the project root or from {@code app/}.
     */
    @Bean
    public DocsService docsService() {
        Path dir = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize();
        for (int i = 0; i < 5 && dir != null; i++) {
            if (java.nio.file.Files.isDirectory(dir.resolve("docs"))) {
                log.info("docs root: {}", dir);
                return new DocsService(dir);
            }
            dir = dir.getParent();
        }
        log.warn("no docs/ directory found above {} — /docs will be empty", System.getProperty("user.dir"));
        return new DocsService(Path.of(System.getProperty("user.dir")));
    }

    @Bean
    public Coordinator coordinator() {
        return new Coordinator();
    }

    /**
     * CP0's registry, sharing the coordinator's bus so an {@code AGENT_STATE} change is one
     * notification and not a second event system next to the messages.
     */
    /** F3/H4: share links live on disk so a revocation survives a restart. */
    @Bean
    public fi.otsonip.agentic.app.access.ShareService shareService(
            @org.springframework.beans.factory.annotation.Value("${agentic.data-dir:./data}") String dataDir) {
        return new fi.otsonip.agentic.app.access.ShareService(java.nio.file.Path.of(dataDir, "shares.json"));
    }

    /** What the product may say about itself; one file, three readers (prompt, tool, docs). */
    @Bean
    public fi.otsonip.agentic.app.agent.SelfKnowledge selfKnowledge(ObjectMapper mapper) {
        return fi.otsonip.agentic.app.agent.SelfKnowledge.bundled(mapper);
    }

    /**
     * DT5 / FR-0052 phase 3: the twin's memory.
     *
     * <p>SQLite by default, because two tabs appending to one JSON file is a race that loses turns. The file
     * store stays reachable with {@code agentic.memory=json}: an operator with a broken database needs a way
     * back, and a switch is cheaper to explain than a rebuild.
     */
    @Bean
    public fi.otsonip.agentic.core.memory.Memory threadStore(
            @org.springframework.beans.factory.annotation.Value("${agentic.data-dir:./data}") String dataDir,
            @org.springframework.beans.factory.annotation.Value("${agentic.memory:sqlite}") String backend,
            fi.otsonip.agentic.app.state.Db opsDb) {
        if ("json".equalsIgnoreCase(backend)) {
            log.info("memory: json files under {}/memory (agentic.memory=json)", dataDir);
            return new fi.otsonip.agentic.core.memory.ThreadStore(java.nio.file.Path.of(dataDir, "memory"));
        }
        var memory = new fi.otsonip.agentic.app.state.SqlMemory(opsDb);
        int imported = memory.importFiles(java.nio.file.Path.of(dataDir, "memory"));
        if (imported > 0) {
            log.info("memory: imported {} turn(s) from {}/memory/*.json on first start", imported, dataDir);
        }
        log.info("memory: sqlite ({} sessions, {} turns)", memory.describe().get("sessions"),
                memory.describe().get("turns"));
        return memory;
    }

    /** DT2: the delegation pool — four at a time, because three is the number a person can read. */
    @Bean
    public fi.otsonip.agentic.app.delegate.DelegateService delegateService(
            Llm.Client client, fi.otsonip.agentic.core.agent.AgentRegistry agentRegistry,
            fi.otsonip.agentic.core.artifact.ArtifactStore artifactStore) {
        return new fi.otsonip.agentic.app.delegate.DelegateService(client, agentRegistry, artifactStore);
    }

    /** AT3: a run's outputs as files under {@code data/artifacts}, addressable by workflow and name. */
    @Bean
    public fi.otsonip.agentic.core.artifact.ArtifactStore artifactStore(
            @org.springframework.beans.factory.annotation.Value("${agentic.data-dir:./data}") String dataDir) {
        return new fi.otsonip.agentic.core.artifact.ArtifactStore(java.nio.file.Path.of(dataDir, "artifacts"));
    }

    /**
     * AT2: what each role may decide on its own. No file, no extra rights — the default permits
     * nothing beyond what the code already does.
     */
    @Bean
    public fi.otsonip.agentic.core.policy.AutonomyPolicy autonomyPolicy(
            @org.springframework.beans.factory.annotation.Value("${agentic.data-dir:./data}") String dataDir) {
        return fi.otsonip.agentic.core.policy.AutonomyPolicy.load(java.nio.file.Path.of(dataDir, "autonomy.json"));
    }

    /**
     * AT1: the schedule lives in {@code data/jobs.json}, which a human can read and edit; the store is
     * created at boot so a broken file is a log line at startup, not a surprise at 03:00.
     */
    @Bean
    public fi.otsonip.agentic.core.schedule.JobStore jobStore(
            @org.springframework.beans.factory.annotation.Value("${agentic.data-dir:./data}") String dataDir) {
        return new fi.otsonip.agentic.core.schedule.JobStore(
                java.nio.file.Path.of(dataDir, "jobs.json"));
    }

    @Bean
    public fi.otsonip.agentic.core.schedule.JobScheduler jobScheduler(
            fi.otsonip.agentic.core.schedule.JobStore jobStore) {
        return new fi.otsonip.agentic.core.schedule.JobScheduler(jobStore, java.time.ZoneId.systemDefault());
    }

    @Bean
    public fi.otsonip.agentic.core.agent.AgentRegistry agentRegistry(Coordinator coordinator) {
        return new fi.otsonip.agentic.core.agent.AgentRegistry(System::currentTimeMillis, coordinator.bus());
    }

    @Bean
    public fi.otsonip.agentic.core.policy.PolicyGuard policyGuard() {
        return new fi.otsonip.agentic.core.policy.PolicyGuard();
    }

    /**
     * The ledger, opened once and closed by the container. `destroyMethod` is the whole point: a database
     * whose lifecycle nobody owns leaks a handle and locks the file on Windows.
     */
    @Bean(destroyMethod = "close")
    public fi.otsonip.agentic.app.state.Db opsDb(
            @org.springframework.beans.factory.annotation.Value("${agentic.data-dir:./data}") String dataDir) {
        return new fi.otsonip.agentic.app.state.Db(java.nio.file.Path.of(dataDir, "ops.db"));
    }

    @Bean
    public fi.otsonip.agentic.app.governance.Governance governance(
            fi.otsonip.agentic.app.state.ViewVersions versions,
            fi.otsonip.agentic.core.policy.PolicyGuard guard,
            fi.otsonip.agentic.app.governance.AuditLog audit,
            fi.otsonip.agentic.app.state.Db opsDb,
                                           @org.springframework.beans.factory.annotation.Value("${agentic.budget.cents:0}") double budgetCents){
        // FR-0052: the same call, twice — a line for a person, a row for a count.
        audit.mirrorTo(opsDb);

        // A budget in cents is the only limit a person can explain to someone else. Zero means

        // no budget; an empty price table means the spend is not measured and the gate stays open.

        fi.otsonip.agentic.app.ops.SpendBudget.install(opsDb, budgetCents, java.util.Map.of());
        return fi.otsonip.agentic.app.governance.Governance.of(versions, guard, audit);
    }

    /**
     * `agentic.tools=core` turns on progressive disclosure: the prompt carries a handful of handles and
     * the model searches the catalog for the rest. Default `all` keeps every tool in the list.
     */
    @org.springframework.beans.factory.annotation.Value("${agentic.tools:core}")
    private String toolsMode;

    @Bean
    public Tools tools(ObjectMapper mapper, ComponentRegistry registry, UiValidator validator,
                       SimulationEngine engine, DemoGraphs demoGraphs, WorkspaceFs workspace,
                       Coordinator coordinator, fi.otsonip.agentic.app.governance.Governance governance,
                       fi.otsonip.agentic.app.delegate.DelegateService delegateService,
                       fi.otsonip.agentic.core.memory.Memory threadStore,
                       fi.otsonip.agentic.app.agent.SelfKnowledge selfKnowledge,
                       fi.otsonip.agentic.app.report.ReportStore reportStore,
                       fi.otsonip.agentic.app.integration.IntegrationBroker integrationBroker,
                       fi.otsonip.agentic.app.state.Db opsDb,
                       @org.springframework.beans.factory.annotation.Value("${agentic.data-dir:./data}") String dataDir,
                       @org.springframework.beans.factory.annotation.Value("${agentic.sandbox.image:}") String sandboxImage,
                       @org.springframework.beans.factory.annotation.Value("${agentic.sandbox.network:none}") String sandboxNetwork,
                       @org.springframework.beans.factory.annotation.Value("${agentic.sandbox.docker:docker}") String dockerCommand,
                       @org.springframework.beans.factory.annotation.Value("${agentic.sandbox.cpus:1.0}") double sandboxCpus,
                       @org.springframework.beans.factory.annotation.Value("${agentic.sandbox.memory-mb:768}") int sandboxMemoryMb,
                       @org.springframework.beans.factory.annotation.Value("${agentic.sandbox.pids:256}") int sandboxPids) {
        Tools tools = new Tools(mapper, registry, validator, engine, demoGraphs.byName(), workspace, coordinator,
                governance, delegateService, threadStore, selfKnowledge)
                .reportStore(reportStore)
                .integrations(integrationBroker);
        tools.sandbox = sandbox(dataDir, sandboxImage, sandboxNetwork, dockerCommand, sandboxCpus,
                sandboxMemoryMb, sandboxPids);
        tools.progressiveTools = "core".equalsIgnoreCase(toolsMode);
        tools.opsDb = opsDb;   // FR-0048: proposals read the same ledger the page reads
        var skills = new fi.otsonip.agentic.core.skill.SkillLibrary(java.nio.file.Path.of("skills"));
        tools.skills(skills);
        org.slf4j.LoggerFactory.getLogger(AgenticConfig.class).info(
                "skills: {} loaded from skills/ (descriptions searchable, bodies on demand)", skills.size());
        // One line, at boot: how big the catalog is, how much of it the prompt carries, and what that
        // costs in characters. The comparison only means something side by side, so both are logged.
        var allSpecs = tools.specs();
        var offeredSpecs = tools.specsFor(new fi.otsonip.agentic.app.agent.AgentSession("boot"));
        int allChars = fi.otsonip.agentic.app.agent.Tools.schemaChars(allSpecs);
        int offeredChars = fi.otsonip.agentic.app.agent.Tools.schemaChars(offeredSpecs);
        org.slf4j.LoggerFactory.getLogger(AgenticConfig.class).info(
                "tools: {} in the catalog ({} chars, ~{} tokens), {} offered ({} chars, ~{} tokens); "
                        + "the static set cannot be removed, the rest is discovered (agentic.tools={})",
                allSpecs.size(), allChars, allChars / 4, offeredSpecs.size(), offeredChars, offeredChars / 4,
                toolsMode);
        if (tools.sandbox != null) {
            // Requests live next to the lockfile they can become: data/ for the queue, sandbox/ for the
            // file an image build consumes.
            tools.sandboxDeps = new fi.otsonip.agentic.core.sandbox.SandboxDeps(
                    java.nio.file.Path.of(dataDir, "sandbox-deps.json"),
                    java.nio.file.Path.of("sandbox", "deps.lock"));
        }
        return tools;
    }

    /**
     * W5.1: a container per command, with the workspace mounted at /work and nowhere else.
     *
     * <p>No image configured means no sandbox tools at all — the model is not offered a capability that
     * would fail, and the host file tools stay the only ones it can see.
     */
    private fi.otsonip.agentic.core.sandbox.Sandbox sandbox(String dataDir, String image, String network,
                                                            String dockerCommand, double cpus, int memoryMb,
                                                            int pids) {
        if (image == null || image.isBlank()) {
            log.info("sandbox: none configured — sandbox.* tools are not offered (set agentic.sandbox.image)");
            return null;
        }
        try {
            WorkspaceFs files = new WorkspaceFs(java.nio.file.Path.of(dataDir, "sandbox", "work"));
            String mount = files.root().toAbsolutePath().toString();
            java.util.List<String> prefix = java.util.List.of(dockerCommand.trim().split("\\s+"));
            // A Docker engine inside WSL sees /mnt/c/..., not C:\...
            if (dockerCommand.contains("wsl") && mount.matches("^[A-Za-z]:.*")) {
                mount = "/mnt/" + mount.substring(0, 1).toLowerCase()
                        + mount.substring(2).replace('\\', '/');
            }
            var box = new fi.otsonip.agentic.core.sandbox.DockerSandbox(files,
                    fi.otsonip.agentic.core.sandbox.DockerCli.process(prefix), image, network, mount,
                    cpus, memoryMb, pids);
            log.info("sandbox: {}", box.describe());
            if (!box.available()) {
                log.warn("sandbox: the docker daemon did not answer — sandbox.exec will report the failure");
            }
            return box;
        } catch (java.io.IOException e) {
            log.warn("sandbox: cannot create the workspace: {}", e.getMessage());
            return null;
        }
    }

    @Bean
    public AgentRunner agentRunner(Coordinator coordinator, AgentService agentService,
                                   fi.otsonip.agentic.core.agent.AgentRegistry agentRegistry,
                                   fi.otsonip.agentic.core.artifact.ArtifactStore artifactStore) {
        return new AgentRunner(coordinator, new LlmStepHandler(agentService), agentRegistry, artifactStore);
    }

    /**
     * How many people must sign before a gate opens (ADR-0016, FR-0065). Two by default; one is a legitimate
     * single-operator install, and the value is checked when the app starts rather than at the first gate.
     */
    @Bean
    public fi.otsonip.agentic.app.coord.ApprovalPolicy approvalPolicy(
            @org.springframework.beans.factory.annotation.Value("${agentic.approval.signers:2}") String signers) {
        return fi.otsonip.agentic.app.coord.ApprovalPolicy.parse(signers);
    }

    /** Loads every workflow template from {@code classpath:workflows/*.json}. */
    @Bean
    public WorkflowService workflowService(ObjectMapper mapper, Coordinator coordinator, AgentRunner runner,
                                           fi.otsonip.agentic.core.policy.AutonomyPolicy autonomyPolicy,
                                           fi.otsonip.agentic.app.coord.ApprovalPolicy approvalPolicy)
            throws IOException {
        Map<String, fi.otsonip.agentic.core.coord.WorkflowEngine.Workflow> templates = new LinkedHashMap<>();
        var resolver = new org.springframework.core.io.support.PathMatchingResourcePatternResolver();
        for (var resource : resolver.getResources("classpath:workflows/*.json")) {
            try (var in = resource.getInputStream()) {
                var workflow = mapper.readValue(in, fi.otsonip.agentic.core.coord.WorkflowEngine.Workflow.class);
                templates.put(workflow.id(), workflow);
                log.info("workflow loaded: {} ({} steps)", workflow.id(), workflow.steps().size());
            }
        }
        WorkflowService service = new WorkflowService(templates, coordinator, runner, autonomyPolicy);
        service.setApprovalPolicy(approvalPolicy);
        log.info("approval policy: {}", approvalPolicy.describe());
        return service;
    }

    @Bean
    public AgentService agentService(Llm.Client client, Tools tools, SimulationEngine engine,
                                     UiRenderer renderer, ComponentRegistry registry,
                                     AgenticProperties props, CurrentUser currentUser,
                                     fi.otsonip.agentic.core.agent.AgentRegistry agentRegistry,
                                     fi.otsonip.agentic.app.agent.SelfKnowledge selfKnowledge,
                                     @Value("${agentic.context-budget:6000}") int contextBudget,
                                     @Value("${agentic.data-dir:./data}") String dataDir,
                                     fi.otsonip.agentic.core.memory.Memory threadStore,
                                     fi.otsonip.agentic.app.state.Db opsDb) {
        var agent = new AgentService(client, tools, engine, renderer, registry, props.maxTurnsOr(), currentUser,
                agentRegistry, props.repairAttemptsOr()).withSelfKnowledge(selfKnowledge)
                .budget(contextBudget);
        // Every model call leaves one line: budget, prompt size, compaction, model. Without it "the
        // context is bounded" and "the model can change mid-session" are claims nobody can check.
        agent.telemetry = new fi.otsonip.agentic.app.ops.ContextTelemetry(java.nio.file.Path.of(dataDir))
                .mirrorTo(opsDb);   // FR-0040: the same call, counted — model, tokens, latency
        agent.memory = threadStore;
        return agent;
    }
}
