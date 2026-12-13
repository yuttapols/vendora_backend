package com.vendora.payment.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
class SlipUploadConfig implements WebMvcConfigurer {

    private final SlipUploadGuard guard;

    SlipUploadConfig(SlipUploadGuard guard) {
        this.guard = guard;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(guard).addPathPatterns(SlipUploadGuard.PATH);
    }
}
