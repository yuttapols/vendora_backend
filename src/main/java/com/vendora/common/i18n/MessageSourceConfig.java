package com.vendora.common.i18n;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.LocaleResolver;

@Configuration(proxyBeanMethods = false)
public class MessageSourceConfig {

    @Bean
    LocaleResolver localeResolver() {
        return new VendoraLocaleResolver();
    }
}
