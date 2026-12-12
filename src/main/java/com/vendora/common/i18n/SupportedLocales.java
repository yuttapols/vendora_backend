package com.vendora.common.i18n;

import java.util.Enumeration;
import java.util.Locale;
import java.util.Set;

public final class SupportedLocales {

    public static final Locale TH = Locale.forLanguageTag("th");
    public static final Locale EN = Locale.ENGLISH;
    public static final Locale DEFAULT = TH;
    private static final Set<String> LANGUAGES = Set.of("th", "en");

    private SupportedLocales() {}

    public static Locale normalize(Locale locale) {
        if (locale == null || !LANGUAGES.contains(locale.getLanguage())) {
            return DEFAULT;
        }
        return "en".equals(locale.getLanguage()) ? EN : TH;
    }

    public static Locale fromTag(String tag) {
        return tag == null || tag.isBlank() ? DEFAULT : normalize(Locale.forLanguageTag(tag.trim()));
    }

    public static boolean isSupported(String tag) {
        return tag != null
                && LANGUAGES.contains(Locale.forLanguageTag(tag.trim()).getLanguage());
    }

    public static Locale firstSupported(Enumeration<Locale> requested, boolean headerPresent) {
        if (!headerPresent) {
            return DEFAULT;
        }
        while (requested.hasMoreElements()) {
            Locale locale = requested.nextElement();
            if (LANGUAGES.contains(locale.getLanguage())) {
                return normalize(locale);
            }
        }
        return DEFAULT;
    }
}
