package fi.otsonip.agentic.app.auth;

import jakarta.servlet.http.HttpServletResponse;
import fi.otsonip.agentic.app.i18n.Messages;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.regex.Pattern;

/**
 * Login and account creation. Both pages must work with no model, no key and no session — they are
 * the only part of the UI that can never be generated.
 */
@Controller
public class AuthController {

    private static final Pattern USERNAME = Pattern.compile("^[A-Za-z0-9._-]{3,32}$");
    private static final int MIN_PASSWORD = 10;

    private final UserStore users;
    private final boolean devMode;
    private final String registration;
    private final String invite;
    private final Messages messages;

    public AuthController(Messages messages, UserStore users,
                          @Value("${agentic.auth.mode:off}") String mode,
                          @Value("${agentic.auth.registration:open}") String registration,
                          @Value("${agentic.auth.invite:}") String invite) {
        this.messages = messages;
        this.users = users;
        this.devMode = "dev".equalsIgnoreCase(mode);
        this.registration = registration == null ? "open" : registration.trim().toLowerCase();
        this.invite = invite == null ? "" : invite.trim();
    }

    @GetMapping("/login")
    public String login(@RequestParam(required = false) String error,
                        @RequestParam(required = false) String logout,
                        @RequestParam(required = false) String created,
                        Model model) {
        model.addAttribute("error", error != null);
        model.addAttribute("logout", logout != null);
        model.addAttribute("created", created != null);
        model.addAttribute("devMode", devMode);
        model.addAttribute("registrationOpen", !"closed".equals(registration));
        return "login";
    }

    /** Escape hatch from the dev auto-login: clears the opt-out cookie and lets the filter take over. */
    @GetMapping("/dev/login")
    public String devLogin(HttpServletResponse response) {
        response.addHeader("Set-Cookie",
                DevAutoLoginFilter.OPTOUT_COOKIE + "=; Path=/; Max-Age=0; HttpOnly; SameSite=Lax");
        return "redirect:/";
    }

    @GetMapping("/signup")
    public String signupForm(Model model) {
        model.addAttribute("registrationMode", registration);
        model.addAttribute("inviteRequired", "invite".equals(registration));
        model.addAttribute("closed", "closed".equals(registration));
        model.addAttribute("firstUser", users.count() == 0);
        return "signup";
    }

    @PostMapping("/signup")
    public String signup(@RequestParam String username,
                         @RequestParam(required = false) String displayName,
                         @RequestParam String password,
                         @RequestParam(required = false) String password2,
                         @RequestParam(required = false) String inviteCode,
                         Model model) {
        model.addAttribute("registrationMode", registration);
        model.addAttribute("inviteRequired", "invite".equals(registration));
        model.addAttribute("closed", "closed".equals(registration));
        model.addAttribute("firstUser", users.count() == 0);
        model.addAttribute("username", username);
        model.addAttribute("displayName", displayName);

        if ("closed".equals(registration)) {
            return fail(model, messages.tHere("auth.error.closed"));
        }
        if ("invite".equals(registration) && !invite.isEmpty() && !invite.equals(inviteCode)) {
            return fail(model, messages.tHere("auth.error.invite"));
        }
        if (!USERNAME.matcher(username == null ? "" : username.trim()).matches()) {
            return fail(model, messages.tHere("auth.error.username"));
        }
        if (password == null || password.length() < MIN_PASSWORD) {
            return fail(model, messages.tHere("auth.error.password", MIN_PASSWORD));
        }
        if (password2 != null && !password2.isEmpty() && !password.equals(password2)) {
            return fail(model, messages.tHere("auth.error.mismatch"));
        }
        if (users.byUsername(username).isPresent()) {
            return fail(model, messages.tHere("auth.error.taken"));
        }
        String role = users.count() == 0 ? UserStore.ROLE_ADMIN : UserStore.ROLE_USER;
        users.create(username, password, displayName, role);
        return "redirect:/login?created=1";
    }

    private static String fail(Model model, String message) {
        model.addAttribute("error", message);
        return "signup";
    }
}
