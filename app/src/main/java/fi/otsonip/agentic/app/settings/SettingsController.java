package fi.otsonip.agentic.app.settings;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.security.Principal;

/**
 * Per-user settings. Deliberately a plain server-rendered form: it must work before a model, a key
 * or even a valid surface exists. (Phase 2 turns this into a generated view; the static page stays
 * as the emergency route for a broken key.)
 */
@Controller
public class SettingsController {

    private final SettingsService settings;

    public SettingsController(SettingsService settings) {
        this.settings = settings;
    }

    @GetMapping("/settings")
    public String page(Principal principal, Model model,
                       @RequestParam(required = false) String ok,
                       @RequestParam(required = false) String err,
                       @RequestParam(required = false) String check) {
        model.addAttribute("settings", settings.view(principal.getName()));
        model.addAttribute("ok", ok);
        model.addAttribute("err", err);
        model.addAttribute("check", check);
        return "settings";
    }

    @PostMapping("/settings/model")
    public String saveModel(Principal principal,
                            @RequestParam(defaultValue = "AUTO") String mode,
                            @RequestParam(required = false) String modelId) {
        try {
            settings.saveModel(principal.getName(), mode, modelId);
            return "redirect:/settings?ok=Mallivalinta+tallennettu";
        } catch (IllegalArgumentException e) {
            return "redirect:/settings?err=" + enc(e.getMessage());
        }
    }

    @PostMapping("/settings/key")
    public String saveKey(Principal principal, @RequestParam("key") String key) {
        try {
            settings.saveKey(principal.getName(), key);
            return "redirect:/settings?ok=Avain+tallennettu+salattuna";
        } catch (RuntimeException e) {
            return "redirect:/settings?err=" + enc(e.getMessage());
        }
    }

    @PostMapping("/settings/key/delete")
    public String deleteKey(Principal principal) {
        settings.removeKey(principal.getName());
        return "redirect:/settings?ok=Avain+poistettu";
    }

    @PostMapping("/settings/test")
    public String test(Principal principal) {
        return "redirect:/settings?check=" + enc(settings.checkKey(principal.getName()));
    }

    private static String enc(String s) {
        return java.net.URLEncoder.encode(s == null ? "" : s, java.nio.charset.StandardCharsets.UTF_8);
    }
}
