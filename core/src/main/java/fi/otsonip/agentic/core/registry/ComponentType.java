package fi.otsonip.agentic.core.registry;

/**
 * A single entry of the generative-UI component library.
 *
 * <p>The library is the contract between the LLM and the renderer: if a type is not here, the
 * LLM cannot use it. Adding a component means adding a schema entry here plus one renderer
 * implementation in the app module — never a new ad-hoc protocol.
 *
 * @param id            stable protocol id, e.g. {@code Slider}
 * @param category      grouping used when the schema is described to the LLM
 * @param propsSchema   JSON Schema (draft-07) for the {@code props} object
 * @param acceptsChildren whether child ids may be attached
 * @param maxChildren   upper bound for children, 0 when {@code acceptsChildren} is false
 */
public record ComponentType(
        String id,
        Category category,
        String propsSchema,
        boolean acceptsChildren,
        int maxChildren,
        java.util.List<String> projections) {

    public enum Category {LAYOUT, CONTENT, INPUT, DATA, GRAPH, AGENT, LEGAL, TRACE}

    public ComponentType {
        projections = projections == null || projections.isEmpty()
                ? java.util.List.of("2d") : java.util.List.copyOf(projections);
    }

    public static ComponentType leaf(String id, Category category, String propsSchema) {
        return new ComponentType(id, category, propsSchema, false, 0, java.util.List.of("2d"));
    }

    /** A leaf that can render both flat and in a spatial scene from the same props. */
    public static ComponentType leaf2d3d(String id, Category category, String propsSchema) {
        return new ComponentType(id, category, propsSchema, false, 0, java.util.List.of("2d", "3d"));
    }

    /** A leaf that only exists in a spatial scene. */
    public static ComponentType leaf3d(String id, Category category, String propsSchema) {
        return new ComponentType(id, category, propsSchema, false, 0, java.util.List.of("3d"));
    }

    public static ComponentType container(String id, Category category, String propsSchema, int maxChildren) {
        return new ComponentType(id, category, propsSchema, true, maxChildren, java.util.List.of("2d"));
    }

    public boolean supports2d() {
        return projections.contains("2d");
    }

    public boolean supports3d() {
        return projections.contains("3d");
    }
}
