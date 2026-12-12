package com.vendora.common.i18n;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Locale;
import org.springframework.web.servlet.LocaleResolver;

// Accept-Language → th | en (anything else → th).
public class VendoraLocaleResolver implements LocaleResolver {

    @Override
    public Locale resolveLocale(HttpServletRequest request) {
        return SupportedLocales.firstSupported(request.getLocales(), request.getHeader("Accept-Language") != null);
    }

    @Override
    public void setLocale(HttpServletRequest request, HttpServletResponse response, Locale locale) {
        throw new UnsupportedOperationException("Locale comes from the Accept-Language header");
    }
}
