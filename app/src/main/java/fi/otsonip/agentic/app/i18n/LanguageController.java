package fi.otsonip.agentic.app.i18n;

import fi.otsonip.agentic.app.auth.UserStore;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.LocaleResolver;

import java.security.Principal;
import java.util.Locale;

/**
 * Language switch. Sets the cookie always (so /login speaks the right language before anyone is
 * signed in) and the account setting when there is an account — the setting wins over the cookie on
 * the next request, which is what keeps a user's choice when they switch devices.
 *
 * <p>POST only: a language change is a state change, and a GET would let any link flip someone's UI.
 */
@Controller
public class LanguageController {

    private final LocaleResolver resolver;
    private final UserStore users;

    public LanguageController(LocaleResolver resolver, UserStore users) {
        this.resolver = resolver;
        this.users = users;
    }

    @PostMapping("/lang")
    public String switchLanguage(@RequestParam("lang") String lang,
                                 @RequestParam(value = "next", required = false) String next,
                                 Principal principal,
                                 HttpServletRequest request,
                                 HttpServletResponse response) {
        if (!Languages.supported(lang)) {
            return "redirect:" + safe(next);
        }
        Locale locale = Languages.of(lang);
        resolver.setLocale(request, response, locale);
        if (principal != null) {
            users.setLanguage(principal.getName(), Languages.tag(locale));
        }
        return "redirect:" + safe(next);
    }

    /** Only same-origin paths: an open redirect is a phishing gift. */
    static String safe(String next) {
        if (next == null || next.isBlank()) {
            return "/";
        }
        String trimmed = next.trim();
        if (!trimmed.startsWith("/") || trimmed.startsWith("//") || trimmed.contains("\\")) {
            return "/";
        }
        return trimmed;
    }
}
