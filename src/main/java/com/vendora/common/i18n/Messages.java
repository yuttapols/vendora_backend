package com.vendora.common.i18n;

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
        Object[] safeArgs = args == null || args.length == 0 ? null : args;
        return messageSource.getMessage(
                key, safeArgs, key, SupportedLocales.normalize(LocaleContextHolder.getLocale()));
    }
}
