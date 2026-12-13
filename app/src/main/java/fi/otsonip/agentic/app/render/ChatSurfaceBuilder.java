package fi.otsonip.agentic.app.render;

import fi.otsonip.agentic.app.agent.AgentSession;
import fi.otsonip.agentic.app.i18n.Languages;
import fi.otsonip.agentic.app.i18n.Messages;
import fi.otsonip.agentic.core.protocol.UiProtocol;
import fi.otsonip.agentic.core.protocol.UiProtocol.Component;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Chat as a surface (D15), built by code rather than by the model.
 *
 * <p>Every fragment the chat streams — a bubble, a tool row, a status line — is a validated shape
 * from the component library, rendered by the same {@link UiRenderer} as generated views. That is
 * what makes a conversation embeddable inside a generated workspace later on.
 *
 * <p>These surfaces are <em>trusted by construction</em>: the structure comes from this class, not
 * from model JSON, so they skip schema validation (see §3.4.1 in the plan).
 */
public final class ChatSurfaceBuilder {

    private final UiRenderer renderer;
    private final Messages messages;

    public ChatSurfaceBuilder(UiRenderer renderer) {
        this(renderer, Messages.defaults());
    }

    public ChatSurfaceBuilder(UiRenderer renderer, Messages messages) {
        this.renderer = renderer;
        this.messages = messages == null ? Messages.defaults() : messages;
    }

    /** The whole transcript as one surface. */
    public Surface history(AgentSession session) {
        Map<String, Component> components = new LinkedHashMap<>();
        List<String> ids = new ArrayList<>();
        List<AgentSession.ChatEntry> entries = session.chat();
        for (int i = 0; i < entries.size(); i++) {
            AgentSession.ChatEntry entry = entries.get(i);
            String id = "m" + i;
            components.put(id, new Component(id, "Message",
                    Map.of("role", role(entry.role()), "text", entry.text()), List.of()));
            ids.add(id);
        }
        components.put("list", new Component("list", "MessageList", Map.of(), ids));
        return new Surface(UiProtocol.SCHEMA_VERSION, "chat", "list", components);
    }

    public String renderHistory(AgentSession session) {
        Locale locale = session.locale();
        if (session.chat().isEmpty()) {
            return messageHtml("assistant", messages.t("chat.empty", locale), locale);
        }
        return renderer.render(history(session), UiRenderer.Context.of(Bindings.empty(), locale));
    }

    public String messageHtml(String role, String text) {
        return messageHtml(role, text, Languages.DEFAULT);
    }

    public String messageHtml(String role, String text, Locale locale) {
        return one("Message", Map.of("role", role(role), "text", text == null ? "" : text), locale);
    }

    public String toolTraceHtml(String name, boolean ok, double ms, String args) {
        return toolTraceHtml(name, ok, ms, args, Languages.DEFAULT);
    }

    public String toolTraceHtml(String name, boolean ok, double ms, String args, Locale locale) {
        String summary = args == null ? "" : args.trim();
        if (summary.length() > 90) {
            summary = summary.substring(0, 90) + "…";
        }
        return one("ToolTrace", Map.of("name", name == null ? "tool" : name,
                "ok", ok, "ms", Math.round(ms * 100) / 100.0, "args", summary), locale);
    }

    /**
     * The digest, as a collapsed block. The point of showing it is honesty about the trade: the model
     * did not see the older turns, and the user can read exactly what it saw instead.
     */
    public String digestHtml(String text, Locale locale) {
        String summary = "en".equals(locale == null ? "" : locale.getLanguage())
                ? "Earlier messages were summarised" : "Aiemmat viestit tiivistettiin";
        return "<details class=\"digest\"><summary>" + summary + "</summary><pre>" + esc(text)
                + "</pre></details>";
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    public String statusHtml(String text) {
        return statusHtml(text, Languages.DEFAULT);
    }

    public String statusHtml(String text, Locale locale) {
        return one("StatusLine", Map.of("text", text == null ? "" : text), locale);
    }

    private String one(String type, Map<String, Object> props) {
        return one(type, props, Languages.DEFAULT);
    }

    private String one(String type, Map<String, Object> props, Locale locale) {
        Component c = new Component("x", type, props, List.of());
        Surface s = new Surface(UiProtocol.SCHEMA_VERSION, "chat", "x", Map.of("x", c));
        return renderer.render(s, UiRenderer.Context.of(Bindings.empty(), locale));
    }

    private static String role(String role) {
        return switch (role == null ? "" : role) {
            case "user" -> "user";
            case "assistant" -> "assistant";
            default -> "system";
        };
    }
}
