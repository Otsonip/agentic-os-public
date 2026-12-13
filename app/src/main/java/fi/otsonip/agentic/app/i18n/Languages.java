package fi.otsonip.agentic.app.i18n;

import java.util.List;
import java.util.Locale;

/**
 * The two languages the product speaks, and the rules for picking one.
 *
 * <p>English is the product's language and the default; Finnish is a translation a person selects.
 * Anything that is not exactly one of these two tags becomes the default — a typo in a cookie must never
 * produce an unknown locale halfway through a render.
 */
public final class Languages {

    public static final String COOKIE = "agentic_lang";
    public static final List<String> SUPPORTED = List.of("fi", "en");
    public static final Locale FINNISH = Locale.forLanguageTag("fi");
    public static final Locale ENGLISH = Locale.forLanguageTag("en");
    /** English is the product's language; Finnish is a translation, selected by a person. */
    public static final Locale DEFAULT = ENGLISH;

    private Languages() {
    }

    public static boolean supported(String tag) {
        return tag != null && SUPPORTED.contains(tag.trim().toLowerCase(Locale.ROOT));
    }

    /** Normalise anything to one of the two supported locales; unknown input falls back to English. */
    public static Locale normalise(Locale locale) {
        // Only an explicit Finnish request gets Finnish; a null or unknown locale is the product's language.
        return locale != null && "fi".equalsIgnoreCase(locale.getLanguage()) ? FINNISH : DEFAULT;
    }

    public static Locale of(String tag) {
        return supported(tag) ? Locale.forLanguageTag(tag.trim().toLowerCase(Locale.ROOT)) : DEFAULT;
    }

    /** The tag that goes into the cookie and the user record. */
    public static String tag(Locale locale) {
        return normalise(locale).getLanguage();
    }

    /**
     * Best supported match for an {@code Accept-Language} header: honours q-values by taking the
     * first acceptable tag, and ignores anything we cannot render.
     */
    public static Locale best(String acceptLanguage) {
        if (acceptLanguage == null || acceptLanguage.isBlank()) {
            return DEFAULT;
        }
        String[] parts = acceptLanguage.split(",");
        java.util.List<String> ordered = new java.util.ArrayList<>(List.of(parts));
        ordered.sort((a, b) -> Double.compare(q(b), q(a)));
        for (String part : ordered) {
            String tag = part.split(";")[0].trim().toLowerCase(Locale.ROOT);
            if (tag.startsWith("fi")) {
                return FINNISH;
            }
            if (tag.startsWith("en")) {
                return ENGLISH;
            }
        }
        return DEFAULT;
    }

    private static double q(String part) {
        int i = part.indexOf("q=");
        if (i < 0) {
            return 1.0;
        }
        try {
            return Double.parseDouble(part.substring(i + 2).trim());
        } catch (NumberFormatException e) {
            return 0.0;
        }
    }
}
