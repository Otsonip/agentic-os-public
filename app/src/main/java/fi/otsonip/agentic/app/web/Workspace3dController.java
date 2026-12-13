package fi.otsonip.agentic.app.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * The 3D workspace, phase 1: the impl-B scene served by the app instead of a second web server.
 *
 * <p>Why a redirect instead of a rendered page: the scene is a self-contained WebGPU/WebHID document
 * with its own module imports and relative asset paths. Serving it as a static file keeps it exactly
 * the thing that was measured on the glasses, instead of a copy that drifts. The shell (and therefore
 * the way back) arrives in phase 2, when the scene is fed by `scene.emit` rather than by its own demo.
 */
@Controller
public class Workspace3dController {

    @GetMapping("/workspace3d")
    public String page() {
        return "redirect:/workspace3d/index.html";
    }
}
