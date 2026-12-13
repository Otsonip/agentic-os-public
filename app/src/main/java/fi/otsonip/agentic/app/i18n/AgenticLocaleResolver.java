package fi.otsonip.agentic.app.i18n;

import fi.otsonip.agentic.app.auth.UserStore;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.LocaleResolver;

import java.time.Duration;
import java.util.Locale;

/**
 * Which language this request speaks.
 *
 * <p>Order, first hit wins:
 * <ol>
 *   <li>the signed-in user's saved setting — an account keeps its language across devices;</li>
 *   <li>the {@code agentic_lang} cookie — needed on /login and /signup, where there is no user yet;</li>
 *   <li>{@code Accept-Language} — a first visit in an English browser gets English;</li>
 *   <li>English.</li>
 * </ol>
 *
 * <p>Deliberately not a URL prefix ({@code /en/chat}): that would break every existing route, the
 * palette's links and {@code StaticShellTest}, for a benefit this product does not need yet.
 */
public class AgenticLocaleResolver implements LocaleResolver {

    private final UserStore users;

    public AgenticLocaleResolver(UserStore users) {
        this.users = users;
    }

    @Override
    public Locale resolveLocale(HttpServletRequest request) {
        String saved = savedLanguage();
        if (Languages.supported(saved)) {
            return Languages.of(saved);
        }
        String cookie = cookie(request);
        if (Languages.supported(cookie)) {
            return Languages.of(cookie);
        }
        return Languages.best(request.getHeader("Accept-Language"));
    }

    @Override
    public void setLocale(HttpServletRequest request, HttpServletResponse response, Locale locale) {
        ResponseCookie cookie = ResponseCookie.from(Languages.COOKIE, Languages.tag(locale))
                .path("/")
                .maxAge(Duration.ofDays(365))
                .sameSite("Lax")
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    /** Only a real (non-anonymous) principal has a stored preference. */
    private String savedLanguage() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            return null;
        }
        String name = auth.getName();
        if (name == null || name.isBlank()) {
            return null;
        }
        try {
            return users.settingsFor(name).language();
        } catch (RuntimeException e) {
            return null; // a broken user record must not break rendering
        }
    }

    private static String cookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie c : cookies) {
            if (Languages.COOKIE.equals(c.getName())) {
                return c.getValue();
            }
        }
        return null;
    }
}
