package com.vendora.platform.seed;

import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

// First SUPER_ADMIN of a fresh environment. Does nothing once any SUPER_ADMIN exists.
@Component
@Order(10)
public class BootstrapSuperAdminRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BootstrapSuperAdminRunner.class);

    private final JdbcClient jdbc;
    private final PasswordEncoder encoder;
    private final String email;
    private final String password;

    public BootstrapSuperAdminRunner(
            JdbcClient jdbc,
            PasswordEncoder encoder,
            @Value("${vendora.bootstrap.super-admin-email:}") String email,
            @Value("${vendora.bootstrap.super-admin-password:}") String password) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.email = email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
        this.password = password == null ? "" : password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (email.isEmpty() || password.isEmpty()) {
            return;
        }
        long existing = jdbc.sql("SELECT count(*) FROM users WHERE role = 'SUPER_ADMIN'")
                .query(Long.class)
                .single();
        if (existing > 0) {
            log.info("Bootstrap super admin skipped: a super admin already exists");
            return;
        }
        if (SeedUsers.insert(jdbc, null, email, encoder.encode(password), "Super Admin", "SUPER_ADMIN")) {
            log.info("Bootstrap super admin created");
        } else {
            log.warn("Bootstrap super admin skipped: the email is already used by a staff account");
        }
    }
}
