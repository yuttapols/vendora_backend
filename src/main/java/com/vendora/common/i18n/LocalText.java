package com.vendora.common.i18n;

import java.util.Locale;
import org.springframework.context.i18n.LocaleContextHolder;

// Text stored in both languages. English falls back to Thai when it is empty (BR-P1).
public final class LocalText {

    private LocalText() {}

    // In the language of the current request.
    public static String of(String th, String en) {
        return of(LocaleContextHolder.getLocale(), th, en);
    }

    public static String of(Locale locale, String th, String en) {
        boolean english = SupportedLocales.EN.equals(SupportedLocales.normalize(locale));
        return english && en != null && !en.isBlank() ? en : th;
    }
}
