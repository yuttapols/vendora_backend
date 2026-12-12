package com.vendora.support;

import com.vendora.common.security.CurrentPrincipal;
import com.vendora.common.security.JwtService;
import com.vendora.common.security.PrincipalType;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

// Issues real access tokens for rows that already exist in the DB.
@Component
public class AuthHelper {

    private final JwtService jwtService;
    private final JdbcClient jdbc;

    public AuthHelper(JwtService jwtService, JdbcClient jdbc) {
        this.jwtService = jwtService;
        this.jdbc = jdbc;
    }

    public CurrentPrincipal staff(long userId) {
        Map<String, Object> row = jdbc.sql("SELECT role, company_id, token_version FROM users WHERE id = :id")
                .param("id", userId)
                .query()
                .singleRow();
        Long companyId = row.get("company_id") == null ? null : ((Number) row.get("company_id")).longValue();
        return new CurrentPrincipal(
                PrincipalType.STAFF,
                userId,
                (String) row.get("role"),
                companyId,
                ((Number) row.get("token_version")).intValue());
    }

    public String staffToken(long userId) {
        return jwtService.issueAccess(staff(userId));
    }

    public String superAdminToken(long userId) {
        return staffToken(userId);
    }

    public String customerToken(long customerId, long companyId) {
        int tokenVersion = jdbc.sql("SELECT token_version FROM customers WHERE id = :id")
                .param("id", customerId)
                .query(Integer.class)
                .single();
        return jwtService.issueAccess(
                new CurrentPrincipal(PrincipalType.CUSTOMER, customerId, "CUSTOMER", companyId, tokenVersion));
    }
}
