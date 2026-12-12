package com.vendora.tenant;

import com.vendora.support.TestImages;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.MultipartBodyBuilder;

// Every /admin and /customer endpoint needs a row here; TenantIsolationTest fails when one is missing.
final class TenantEndpointMatrix {

    enum Expect {
        NOT_FOUND,
        FORBIDDEN,
        // No id in the path: shop A must only see and change its own data.
        SELF_SCOPED
    }

    // Who sends the request: the owner of shop A, or a member of shop A.
    enum Caller {
        STAFF_A,
        CUSTOMER_A
    }

    // Two shops with the same kind of data.
    record Shops(long a, long b, long ownerA, long ownerB, long customerA) {}

    record Probe(
            HttpMethod method,
            String path,
            Expect expect,
            Object body,
            Function<Shops, Object[]> pathVars,
            Caller caller) {}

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
        selfScoped("GET", "/api/v1/admin/settings/logo", null);
        selfScoped("POST", "/api/v1/admin/settings/logo", logoUpload());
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

    // A member of shop A calls the customer API of shop B.
    static {
        String base = "/api/v1/customer/shops/{slug}";
        customer(
                "POST",
                base + "/register",
                Map.of("phone", "0822222222", "password", "Latte2026z", "displayName", "X"));
        customer("POST", base + "/login", Map.of("identifier", "0811111111", "password", "Latte2026z"));
        customer("POST", base + "/refresh", null);
        customer("POST", base + "/logout", null);
        customer("POST", base + "/forgot-password", Map.of("email", "member@b.test"));
        customer("POST", base + "/reset-password", Map.of("token", "x", "newPassword", "Latte2026z"));
        customer("GET", base + "/me", null);
        customer("PATCH", base + "/me", Map.of("displayName", "Hacked", "locale", "en"));
    }

    private TenantEndpointMatrix() {}

    private static Object logoUpload() {
        MultipartBodyBuilder body = new MultipartBodyBuilder();
        body.part("file", new ByteArrayResource(TestImages.png(200)) {
                    @Override
                    public String getFilename() {
                        return "logo.png";
                    }
                })
                .contentType(MediaType.IMAGE_PNG);
        return body.build();
    }

    private static void customer(String method, String path, Object body) {
        ROWS.put(
                method + " " + path,
                new Probe(
                        HttpMethod.valueOf(method),
                        path,
                        Expect.FORBIDDEN,
                        body,
                        s -> new Object[] {"shop-b"},
                        Caller.CUSTOMER_A));
    }

    private static void notFound(String method, String path, Object body, Function<Shops, Object[]> pathVars) {
        ROWS.put(
                method + " " + path,
                new Probe(HttpMethod.valueOf(method), path, Expect.NOT_FOUND, body, pathVars, Caller.STAFF_A));
    }

    private static void selfScoped(String method, String path, Object body) {
        ROWS.put(
                method + " " + path,
                new Probe(
                        HttpMethod.valueOf(method),
                        path,
                        Expect.SELF_SCOPED,
                        body,
                        s -> new Object[0],
                        Caller.STAFF_A));
    }
}
