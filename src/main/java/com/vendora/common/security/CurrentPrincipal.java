package com.vendora.common.security;

public record CurrentPrincipal(PrincipalType type, long id, String role, Long companyId, int tokenVersion) {

    public String authority() {
        return "ROLE_" + role;
    }

    public String logId() {
        return type.name() + ":" + id;
    }
}
