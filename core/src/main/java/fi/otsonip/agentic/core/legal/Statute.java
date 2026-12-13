package fi.otsonip.agentic.core.legal;

import java.util.List;

/**
 * One section of an act, as published.
 *
 * <p>{@code text} is verbatim: it is the paragraph text harvested from the statute page, and the
 * only transformation applied is whitespace collapsing and the removal of markdown link syntax
 * around amendment references. That property is what makes a citation checkable — see
 * {@link LegalCitation}.
 *
 * <p>{@code url} points at the act, not the section: Finlex does not publish per-section anchors.
 * The label the UI shows ({@code 361/1983 · 2 §}) is therefore the locator, and the link opens the
 * act the reader can search in.
 */
public record Statute(
        String id,
        String act,
        String actTitle,
        String chapter,
        String section,
        String title,
        String text,
        String amended,
        String url) {

    public Statute {
        text = text == null ? "" : text;
        title = title == null ? "" : title;
        chapter = chapter == null ? "" : chapter;
    }

    /** {@code 361/1983 · 2 §} — the locator a lawyer would write. */
    public String locator() {
        return act + " · " + section + " §";
    }

    /** Heading line for a card: title when the act gives one, the locator when it does not. */
    public String heading() {
        return title.isBlank() ? locator() : section + " § " + title;
    }

    public List<String> terms() {
        return List.of(act, section);
    }
}
