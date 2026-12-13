package com.vendora.common.i18n;

import java.util.Locale;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;

@Component
public class Messages {

    private final MessageSource messageSource;

    public Messages(MessageSource messageSource) {
        this.messageSource = messageSource;
    }

    public String get(String key, Object... args) {
        return in(LocaleContextHolder.getLocale(), key, args);
    }

    // For text that is stored or sent to someone other than the caller.
    public String in(Locale locale, String key, Object... args) {
        Object[] safeArgs = args == null || args.length == 0 ? null : args;
        return messageSource.getMessage(key, safeArgs, key, SupportedLocales.normalize(locale));
    }
}
