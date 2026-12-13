package fi.otsonip.agentic.app.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Dev convenience with an explicit escape hatch.
 *
 * <p>In {@code agentic.auth.mode=dev} every anonymous request runs as the {@code dev} user, so the
 * app opens without a login round-trip. Logging out sets a one-byte cookie that suppresses the
 * auto-login; a manual login clears it again. Without that cookie the logout button would appear
 * broken, because the filter would sign the user straight back in on the very next request.
 */
public final class DevAutoLoginFilter extends OncePerRequestFilter {

    public static final String OPTOUT_COOKIE = "agentic_dev_optout";

    private static final List<String> SKIP_PREFIXES = List.of(
            "/login", "/signup", "/logout", "/app.css", "/htmx.min.js", "/favicon.ico", "/actuator");

    private final UserStore users;

    public DevAutoLoginFilter(UserStore users) {
        this.users = users;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        boolean skipped = SKIP_PREFIXES.stream().anyMatch(path::startsWith);
        if (skipped || optedOut(request) || SecurityContextHolder.getContext().getAuthentication() != null) {
            chain.doFilter(request, response);
            return;
        }
        UserStore.User dev = users.ensureDev();
        var auth = new UsernamePasswordAuthenticationToken(dev.username(), "dev-session",
                List.of(new SimpleGrantedAuthority("ROLE_" + dev.role())));
        SecurityContextHolder.getContext().setAuthentication(auth);
        try {
            chain.doFilter(request, response);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private static boolean optedOut(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return false;
        }
        for (Cookie c : cookies) {
            if (OPTOUT_COOKIE.equals(c.getName()) && "1".equals(c.getValue())) {
                return true;
            }
        }
        return false;
    }
}
