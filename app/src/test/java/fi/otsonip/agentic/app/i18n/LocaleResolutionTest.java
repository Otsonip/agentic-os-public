package fi.otsonip.agentic.app.i18n;

import fi.otsonip.agentic.app.auth.UserStore;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The resolution order is a product decision, not an implementation detail: an account keeps its
 * language across devices, a browser without an account still gets its own language on /login, and
 * anything unknown lands on Finnish instead of throwing.
 */
class LocaleResolutionTest {

    @TempDir
    Path dir;

    private UserStore users;
    private AgenticLocaleResolver resolver;

    @BeforeEach
    void setUp() {
        users = new UserStore(dir.toString(), new BCryptPasswordEncoder(4));
        resolver = new AgenticLocaleResolver(users);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void signIn(String username) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(username, null, List.of()));
    }

    private static MockHttpServletRequest request(String acceptLanguage, String cookie) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (acceptLanguage != null) {
            request.addHeader("Accept-Language", acceptLanguage);
        }
        if (cookie != null) {
            request.setCookies(new Cookie(Languages.COOKIE, cookie));
        }
        return request;
    }

    @Test
    void userSettingBeatsCookieAndHeader() {
        users.create("alice", "salasana123", "Alice", UserStore.ROLE_USER);
        users.setLanguage("alice", "en");
        signIn("alice");

        Locale locale = resolver.resolveLocale(request("fi-FI,fi;q=0.9", "fi"));

        assertEquals("en", locale.getLanguage());
    }

    @Test
    void cookieSpeaksBeforeAnyoneIsSignedIn() {
        Locale locale = resolver.resolveLocale(request("fi-FI", "en"));

        assertEquals("en", locale.getLanguage());
    }

    @Test
    void browserLanguageIsUsedOnFirstVisit() {
        assertEquals("en", resolver.resolveLocale(request("en-GB,en;q=0.9", null)).getLanguage());
        assertEquals("fi", resolver.resolveLocale(request("fi-FI,fi;q=0.9", null)).getLanguage());
    }

    @Test
    void qValuesDecideWhichSupportedLanguageWins() {
        assertEquals("en", Languages.best("de-DE,en;q=0.8,fi;q=0.5").getLanguage());
        assertEquals("fi", Languages.best("de-DE,fi;q=0.8,en;q=0.5").getLanguage());
    }

    @Test
    void unknownInputFallsBackToEnglish() {
        assertEquals("en", Languages.best(null).getLanguage());
        assertEquals("en", Languages.best("sv-SE,de;q=0.5").getLanguage());
        assertEquals("en", resolver.resolveLocale(request("de-DE", "klingon")).getLanguage());
    }

    /** Setting the language must be visible in the cookie header the browser will store. */
    @Test
    void setLocaleWritesTheCookie() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        resolver.setLocale(new MockHttpServletRequest(), response, Languages.ENGLISH);

        String header = response.getHeader("Set-Cookie");
        assertTrue(header != null && header.contains(Languages.COOKIE + "=en"), "header was: " + header);
        assertTrue(header.contains("Path=/"), header);
    }
}
