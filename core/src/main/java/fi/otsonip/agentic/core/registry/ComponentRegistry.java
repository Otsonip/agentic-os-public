package fi.otsonip.agentic.core.registry;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static fi.otsonip.agentic.core.registry.ComponentType.Category.AGENT;
import static fi.otsonip.agentic.core.registry.ComponentType.Category.CONTENT;
import static fi.otsonip.agentic.core.registry.ComponentType.Category.DATA;
import static fi.otsonip.agentic.core.registry.ComponentType.Category.GRAPH;
import static fi.otsonip.agentic.core.registry.ComponentType.Category.INPUT;
import static fi.otsonip.agentic.core.registry.ComponentType.Category.LAYOUT;
import static fi.otsonip.agentic.core.registry.ComponentType.Category.LEGAL;
import static fi.otsonip.agentic.core.registry.ComponentType.Category.TRACE;

/**
 * The component library: the single source of truth for what the LLM is allowed to render.
 *
 * <p>Everything is validated against a JSON Schema per type, so an agent cannot smuggle
 * arbitrary markup, script or styles through {@code props}. The registry is immutable and
 * created once per application; adding a component is a deliberate, reviewed act.
 */
public final class ComponentRegistry {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final JsonSchemaFactory FACTORY =
            JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V7);

    private final Map<String, ComponentType> types;
    private final Map<String, JsonSchema> schemas = new LinkedHashMap<>();

    public ComponentRegistry(List<ComponentType> entries) {
        Map<String, ComponentType> byId = new LinkedHashMap<>();
        for (ComponentType t : entries) {
            ComponentType prev = byId.put(t.id(), t);
            if (prev != null) {
                throw new IllegalStateException("duplicate component type: " + t.id());
            }
            try {
                JsonNode schemaNode = MAPPER.readTree(t.propsSchema());
                schemas.put(t.id(), FACTORY.getSchema(schemaNode));
            } catch (Exception e) {
                throw new IllegalStateException("invalid props schema for " + t.id() + ": " + e.getMessage(), e);
            }
        }
        this.types = Map.copyOf(byId);
    }

    public static ComponentRegistry standard() {
        return StandardLibrary.REGISTRY;
    }

    public Optional<ComponentType> type(String id) {
        return Optional.ofNullable(id == null ? null : types.get(id));
    }

    public boolean knows(String id) {
        return id != null && types.containsKey(id);
    }

    public Set<String> ids() {
        return types.keySet();
    }

    /** Validates a {@code props} map against the type's schema. Returns human-readable errors. */
    public List<String> validateProps(String type, Map<String, Object> props) {
        ComponentType t = types.get(type);
        if (t == null) {
            return List.of("unknown component type: " + type);
        }
        JsonSchema schema = schemas.get(type);
        Set<com.networknt.schema.ValidationMessage> messages =
                schema.validate(MAPPER.valueToTree(props == null ? Map.of() : props));
        List<String> out = new ArrayList<>(messages.size());
        for (var m : messages) {
            out.add(m.getProperty() + " " + m.getMessage());
        }
        out.sort(String::compareTo);
        return out;
    }

    /** Compact catalog injected into the system prompt. One line per component. */
    public String catalog() {
        StringBuilder sb = new StringBuilder();
        ComponentType.Category current = null;
        for (ComponentType t : types.values()) {
            if (t.category() != current) {
                current = t.category();
                sb.append("\n## ").append(current).append('\n');
            }
            sb.append("- ").append(t.id());
            if (t.acceptsChildren()) {
                sb.append(" [children<==").append(t.maxChildren()).append("]");
            }
            if (t.projections().size() > 1 || !t.supports2d()) {
                sb.append(" [").append(String.join("|", t.projections())).append("]");
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    /** Full machine-readable library (ids, categories, schemas) for {@code ui.describe_components}. */
    public Map<String, Object> describe() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (ComponentType t : types.values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", t.id());
            m.put("category", t.category().name());
            m.put("acceptsChildren", t.acceptsChildren());
            m.put("maxChildren", t.maxChildren());
            m.put("projections", t.projections());
            try {
                m.put("propsSchema", MAPPER.readTree(t.propsSchema()));
            } catch (Exception e) {
                m.put("propsSchema", Map.of());
            }
            out.add(m);
        }
        return Map.of("schemaVersion", "1.0", "components", out);
    }

    /** The built-in library. Deliberately small: every entry must be renderable and useful. */
    private static final class StandardLibrary {

        private static final ComponentRegistry REGISTRY = new ComponentRegistry(entries());

        private static List<ComponentType> entries() {
            return List.of(
                    // ---------------- LAYOUT ----------------
                    ComponentType.container("Stack", LAYOUT,
                            "{\"type\":\"object\",\"properties\":{\"gap\":{\"enum\":[\"xs\",\"sm\",\"md\",\"lg\"]},\"align\":{\"enum\":[\"start\",\"center\",\"end\",\"stretch\"]}}}", 32),
                    ComponentType.container("Row", LAYOUT,
                            "{\"type\":\"object\",\"properties\":{\"gap\":{\"enum\":[\"xs\",\"sm\",\"md\",\"lg\"]},\"align\":{\"enum\":[\"start\",\"center\",\"end\"]},\"wrap\":{\"type\":\"boolean\"}}}", 16),
                    ComponentType.container("Grid", LAYOUT,
                            "{\"type\":\"object\",\"properties\":{\"columns\":{\"type\":\"integer\",\"minimum\":1,\"maximum\":4},\"gap\":{\"enum\":[\"xs\",\"sm\",\"md\",\"lg\"]}}}", 32),
                    ComponentType.container("Hero", LAYOUT,
                            "{\"type\":\"object\",\"properties\":{\"eyebrow\":{\"type\":\"string\",\"maxLength\":120},\"title\":{\"type\":\"string\",\"maxLength\":200},\"emphasis\":{\"type\":\"string\",\"maxLength\":40},\"lead\":{\"type\":\"string\",\"maxLength\":600},\"meta\":{\"type\":\"array\",\"maxItems\":6,\"items\":{\"type\":\"object\",\"properties\":{\"label\":{\"type\":\"string\",\"maxLength\":40},\"value\":{\"type\":\"string\",\"maxLength\":80}}}}},\"required\":[\"title\"]}", 6),
                    ComponentType.container("Split", LAYOUT,
                            "{\"type\":\"object\",\"properties\":{\"ratio\":{\"enum\":[\"2:1\",\"1:1\",\"3:2\",\"1:2\"]},\"gap\":{\"enum\":[\"sm\",\"md\",\"lg\"]}}}", 2),
                    ComponentType.container("Card", LAYOUT,
                            "{\"type\":\"object\",\"properties\":{\"title\":{\"type\":\"string\",\"maxLength\":160},\"subtitle\":{\"type\":\"string\",\"maxLength\":240},\"tone\":{\"enum\":[\"neutral\",\"accent\",\"success\",\"warning\",\"danger\"]}}}", 16),
                    ComponentType.container("Section", LAYOUT,
                            "{\"type\":\"object\",\"properties\":{\"title\":{\"type\":\"string\",\"maxLength\":160},\"collapsible\":{\"type\":\"boolean\"}}}", 32),
                    ComponentType.container("Tabs", LAYOUT,
                            "{\"type\":\"object\",\"properties\":{\"activeIndex\":{\"type\":\"integer\",\"minimum\":0}}}", 8),
                    ComponentType.container("Tab", LAYOUT,
                            "{\"type\":\"object\",\"properties\":{\"label\":{\"type\":\"string\",\"maxLength\":80}},\"required\":[\"label\"]}", 32),

                    // ---------------- CONTENT ----------------
                    ComponentType.leaf("Text", CONTENT,
                            "{\"type\":\"object\",\"properties\":{\"value\":{\"type\":\"string\",\"maxLength\":4000},\"variant\":{\"enum\":[\"h1\",\"h2\",\"h3\",\"body\",\"caption\",\"mono\"]},\"tone\":{\"enum\":[\"default\",\"muted\",\"accent\",\"success\",\"warning\",\"danger\"]}},\"required\":[\"value\"]}"),
                    ComponentType.leaf("Markdown", CONTENT,
                            "{\"type\":\"object\",\"properties\":{\"value\":{\"type\":\"string\",\"maxLength\":20000}},\"required\":[\"value\"]}"),
                    ComponentType.leaf("Code", CONTENT,
                            "{\"type\":\"object\",\"properties\":{\"value\":{\"type\":\"string\",\"maxLength\":20000},\"language\":{\"type\":\"string\",\"maxLength\":24}},\"required\":[\"value\"]}"),
                    ComponentType.leaf("Badge", CONTENT,
                            "{\"type\":\"object\",\"properties\":{\"value\":{\"type\":\"string\",\"maxLength\":40},\"tone\":{\"enum\":[\"neutral\",\"accent\",\"success\",\"warning\",\"danger\"]}},\"required\":[\"value\"]}"),
                    ComponentType.leaf("Alert", CONTENT,
                            "{\"type\":\"object\",\"properties\":{\"title\":{\"type\":\"string\",\"maxLength\":160},\"value\":{\"type\":\"string\",\"maxLength\":2000},\"tone\":{\"enum\":[\"info\",\"success\",\"warning\",\"danger\"]}},\"required\":[\"value\"]}"),
                    ComponentType.leaf("Image", CONTENT,
                            "{\"type\":\"object\",\"properties\":{\"src\":{\"type\":\"string\",\"maxLength\":2048},\"alt\":{\"type\":\"string\",\"maxLength\":200},\"height\":{\"type\":\"integer\",\"minimum\":32,\"maximum\":1200}},\"required\":[\"src\"]}"),
                    ComponentType.leaf("Divider", CONTENT, "{\"type\":\"object\",\"properties\":{}}"),
                    ComponentType.leaf("Provenance", CONTENT,
                            "{\"type\":\"object\",\"properties\":{\"source\":{\"type\":\"string\",\"maxLength\":120},\"seed\":{\"type\":\"string\",\"maxLength\":40},\"ms\":{\"type\":\"number\"},\"deterministic\":{\"type\":\"boolean\"},\"note\":{\"type\":\"string\",\"maxLength\":160}}}"),
                    ComponentType.leaf("SurfaceState", CONTENT,
                            "{\"type\":\"object\",\"properties\":{\"state\":{\"enum\":[\"building\",\"empty\",\"error\",\"stale\"]},\"message\":{\"type\":\"string\",\"maxLength\":300},\"retryLabel\":{\"type\":\"string\",\"maxLength\":60},\"retryAction\":{\"type\":\"string\",\"maxLength\":120}},\"required\":[\"state\"]}"),

                    // ---------------- LEGAL (legal@1) ----------------
                    // A statute is quoted, not paraphrased: the card carries the locator, the exact
                    // text and the address of the act, and nothing about it is generated.
                    ComponentType.leaf("StatuteCard", LEGAL,
                            "{\"type\":\"object\",\"properties\":{\"locator\":{\"type\":\"string\",\"maxLength\":60},\"heading\":{\"type\":\"string\",\"maxLength\":160},\"text\":{\"type\":\"string\",\"maxLength\":6000},\"url\":{\"type\":\"string\",\"maxLength\":2048},\"act\":{\"type\":\"string\",\"maxLength\":160},\"badge\":{\"type\":\"string\",\"maxLength\":80},\"highlight\":{\"type\":\"string\",\"maxLength\":60}},\"required\":[\"locator\",\"text\"]}"),
                    ComponentType.leaf("CitationCard", LEGAL,
                            "{\"type\":\"object\",\"properties\":{\"quote\":{\"type\":\"string\",\"maxLength\":1600},\"locator\":{\"type\":\"string\",\"maxLength\":60},\"url\":{\"type\":\"string\",\"maxLength\":2048}},\"required\":[\"quote\"]}"),
                    ComponentType.leaf("MarkedText", LEGAL,
                            "{\"type\":\"object\",\"properties\":{\"text\":{\"type\":\"string\",\"maxLength\":10000},\"marks\":{\"type\":\"array\",\"maxItems\":12,\"items\":{\"type\":\"string\",\"maxLength\":60}},\"caption\":{\"type\":\"string\",\"maxLength\":160}},\"required\":[\"text\"]}"),
                    ComponentType.leaf("CitationList", LEGAL,
                            "{\"type\":\"object\",\"properties\":{\"items\":{\"type\":\"array\",\"maxItems\":40,\"items\":{\"type\":\"object\"}}},\"required\":[\"items\"]}"),
                    ComponentType.leaf("Tree", DATA,
                            "{\"type\":\"object\",\"properties\":{\"caption\":{\"type\":\"string\",\"maxLength\":160},\"items\":{\"type\":\"array\",\"maxItems\":40,\"items\":{\"type\":\"object\"}}},\"required\":[\"items\"]}"),
                    ComponentType.leaf("Timeline", DATA,
                            "{\"type\":\"object\",\"properties\":{\"caption\":{\"type\":\"string\",\"maxLength\":160},\"items\":{\"type\":\"array\",\"maxItems\":40,\"items\":{\"type\":\"object\"}}},\"required\":[\"items\"]}"),

                    // ---------------- INPUT ----------------
                    ComponentType.leaf("Slider", INPUT,
                            "{\"type\":\"object\",\"properties\":{\"name\":{\"type\":\"string\",\"maxLength\":64},\"label\":{\"type\":\"string\",\"maxLength\":120},\"min\":{\"type\":\"number\"},\"max\":{\"type\":\"number\"},\"step\":{\"type\":\"number\"},\"value\":{\"type\":\"number\"},\"unit\":{\"type\":\"string\",\"maxLength\":16}},\"required\":[\"name\",\"min\",\"max\"]}"),
                    ComponentType.leaf("NumberField", INPUT,
                            "{\"type\":\"object\",\"properties\":{\"name\":{\"type\":\"string\",\"maxLength\":64},\"label\":{\"type\":\"string\",\"maxLength\":120},\"value\":{\"type\":\"number\"},\"min\":{\"type\":\"number\"},\"max\":{\"type\":\"number\"},\"step\":{\"type\":\"number\"}},\"required\":[\"name\"]}"),
                    ComponentType.leaf("TextField", INPUT,
                            "{\"type\":\"object\",\"properties\":{\"name\":{\"type\":\"string\",\"maxLength\":64},\"label\":{\"type\":\"string\",\"maxLength\":120},\"placeholder\":{\"type\":\"string\",\"maxLength\":120},\"value\":{\"type\":\"string\",\"maxLength\":4000}},\"required\":[\"name\"]}"),
                    ComponentType.leaf("Select", INPUT,
                            "{\"type\":\"object\",\"properties\":{\"name\":{\"type\":\"string\",\"maxLength\":64},\"label\":{\"type\":\"string\",\"maxLength\":120},\"value\":{\"type\":\"string\"},\"options\":{\"type\":\"array\",\"maxItems\":50,\"items\":{\"type\":\"object\",\"properties\":{\"value\":{\"type\":\"string\"},\"label\":{\"type\":\"string\"}}}}},\"required\":[\"name\",\"options\"]}"),
                    ComponentType.leaf("Toggle", INPUT,
                            "{\"type\":\"object\",\"properties\":{\"name\":{\"type\":\"string\",\"maxLength\":64},\"label\":{\"type\":\"string\",\"maxLength\":120},\"value\":{\"type\":\"boolean\"}},\"required\":[\"name\"]}"),
                    ComponentType.leaf("Button", INPUT,
                            "{\"type\":\"object\",\"properties\":{\"label\":{\"type\":\"string\",\"maxLength\":60},\"action\":{\"type\":\"string\",\"maxLength\":200},\"tone\":{\"enum\":[\"primary\",\"neutral\",\"danger\"]},\"disabled\":{\"type\":\"boolean\"}},\"required\":[\"label\",\"action\"]}"),

                    // ---------------- DATA ----------------
                    ComponentType.leaf("MetricCard", DATA,
                            "{\"type\":\"object\",\"properties\":{\"label\":{\"type\":\"string\",\"maxLength\":80},\"value\":{\"type\":[\"number\",\"string\"]},\"unit\":{\"type\":\"string\",\"maxLength\":16},\"delta\":{\"type\":\"number\"},\"hint\":{\"type\":\"string\",\"maxLength\":120},\"tone\":{\"enum\":[\"neutral\",\"accent\",\"success\",\"warning\",\"danger\"]},\"spark\":{\"type\":\"array\",\"maxItems\":200,\"items\":{\"type\":\"number\"}},\"goodWhen\":{\"enum\":[\"up\",\"down\"]}}},\"required\":[\"label\",\"value\"]}"),
                    ComponentType.leaf("Table", DATA,
                            "{\"type\":\"object\",\"properties\":{\"columns\":{\"type\":\"array\",\"maxItems\":12,\"items\":{\"type\":\"object\"}},\"rows\":{\"type\":\"array\",\"maxItems\":500,\"items\":{\"type\":\"array\"}},\"dense\":{\"type\":\"boolean\"}},\"required\":[\"columns\",\"rows\"]}"),
                    ComponentType.leaf("ChartLine", DATA,
                            "{\"type\":\"object\",\"properties\":{\"xLabels\":{\"type\":\"array\",\"maxItems\":2000,\"items\":{\"type\":\"string\"}},\"series\":{\"type\":\"array\",\"maxItems\":8,\"items\":{\"type\":\"object\"}},\"height\":{\"type\":\"integer\",\"minimum\":80,\"maximum\":600}},\"required\":[\"series\"]}"),
                    ComponentType.leaf("ChartBar", DATA,
                            "{\"type\":\"object\",\"properties\":{\"xLabels\":{\"type\":\"array\",\"maxItems\":2000,\"items\":{\"type\":\"string\"}},\"series\":{\"type\":\"array\",\"maxItems\":8,\"items\":{\"type\":\"object\"}},\"height\":{\"type\":\"integer\",\"minimum\":80,\"maximum\":600}},\"required\":[\"series\"]}"),
                    ComponentType.leaf("Histogram", DATA,
                            "{\"type\":\"object\",\"properties\":{\"bins\":{\"type\":\"array\",\"maxItems\":200,\"items\":{\"type\":\"number\"}},\"counts\":{\"type\":\"array\",\"maxItems\":200,\"items\":{\"type\":\"number\"}},\"p10\":{\"type\":\"number\"},\"p50\":{\"type\":\"number\"},\"p90\":{\"type\":\"number\"},\"unit\":{\"type\":\"string\",\"maxLength\":16}},\"required\":[\"bins\",\"counts\"]}"),
                    ComponentType.leaf("KeyValue", DATA,
                            "{\"type\":\"object\",\"properties\":{\"items\":{\"type\":\"array\",\"maxItems\":50,\"items\":{\"type\":\"object\",\"properties\":{\"label\":{\"type\":\"string\"},\"value\":{\"type\":[\"string\",\"number\"]}}}}},\"required\":[\"items\"]}"),
                    ComponentType.container("KpiRail", DATA,
                            "{\"type\":\"object\",\"properties\":{\"label\":{\"type\":\"string\",\"maxLength\":80}}}", 6),
                    ComponentType.leaf("RankList", DATA,
                            "{\"type\":\"object\",\"properties\":{\"title\":{\"type\":\"string\",\"maxLength\":120},\"valueLabel\":{\"type\":\"string\",\"maxLength\":40},\"items\":{\"type\":\"array\",\"maxItems\":12,\"items\":{\"type\":\"object\",\"properties\":{\"label\":{\"type\":\"string\",\"maxLength\":120},\"hint\":{\"type\":\"string\",\"maxLength\":160},\"value\":{\"type\":\"string\",\"maxLength\":40},\"meter\":{\"type\":\"number\",\"minimum\":0,\"maximum\":100},\"tone\":{\"enum\":[\"neutral\",\"accent\",\"success\",\"warning\",\"danger\"]}},\"required\":[\"label\"]}}},\"required\":[\"items\"]}"),
                    ComponentType.leaf("Sparkline", DATA,
                            "{\"type\":\"object\",\"properties\":{\"values\":{\"type\":\"array\",\"maxItems\":200,\"items\":{\"type\":\"number\"}},\"tone\":{\"enum\":[\"muted\",\"accent\",\"success\",\"warning\",\"danger\"]},\"height\":{\"type\":\"integer\",\"minimum\":12,\"maximum\":80}},\"required\":[\"values\"]}"),
                    ComponentType.leaf("Stat", DATA,
                            "{\"type\":\"object\",\"properties\":{\"label\":{\"type\":\"string\",\"maxLength\":80},\"value\":{\"type\":[\"string\",\"number\"]},\"hint\":{\"type\":\"string\",\"maxLength\":160}},\"required\":[\"label\",\"value\"]}"),

                    // ---------------- GRAPH / PROCESS ----------------
                    ComponentType.leaf2d3d("GraphCanvas", GRAPH,
                            "{\"type\":\"object\",\"properties\":{\"graphId\":{\"type\":\"string\"},\"nodes\":{\"type\":\"array\",\"maxItems\":500,\"items\":{\"type\":\"object\"}},\"edges\":{\"type\":\"array\",\"maxItems\":2000,\"items\":{\"type\":\"object\"}},\"highlight\":{\"type\":\"array\",\"maxItems\":500,\"items\":{\"type\":\"string\"}},\"height\":{\"type\":\"integer\",\"minimum\":160,\"maximum\":1400}}}"),
                    ComponentType.leaf("TraceStep", TRACE,
                            "{\"type\":\"object\",\"properties\":{\"stepId\":{\"type\":\"string\",\"maxLength\":32},"
                                    + "\"title\":{\"type\":\"string\",\"maxLength\":160},"
                                    + "\"layers\":{\"type\":\"integer\",\"minimum\":0,\"maximum\":9},"
                                    + "\"selected\":{\"type\":\"boolean\"}},\"required\":[\"stepId\",\"title\"]}"),
                    ComponentType.leaf("TraceLayers", TRACE,
                            "{\"type\":\"object\",\"properties\":{\"rows\":{\"type\":\"array\",\"maxItems\":40,"
                                    + "\"items\":{\"type\":\"object\"}}},\"required\":[\"rows\"]}"),
                    ComponentType.leaf("TraceSource", TRACE,
                            "{\"type\":\"object\",\"properties\":{\"label\":{\"type\":\"string\",\"maxLength\":200},"
                                    + "\"source\":{\"type\":\"string\",\"maxLength\":240},"
                                    + "\"status\":{\"type\":\"string\",\"maxLength\":24}},\"required\":[\"label\",\"source\"]}"),
                    ComponentType.leaf("TraceLens", TRACE,
                            "{\"type\":\"object\",\"properties\":{\"name\":{\"type\":\"string\",\"maxLength\":24},"
                                    + "\"title\":{\"type\":\"string\",\"maxLength\":60},"
                                    + "\"selected\":{\"type\":\"boolean\"}},\"required\":[\"name\",\"title\"]}"),
                    ComponentType.leaf("TraceGap", TRACE,
                            "{\"type\":\"object\",\"properties\":{\"reason\":{\"type\":\"string\",\"maxLength\":200},"
                                    + "\"source\":{\"type\":\"string\",\"maxLength\":240}},\"required\":[\"reason\"]}"),
                    ComponentType.leaf3d("Scene3D", GRAPH,
                            "{\"type\":\"object\",\"properties\":{\"graphId\":{\"type\":\"string\"},"
                                    + "\"sceneId\":{\"type\":\"string\",\"pattern\":\"^[a-z0-9][a-z0-9._-]{0,63}$\"},"
                                    + "\"yaw\":{\"type\":\"number\",\"minimum\":-180,\"maximum\":180},"
                                    + "\"pitch\":{\"type\":\"number\",\"minimum\":-89,\"maximum\":89},"
                                    + "\"zoom\":{\"type\":\"number\",\"minimum\":0.2,\"maximum\":6},"
                                    + "\"height\":{\"type\":\"integer\",\"minimum\":200,\"maximum\":1400},"
                                    + "\"mode\":{\"enum\":[\"2d\",\"3d\"]},"
                                    + "\"density\":{\"enum\":[\"comfortable\",\"compact\"]},"
                                    + "\"maxRows\":{\"type\":\"integer\",\"minimum\":3,\"maximum\":40}},"
                                    + "\"not\":{\"required\":[\"graphId\",\"sceneId\"]}}"),
                    ComponentType.leaf("NodeInspector", GRAPH,
                            "{\"type\":\"object\",\"properties\":{\"nodeId\":{\"type\":\"string\"},\"title\":{\"type\":\"string\",\"maxLength\":160},\"fields\":{\"type\":\"array\",\"maxItems\":50,\"items\":{\"type\":\"object\"}}},\"required\":[\"nodeId\"]}"),
                    ComponentType.leaf("CriticalPath", GRAPH,
                            "{\"type\":\"object\",\"properties\":{\"path\":{\"type\":\"array\",\"maxItems\":200,\"items\":{\"type\":\"string\"}},\"unit\":{\"type\":\"string\",\"maxLength\":16},\"duration\":{\"type\":\"number\"}},\"required\":[\"path\"]}"),
                    ComponentType.leaf("ScenarioCompare", GRAPH,
                            "{\"type\":\"object\",\"properties\":{\"baselineLabel\":{\"type\":\"string\"},\"targetLabel\":{\"type\":\"string\"},\"goodWhen\":{\"enum\":[\"up\",\"down\"]},\"rows\":{\"type\":\"array\",\"maxItems\":100,\"items\":{\"type\":\"object\"}}}}"),

                    // ---------------- AGENT ----------------
                    ComponentType.leaf("ToolCall", AGENT,
                            "{\"type\":\"object\",\"properties\":{\"name\":{\"type\":\"string\",\"maxLength\":80},\"args\":{\"type\":\"object\"},\"status\":{\"enum\":[\"pending\",\"ok\",\"error\"]},\"durationMs\":{\"type\":\"number\"}},\"required\":[\"name\"]}"),
                    ComponentType.leaf("ApprovalGate", AGENT,
                            "{\"type\":\"object\",\"properties\":{\"title\":{\"type\":\"string\",\"maxLength\":160},\"message\":{\"type\":\"string\",\"maxLength\":2000},\"token\":{\"type\":\"string\",\"maxLength\":120},\"approveLabel\":{\"type\":\"string\",\"maxLength\":60},\"rejectLabel\":{\"type\":\"string\",\"maxLength\":60}},\"required\":[\"title\",\"token\"]}"),
                    ComponentType.leaf("Progress", AGENT,
                            "{\"type\":\"object\",\"properties\":{\"label\":{\"type\":\"string\",\"maxLength\":120},\"value\":{\"type\":\"number\"},\"max\":{\"type\":\"number\"}},\"required\":[\"label\"]}"),

                    // ---------------- CHAT (chat@1) ----------------
                    // Chat is a surface like any other: these five components are what make the
                    // conversation embeddable in a generated view instead of being private HTML.
                    ComponentType.container("MessageList", CONTENT,
                            "{\"type\":\"object\",\"properties\":{\"density\":{\"enum\":[\"compact\",\"cozy\"]}}}", 500),
                    ComponentType.leaf("Message", CONTENT,
                            "{\"type\":\"object\",\"properties\":{\"role\":{\"enum\":[\"user\",\"assistant\",\"system\"]},\"text\":{\"type\":\"string\",\"maxLength\":20000},\"at\":{\"type\":\"string\",\"maxLength\":40}},\"required\":[\"role\",\"text\"]}"),
                    ComponentType.leaf("Composer", INPUT,
                            "{\"type\":\"object\",\"properties\":{\"placeholder\":{\"type\":\"string\",\"maxLength\":160},\"action\":{\"type\":\"string\",\"maxLength\":80},\"disabled\":{\"type\":\"boolean\"}}}"),
                    ComponentType.leaf("StatusLine", CONTENT,
                            "{\"type\":\"object\",\"properties\":{\"text\":{\"type\":\"string\",\"maxLength\":300},\"tone\":{\"enum\":[\"muted\",\"accent\",\"success\",\"warning\",\"danger\"]}}}"),
                    ComponentType.leaf("ToolTrace", AGENT,
                            "{\"type\":\"object\",\"properties\":{\"name\":{\"type\":\"string\",\"maxLength\":80},\"ok\":{\"type\":\"boolean\"},\"ms\":{\"type\":\"number\"},\"args\":{\"type\":\"string\",\"maxLength\":200}}}")
            );
        }
    }
}
