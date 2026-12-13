package fi.otsonip.agentic.app.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;

import java.io.IOException;

/**
 * One answer for "you may not", whichever filter asked the question.
 *
 * <p>Two problems this exists to fix, both visible in the log as
 * <em>"Unable to handle the Spring Security Exception because the response is already committed"</em>:
 *
 * <ul>
 *   <li>an {@code /api/} caller was being redirected to an HTML login page it cannot render — a
 *       client asking for JSON should be told 401/403 in JSON;</li>
 *   <li>an async (SSE) response that had already begun was having a redirect written over it, which
 *       produces that stack trace and then a truncated body on the client.</li>
 * </ul>
 *
 * <p>The rule is short: if the request is committed, do nothing at all — the client already has its
 * answer and half a second body is worse than a clean truncation. If it is not committed, API calls
 * get JSON and pages get the login page.
 */
public final class SecurityErrors {

    private static final Logger log = LoggerFactory.getLogger(SecurityErrors.class);

    private static final String JSON = "application/json";

    private SecurityErrors() {
    }

    /** Not authenticated. */
    public static final AuthenticationEntryPoint ENTRY_POINT = (request, response, failure) ->
            answer(request, response, 401, "not authenticated", failure);

    /** Authenticated but not allowed (CSRF included, because Spring reports it as denied). */
    public static final AccessDeniedHandler DENIED = (request, response, failure) ->
            answer(request, response, 403, "access denied", failure);

    private static void answer(HttpServletRequest request, HttpServletResponse response,
                               int status, String reason, RuntimeException failure) throws IOException {
        if (response.isCommitted()) {
            // The body is already on the wire. Writing again would corrupt it and log a stack trace
            // that says nothing about the cause; the cause is in the line below instead.
            log.warn("{} {} denied after the response was committed ({}) — left as is",
                    request.getMethod(), request.getRequestURI(), reason);
            return;
        }
        if (wantsJson(request)) {
            response.setStatus(status);
            response.setContentType(JSON);
            response.setCharacterEncoding("UTF-8");
            response.getWriter().write("{\"ok\":false,\"status\":" + status
                    + ",\"error\":\"" + reason + "\"}");
            return;
        }
        if (status == 401) {
            String target = request.getContextPath() + "/login";
            response.sendRedirect(target);
            return;
        }
        response.setStatus(status);
        response.setContentType("text/plain");
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("403 — " + reason);
    }

    /**
     * A request wants JSON when it says so, or when it is an API path. Path-based too on purpose:
     * an SSE client sends no {@code Accept} header it can rely on.
     */
    static boolean wantsJson(HttpServletRequest request) {
        String path = request.getRequestURI();
        if (path.startsWith("/api/") || path.contains("/api?")) {
            return true;
        }
        String accept = request.getHeader("Accept");
        return accept != null && accept.contains(JSON) && !accept.contains("text/html");
    }
}
