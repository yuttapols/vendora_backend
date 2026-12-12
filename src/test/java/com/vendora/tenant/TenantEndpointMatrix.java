package com.vendora.tenant;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import org.springframework.http.HttpMethod;

// Every /admin and /customer endpoint needs a row here; TenantIsolationTest fails when one is missing.
final class TenantEndpointMatrix {

    enum Expect {
        NOT_FOUND,
        FORBIDDEN,
        // No id in the path: shop A must only see and change its own data.
        SELF_SCOPED
    }

    // Two shops with the same kind of data. The caller is the owner of shop A.
    record Shops(long a, long b, long ownerA, long ownerB) {}

    record Probe(HttpMethod method, String path, Expect expect, Object body, Function<Shops, Object[]> pathVars) {}

    static final Map<String, Probe> ROWS = new TreeMap<>();

    static {
        selfScoped("GET", "/api/v1/admin/onboarding", null);
        selfScoped("POST", "/api/v1/admin/onboarding/publish", null);
        selfScoped("GET", "/api/v1/admin/settings/profile", null);
        selfScoped(
                "PUT",
                "/api/v1/admin/settings/profile",
                Map.of("name", "A2", "phone", "0899999999", "defaultLocale", "en", "slug", "shop-a2"));
        selfScoped("GET", "/api/v1/admin/settings/business-hours", null);
        selfScoped(
                "PUT",
                "/api/v1/admin/settings/business-hours",
                List.of(1, 2, 3, 4, 5, 6, 7).stream()
                        .map(d -> Map.of("dayOfWeek", d, "closed", true))
                        .toList());
        selfScoped("PUT", "/api/v1/admin/settings/open-state", Map.of("temporarilyClosed", true));
        selfScoped("GET", "/api/v1/admin/settings/payment", null);
        selfScoped(
                "PUT",
                "/api/v1/admin/settings/payment",
                Map.of(
                        "cashEnabled", true,
                        "promptpayEnabled", true,
                        "promptpayId", "0811111111",
                        "bankTransferEnabled", false,
                        "slipUploadEnabled", false));
        selfScoped("GET", "/api/v1/admin/settings/theme", null);
        selfScoped("PUT", "/api/v1/admin/settings/theme", Map.of("preset", "plum"));
    }

    static {
        selfScoped("GET", "/api/v1/admin/staff", null);
        selfScoped(
                "POST",
                "/api/v1/admin/staff/invite",
                Map.of("email", "invitee@a.test", "fullName", "Invitee", "role", "EMPLOYEE"));
        notFound("PATCH", "/api/v1/admin/staff/{id}", Map.of("status", "DISABLED"), s -> new Object[] {s.ownerB()});
        notFound("POST", "/api/v1/admin/staff/{id}/resend-invite", null, s -> new Object[] {s.ownerB()});
    }

    private TenantEndpointMatrix() {}

    private static void notFound(String method, String path, Object body, Function<Shops, Object[]> pathVars) {
        ROWS.put(method + " " + path, new Probe(HttpMethod.valueOf(method), path, Expect.NOT_FOUND, body, pathVars));
    }

    private static void selfScoped(String method, String path, Object body) {
        ROWS.put(
                method + " " + path,
                new Probe(HttpMethod.valueOf(method), path, Expect.SELF_SCOPED, body, s -> new Object[0]));
    }
}
