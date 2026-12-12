package fi.otsonip.agentic.app.i18n;

import org.springframework.context.MessageSource;
import org.springframework.context.NoSuchMessageException;
import org.springframework.context.support.ResourceBundleMessageSource;

import java.util.Locale;

/**
 * One door for user-visible copy.
 *
 * <p>Rules that keep translations honest:
 * <ul>
 *   <li>Keys are whole sentences, never fragments — Finnish inflects by number and case, so
 *       {@code "{0} nodea"} is wrong for 1 and wrong without a numeral.</li>
 *   <li>A missing key renders as {@code !key!} instead of throwing: a broken render must not cost
 *       the user their turn, and the bang makes the gap obvious in a screenshot.</li>
 *   <li>The locale is always passed in, never read from {@code LocaleContextHolder}. That holder is
 *       thread-local and does not survive the SSE worker or the workflow runner.</li>
 * </ul>
 */
public final class Messages {

    private final MessageSource source;

    public Messages(MessageSource source) {
        this.source = source;
    }

    /** Standalone instance for tests and for objects built outside the Spring context. */
    public static Messages defaults() {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasename("i18n/messages");
        source.setDefaultEncoding("UTF-8");
        source.setFallbackToSystemLocale(false);
        source.setUseCodeAsDefaultMessage(false);
        return new Messages(source);
    }

    public String t(String key, Locale locale, Object... args) {
        try {
            return source.getMessage(key, args, Languages.normalise(locale));
        } catch (NoSuchMessageException e) {
            return "!" + key + "!";
        }
    }

    public String t(String key) {
        return t(key, Languages.DEFAULT);
    }

    /** Convenience for request-thread code (controllers) that has no explicit locale to pass. */
    public String tHere(String key, Object... args) {
        return t(key, org.springframework.context.i18n.LocaleContextHolder.getLocale(), args);
    }
}
