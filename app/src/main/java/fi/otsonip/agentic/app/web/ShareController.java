package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.app.access.ShareService;
import fi.otsonip.agentic.app.agent.AgentService;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import java.security.Principal;
import java.util.Map;

/**
 * F3/H4: the shared view and its one-way door.
 *
 * <p>Under {@code /shared/}, not {@code /view/}: {@code /view/{slug}} already belongs to saved views,
 * and two handlers on one pattern is an Ambiguous handler error at the worst possible moment. The
 * first live request found this, which is why the path is worth saying out loud.
 *
 * <p>A link shows the same rendered truth at the same version, with no controls — the surface comes
 * from the owner's session, so a viewer sees what the owner sees, not a copy that drifts.
 *
 * <p>The write endpoints under a share exist only to refuse. A 403 with a reason is a decision the
 * viewer can act on; a silent no-op looks like a broken page.
 */
@Controller
public class ShareController {

    private final ShareService shares;
    private final AgentService agent;

    public ShareController(ShareService shares, AgentService agent) {
        this.shares = shares;
        this.agent = agent;
    }

    /** Creates a link for the caller's own view. Re-sharing returns the same link. */
    @PostMapping("/api/view/share")
    @ResponseBody
    public Map<String, Object> share(HttpSession session, Principal principal) {
        String owner = principal == null ? "anonymous" : principal.getName();
        var share = shares.share(session.getId(), owner);
        return Map.of("token", share.token(), "url", "/shared/" + share.token(),
                "viewId", share.viewId(), "owner", share.owner());
    }

    @PostMapping("/api/view/share/revoke")
    @ResponseBody
    public Map<String, Object> revoke(@RequestParam String token) {
        return Map.of("revoked", shares.revoke(token));
    }

    /** The read-only view. No controls are rendered and nothing can be posted from here. */
    @GetMapping("/shared/{token}")
    @ResponseBody
    public ResponseEntity<String> view(@PathVariable String token) {
        var share = shares.resolve(token);
        if (share.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(PageViews.shareMissing());
        }
        return ResponseEntity.ok(PageViews.sharedView(agent.surfaceHtml(share.get().viewId()),
                share.get().owner()));
    }

    // ---- the one-way door: these exist to say no -------------------------------------------------

    @PostMapping("/shared/{token}/checkout")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> checkout(@PathVariable String token) {
        return refuse(token, "checkout");
    }

    @PostMapping("/shared/{token}/patch")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> patch(@PathVariable String token) {
        return refuse(token, "patch");
    }

    private ResponseEntity<Map<String, Object>> refuse(String token, String action) {
        if (shares.resolve(token).isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("ok", false, "error", "unknown token"));
        }
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                "ok", false,
                "error", PageViews.shareRefusal(action),
                "action", action));
    }
}
