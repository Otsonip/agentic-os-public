package fi.otsonip.agentic.app.web;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * W6.1: the 3D workspace is served by the app itself.
 *
 * <p>The check is deliberately about the files: a redirect to a page that is not in the jar is the
 * kind of "done" that fails on the first request.
 */
class Workspace3dTest {

    @Test
    void theRouteRedirectsToTheScene() throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new Workspace3dController()).build();

        mvc.perform(get("/workspace3d"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", "/workspace3d/index.html"));
    }

    @Test
    void theSceneAndItsModulesAreInTheStaticResources() {
        Path dir = Path.of("src/main/resources/static/workspace3d");
        assertTrue(Files.isDirectory(dir), "the workspace3d directory is missing: " + dir.toAbsolutePath());

        for (String file : new String[]{"index.html", "scene-gpu.js", "world.js", "props.js", "quat.js",
                "art/bar_counter.glb"}) {
            assertTrue(Files.isRegularFile(dir.resolve(file)),
                    "missing static resource: workspace3d/" + file);
        }
    }

    @Test
    void theSceneIsTheImplBOneNotACopyThatDrifts() throws Exception {
        String html = Files.readString(Path.of("src/main/resources/static/workspace3d/index.html"));

        assertTrue(html.contains("WebHID") || html.contains("navigator.hid"),
                "the scene must still be the head-tracked one");
        assertTrue(html.contains("scene-gpu.js"), "and must load the GPU renderer it was measured with");
    }
}
