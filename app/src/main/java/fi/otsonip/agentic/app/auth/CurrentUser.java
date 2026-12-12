package fi.otsonip.agentic.app.auth;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Who is making this request.
 *
 * <p>Read from the security context rather than passed through every layer: the LLM router needs a
 * user only to pick the right key and model, and threading a user id through the tool loop would
 * touch a dozen signatures for no benefit. Background threads (workflow runner) simply see no user,
 * which the router treats as "environment key, auto chain".
 */
@Component
public class CurrentUser {

    public String username() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            return null;
        }
        return auth.getName();
    }

    public String id(UserStore users) {
        String name = username();
        return name == null ? null : users.byUsername(name).map(UserStore.User::id).orElse(null);
    }
}
