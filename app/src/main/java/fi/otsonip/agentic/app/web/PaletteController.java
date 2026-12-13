package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.app.state.PaletteService;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;
import java.util.Map;

/**
 * Ctrl+K index endpoint. Small JSON on purpose: the client filters it without a round-trip per
 * keystroke, and it is cheap enough to refetch every time the palette opens.
 */
@RestController
public class PaletteController {

    private final PaletteService palette;

    public PaletteController(PaletteService palette) {
        this.palette = palette;
    }

    @GetMapping("/api/palette")
    public Map<String, Object> palette(Principal principal) {
        String user = principal == null ? "dev" : principal.getName();
        List<PaletteService.Item> items = palette.items(user, LocaleContextHolder.getLocale());
        return Map.of("items", items, "count", items.size());
    }
}
