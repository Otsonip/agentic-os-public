package fi.otsonip.agentic.app.render;

import fi.otsonip.agentic.core.protocol.UiProtocol.Component;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.registry.UiValidator;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A stored scene is referenced by id and delivered to the client. The server must not silently
 * project something else under that id, so the two sources are mutually exclusive and the bad
 * combination is refused by the same validator the model already gets errors from.
 */
class SceneMountTest {

    private static Surface surface(Map<String, Object> props) {
        Component c = new Component("s", "Scene3D", props, List.of());
        return new Surface("1.0", "scene-view", "s", Map.of("s", c));
    }

    private static java.util.Set<String> errors(Map<String, Object> props) {
        var registry = ComponentRegistry.standard();
        var result = new UiValidator(registry).validate(surface(props));
        return new java.util.LinkedHashSet<>(result.errors() == null ? List.of() : result.errors());
    }

    @Test
    void aStoredSceneRendersAMountPointWithItsId() {
        String html = new UiRenderer().render(surface(Map.of("sceneId", "halli-1", "height", 360)),
                UiRenderer.Context.of(Bindings.empty()));

        assertTrue(html.contains("data-scene=\"halli-1\""), html);
        assertTrue(html.contains("min-height:360px"), html);
        assertFalse(html.contains("No graph"), "a stored scene must not fall back to the graph path");
    }

    @Test
    void theTwoSourcesAreMutuallyExclusive() {
        var both = errors(Map.of("sceneId", "halli-1", "graphId", "g-1"));

        assertFalse(both.isEmpty(), "one scene, one source");
    }

    @Test
    void aSceneIdThatIsNotASlugIsRefused() {
        assertFalse(errors(Map.of("sceneId", "../halli")).isEmpty(), "a scene id is a filename");
    }

    @Test
    void aStoredSceneAloneIsValid() {
        assertTrue(errors(Map.of("sceneId", "halli-1")).isEmpty(), errors(Map.of("sceneId", "halli-1")).toString());
    }

    @Test
    void stereoIsTwoEyesOfOneScene() {
        String html = new UiRenderer().render(
                surface(Map.of("sceneId", "halli-1", "mode", "3d", "density", "compact", "maxRows", 6)),
                UiRenderer.Context.of(Bindings.empty()));

        assertTrue(html.contains("scene3d-sbs"), html);
        assertTrue(html.contains("data-eye=\"left\""), html);
        assertTrue(html.contains("data-eye=\"right\""), html);
        assertEquals(2, html.split("data-scene=", -1).length - 1, "both eyes look at the same scene");
        assertTrue(html.contains("data-density=\"compact\""), html);
        assertTrue(html.contains("data-max-rows=\"6\""), html);
    }

    @Test
    void aDensityDefaultIsNamedRatherThanImplied() {
        String html = new UiRenderer().render(surface(Map.of("sceneId", "halli-1")),
                UiRenderer.Context.of(Bindings.empty()));

        assertTrue(html.contains("data-mode=\"2d\""), html);
        assertTrue(html.contains("data-density=\"comfortable\""), html);
        assertTrue(html.contains("data-max-rows=\"8\""), "8 rows is the stated default, not a hidden one");
    }

    @Test
    void anUnknownModeIsRefused() {
        assertFalse(errors(Map.of("sceneId", "halli-1", "mode", "xr")).isEmpty(), "2d or 3d, nothing else");
    }
}
