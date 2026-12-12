package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.app.state.SceneFiles;
import fi.otsonip.agentic.core.scene.Scene;
import fi.otsonip.agentic.core.scene.SceneJson;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;

/**
 * A scene by id, as the wire format the viewer consumes.
 *
 * <p>The endpoint is deliberately dumb: it serves what {@code scene.emit} stored and nothing else.
 * It does not derive a scene from a graph, because a viewer that asks for a stored space must get
 * that space — deriving would let the picture and the id disagree.
 */
@RestController
@RequestMapping("/api/scene")
public class SceneController {

    @GetMapping(value = "/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> get(@PathVariable String id) {
        if (!SceneFiles.isValidId(id)) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(error("invalid scene id"));
        }
        Optional<Scene.Model> model = SceneFiles.load(SceneFiles.root(), id);
        return model
                .map(m -> ResponseEntity.ok(SceneJson.write(m)))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(error("no scene " + id)));
    }

    private static String error(String message) {
        return "{\"error\":\"" + message.replace("\"", "'") + "\"}";
    }
}
