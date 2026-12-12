package com.vendora.common.security;

import com.vendora.common.config.VendoraProperties;
import com.vendora.common.tenant.CompanyStatusCache;
import com.vendora.common.tenant.ShopSlugResolver;
import com.vendora.common.tenant.TenantFilter;
import com.vendora.common.web.ApiErrorWriter;
import jakarta.servlet.DispatcherType;
import java.time.Clock;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
public class SecurityConfig {

    // Served only on the internal management port, never through the proxy.
    private static final String[] MANAGEMENT = {
        "/actuator/health", "/actuator/health/**", "/actuator/info", "/actuator/prometheus"
    };

    private static final String[] PUBLIC_AUTH = {
        "/api/v1/auth/login",
        "/api/v1/auth/refresh",
        "/api/v1/auth/forgot-password",
        "/api/v1/auth/reset-password",
        "/api/v1/auth/accept-invite",
        "/api/v1/auth/verify-email"
    };

    private static final String[] PUBLIC_CUSTOMER_AUTH = {
        "/api/v1/customer/shops/*/register",
        "/api/v1/customer/shops/*/login",
        "/api/v1/customer/shops/*/refresh",
        "/api/v1/customer/shops/*/forgot-password",
        "/api/v1/customer/shops/*/reset-password"
    };

    // {id} prefix allows moving to another algorithm later without breaking old hashes.
    @Bean
    PasswordEncoder passwordEncoder() {
        return new DelegatingPasswordEncoder("bcrypt", Map.of("bcrypt", new BCryptPasswordEncoder(12)));
    }

    @Bean
    JwtService jwtService(VendoraProperties props, Clock clock) {
        return new JwtService(props.security().jwt(), clock);
    }

    @Bean
    SecurityFilterChain apiSecurity(
            HttpSecurity http,
            JwtService jwtService,
            TokenVersionCache tokenVersions,
            CompanyStatusCache companyStatus,
            ShopSlugResolver slugResolver,
            ApiErrorWriter writer,
            ApiAuthEntryPoint entryPoint,
            ApiAccessDeniedHandler accessDeniedHandler,
            @Value("${springdoc.api-docs.enabled:false}") boolean docsEnabled)
            throws Exception {
        return http.csrf(csrf -> csrf.disable())
                .cors(org.springframework.security.config.Customizer.withDefaults())
                .httpBasic(b -> b.disable())
                .formLogin(f -> f.disable())
                .logout(l -> l.disable())
                .requestCache(c -> c.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> {
                    auth.dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.ASYNC)
                            .permitAll()
                            .requestMatchers("/error")
                            .permitAll()
                            .requestMatchers(MANAGEMENT)
                            .permitAll()
                            .requestMatchers("/api/v1/public/**")
                            .permitAll()
                            .requestMatchers(PUBLIC_AUTH)
                            .permitAll()
                            .requestMatchers("/api/v1/signup/**")
                            .permitAll()
                            .requestMatchers(PUBLIC_CUSTOMER_AUTH)
                            .permitAll();
                    if (docsEnabled) {
                        auth.requestMatchers("/api/v1/docs", "/api/v1/docs/**", "/api/v1/swagger-ui/**")
                                .permitAll();
                    }
                    auth.requestMatchers("/api/v1/console/**")
                            .hasRole("SUPER_ADMIN")
                            .requestMatchers("/api/v1/admin/**")
                            .hasAnyRole("ADMIN_COMPANY", "EMPLOYEE")
                            .requestMatchers("/api/v1/customer/**")
                            .hasRole("CUSTOMER")
                            .anyRequest()
                            .authenticated();
                })
                .exceptionHandling(e -> e.authenticationEntryPoint(entryPoint).accessDeniedHandler(accessDeniedHandler))
                .addFilterBefore(
                        new JwtAuthFilter(jwtService, tokenVersions), UsernamePasswordAuthenticationFilter.class)
                .addFilterAfter(new TenantFilter(companyStatus, slugResolver, writer), AuthorizationFilter.class)
                .build();
    }
}
