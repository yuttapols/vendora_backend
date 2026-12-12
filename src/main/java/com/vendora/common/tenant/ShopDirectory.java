package com.vendora.common.tenant;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

// Shop name and language for modules that may not depend on the company module (emails).
@Component
public class ShopDirectory {

    public record ShopBasics(String name, String defaultLocale) {}

    private final JdbcClient jdbc;

    public ShopDirectory(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public ShopBasics basics(long companyId) {
        return jdbc.sql("SELECT name, default_locale FROM companies WHERE id = :id")
                .param("id", companyId)
                .query((rs, n) -> new ShopBasics(rs.getString("name"), rs.getString("default_locale")))
                .optional()
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }
}
