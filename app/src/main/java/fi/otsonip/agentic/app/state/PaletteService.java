package fi.otsonip.agentic.app.state;

import fi.otsonip.agentic.app.agent.AgentService;
import fi.otsonip.agentic.app.i18n.Languages;
import fi.otsonip.agentic.app.i18n.Messages;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The Ctrl+K index: one flat list of everything you can go to.
 *
 * <p>Deliberately built on the server and filtered in the browser. A fixed menu cannot list views
 * that are created while you work; an index can. Filtering client-side means typing never waits for
 * the network — the whole point of a command palette.
 *
 * <p>Labels are localized when the index is built: the browser filters whatever the server sent, so
 * switching language costs one request, not a translation table on the client.
 */
@Service
public class PaletteService {

    public record Item(String kind, String label, String hint, String url) {
    }

    private final ViewStateStore views;
    private final AgentService agent;
    private final Messages messages;

    public PaletteService(ViewStateStore views, AgentService agent, Messages messages) {
        this.views = views;
        this.agent = agent;
        this.messages = messages == null ? Messages.defaults() : messages;
    }

    public List<Item> items(String userId) {
        return items(userId, Languages.DEFAULT);
    }

    public List<Item> items(String userId, Locale locale) {
        Locale l = Languages.normalise(locale);
        List<Item> out = new ArrayList<>();
        out.add(new Item("command", messages.t("palette.command.home", l), messages.t("palette.command.home.hint", l), "/"));
        out.add(new Item("command", messages.t("palette.command.chat", l), messages.t("palette.command.chat.hint", l), "/chat"));
        out.add(new Item("command", messages.t("palette.command.view", l), messages.t("palette.command.view.hint", l), "/view"));
        out.add(new Item("command", messages.t("palette.command.settings", l), messages.t("palette.command.settings.hint", l), "/settings"));
        out.add(new Item("command", messages.t("palette.command.docs", l), messages.t("palette.command.docs.hint", l), "/docs"));
        out.add(new Item("command", messages.t("palette.command.workspace3d", l),
                messages.t("palette.command.workspace3d.hint", l), "/workspace3d"));

        for (ViewStateStore.SavedView v : views.list(userId)) {
            out.add(new Item("view", v.title(),
                    messages.t("palette.view.updated", l, shortTime(v.updatedAt())), "/view/" + v.id()));
        }
        for (String graph : agent.demoGraphNames()) {
            out.add(new Item("graph", graph, messages.t("palette.graph.hint", l),
                    "/chat?q=" + enc(messages.t("palette.demo.prompt", l, graph))));
        }
        return out;
    }

    private static String shortTime(String iso) {
        if (iso == null) {
            return "";
        }
        return iso.length() >= 16 ? iso.substring(11, 16) : iso;
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
