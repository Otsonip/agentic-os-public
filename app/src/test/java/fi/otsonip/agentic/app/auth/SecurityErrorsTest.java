package fi.otsonip.agentic.app.auth;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * "You may not" answered once, correctly, and only if the answer has not already been sent.
 */
class SecurityErrorsTest {

    @Test
    void anApiCallerGetsJsonNotALoginPage() throws Exception {
        var request = new MockHttpServletRequest("POST", "/api/chat");
        var response = new MockHttpServletResponse();

        SecurityErrors.ENTRY_POINT.commence(request, response, new BadCredentialsException("x"));

        assertEquals(401, response.getStatus());
        assertTrue(response.getContentType().startsWith("application/json"), response.getContentType());
        assertTrue(response.getContentAsString().contains("\"ok\":false"));
    }

    @Test
    void aCommittedResponseIsLeftAlone() throws Exception {
        var request = new MockHttpServletRequest("GET", "/api/stream");
        var response = new MockHttpServletResponse();
        response.getOutputStream().write("event:delta\n".getBytes());
        response.flushBuffer();
        int statusBefore = response.getStatus();

        SecurityErrors.DENIED.handle(request, response, new AccessDeniedException("x"));

        assertEquals(statusBefore, response.getStatus(), "a sent response is not rewritten");
        assertTrue(response.getContentAsString().contains("event:delta"),
                "and its body is not corrupted: " + response.getContentAsString());
    }

    @Test
    void aPageGetsTheLoginRedirect() throws Exception {
        var request = new MockHttpServletRequest("GET", "/chat");
        var response = new MockHttpServletResponse();

        SecurityErrors.ENTRY_POINT.commence(request, response, new BadCredentialsException("x"));

        assertEquals(302, response.getStatus());
        assertEquals("/login", response.getRedirectedUrl());
    }

    @Test
    void aDeniedPageSaysForbiddenInText() throws Exception {
        var request = new MockHttpServletRequest("POST", "/workflow/run");
        var response = new MockHttpServletResponse();

        SecurityErrors.DENIED.handle(request, response, new AccessDeniedException("csrf"));

        assertEquals(403, response.getStatus());
        assertTrue(response.getContentType().startsWith("text/plain"));
        assertTrue(response.getContentAsString().contains("403"));
    }

    @Test
    void jsonIsAlsoRecognisedFromTheAcceptHeader() {
        var json = new MockHttpServletRequest("GET", "/data");
        json.addHeader("Accept", "application/json");
        var html = new MockHttpServletRequest("GET", "/data");
        html.addHeader("Accept", "text/html,application/xhtml+xml");

        assertTrue(SecurityErrors.wantsJson(json));
        assertEquals(false, SecurityErrors.wantsJson(html));
    }
}
