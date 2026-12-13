package com.vendora.common.tenant;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import java.time.ZoneId;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

// Shop facts for modules that may not depend on the company module (emails, stock permission, timezone).
@Component
public class ShopDirectory {

    public record ShopBasics(String name, String defaultLocale) {}

    // What the storefront needs to decide whether a shop may be shown at all.
    public record ShopVisibility(boolean published, CompanyStatus status, String defaultLocale) {}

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

    public ShopVisibility visibility(long companyId) {
        return jdbc.sql("SELECT is_published, status, default_locale FROM companies WHERE id = :id")
                .param("id", companyId)
                .query((rs, n) -> new ShopVisibility(
                        rs.getBoolean("is_published"),
                        CompanyStatus.valueOf(rs.getString("status")),
                        rs.getString("default_locale")))
                .optional()
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    // Read from the database on every call so a change of the setting applies to the very next request.
    public boolean employeeCanAdjustStock(long companyId) {
        return jdbc.sql("SELECT employee_can_adjust_stock FROM companies WHERE id = :id")
                .param("id", companyId)
                .query(Boolean.class)
                .optional()
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    // Design ITER4 §2: sales reports for employees. Read on every call like employeeCanAdjustStock.
    public boolean employeeCanViewReports(long companyId) {
        return jdbc.sql("SELECT employee_can_view_reports FROM companies WHERE id = :id")
                .param("id", companyId)
                .query(Boolean.class)
                .optional()
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    public ZoneId timezone(long companyId) {
        return jdbc.sql("SELECT timezone FROM companies WHERE id = :id")
                .param("id", companyId)
                .query(String.class)
                .optional()
                .map(ZoneId::of)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }
}
