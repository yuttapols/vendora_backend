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

// Every /admin and /customer endpoint, and every public one with a token in its path, needs a row here;
// TenantIsolationTest fails when one is missing.
final class TenantEndpointMatrix {

    enum Expect {
        NOT_FOUND,
        FORBIDDEN,
        // No id in the path: shop A must only see and change its own data.
        SELF_SCOPED,
        // Same as SELF_SCOPED for changes that are not audited (catalog rows).
        SELF_SCOPED_NO_AUDIT
    }

    // Who sends the request: the owner of shop A, or a member of shop A.
    enum Caller {
        STAFF_A,
        CUSTOMER_A
    }

    // Two shops with the same kind of data.
    record Shops(
            long a,
            long b,
            long ownerA,
            long ownerB,
            long customerA,
            long categoryA,
            long categoryB,
            long productB,
            long tableB,
            long billB,
            long orderB) {}

    record Probe(
            HttpMethod method,
            String path,
            Expect expect,
            Function<Shops, Object> body,
            Function<Shops, Object[]> pathVars,
            Caller caller) {}

    static final Map<String, Probe> ROWS = new TreeMap<>();

    // Public endpoints where a token of shop B is sent under the slug of shop A; the value is the body, null = none.
    static final Map<String, Object> TOKEN_ROWS = new TreeMap<>();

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
        selfScoped("GET", "/api/v1/admin/settings/ordering", null);
        selfScoped("PUT", "/api/v1/admin/settings/ordering", Map.of("employeeCanAdjustStock", true));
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

    // Ids of shop B in the path or in the body must look like ids that do not exist.
    static {
        String categories = "/api/v1/admin/catalog/categories";
        selfScoped("GET", categories, null);
        selfScopedNoAudit("POST", categories, Map.of("name", "Drinks"));
        notFound("PUT", categories + "/{id}", Map.of("name", "X", "active", true), s -> new Object[] {s.categoryB()});
        notFound("DELETE", categories + "/{id}", null, s -> new Object[] {s.categoryB()});
        notFoundWithBody("PUT", categories + "/order", s -> Map.of("ids", List.of(s.categoryB(), s.categoryA())));

        String products = "/api/v1/admin/catalog/products";
        selfScoped("GET", products, null);
        notFound("GET", products + "/{id}", null, s -> new Object[] {s.productB()});
        notFoundWithBody("POST", products, s -> product(s.categoryB(), null));
        notFoundWithBody("POST", products + "/bulk", s -> Map.of("ids", List.of(s.productB()), "action", "DELETE"));
        notFound("PUT", products + "/{id}", product(0, 0), s -> new Object[] {s.productB()});
        notFound(
                "PATCH", products + "/{id}/availability", Map.of("available", false), s -> new Object[] {s.productB()});
        notFound("DELETE", products + "/{id}", null, s -> new Object[] {s.productB()});
        notFound("POST", products + "/{id}/image", logoUpload(), s -> new Object[] {s.productB()});
        notFound("PUT", products + "/{id}/option-groups", Map.of("version", 0, "groups", List.of()), s ->
                new Object[] {s.productB()});
    }

    static {
        String stock = "/api/v1/admin/stock";
        selfScoped("GET", stock, null);
        selfScoped("GET", stock + "/movements", null);
        notFound("POST", stock + "/{productId}/adjust", Map.of("type", "RESTOCK", "quantity", 1), s ->
                new Object[] {s.productB()});
    }

    static {
        String tables = "/api/v1/admin/tables";
        selfScoped("GET", tables, null);
        selfScoped("GET", tables + "/qr-sheet", null);
        selfScopedNoAudit("POST", tables, Map.of("name", "T1"));
        selfScopedNoAudit("POST", tables + "/bulk", Map.of("prefix", "T", "count", 2));
        notFound("PUT", tables + "/{id}", Map.of("name", "X"), s -> new Object[] {s.tableB()});
        notFound("DELETE", tables + "/{id}", null, s -> new Object[] {s.tableB()});
        notFound("POST", tables + "/{id}/regenerate-qr", null, s -> new Object[] {s.tableB()});
        notFound("PATCH", tables + "/{id}/ordering", Map.of("enabled", false), s -> new Object[] {s.tableB()});
        notFound("POST", tables + "/{id}/open-bill", null, s -> new Object[] {s.tableB()});

        String orders = "/api/v1/admin/orders";
        selfScoped("GET", orders, null);
        notFound("GET", orders + "/{id}", null, s -> new Object[] {s.orderB()});
        for (String action : List.of("accept", "ready", "complete", "serve")) {
            notFound("POST", orders + "/{id}/" + action, Map.of("version", 0), s -> new Object[] {s.orderB()});
        }
        notFound("POST", orders + "/{id}/cancel", Map.of("version", 0, "reason", "X"), s -> new Object[] {s.orderB()});
        notFound("POST", "/api/v1/admin/bills/{id}/void", Map.of("reason", "X"), s -> new Object[] {s.billB()});
    }

    static {
        String shop = "/api/v1/public/shops/{slug}";
        TOKEN_ROWS.put("GET " + shop + "/orders/{orderToken}", null);
        TOKEN_ROWS.put("POST " + shop + "/orders/{orderToken}/cancel", null);
        TOKEN_ROWS.put("GET " + shop + "/tables/{qrToken}", null);
        TOKEN_ROWS.put(
                "POST " + shop + "/tables/{qrToken}/orders",
                Map.of("items", List.of(Map.of("productId", 1, "quantity", 1))));
        TOKEN_ROWS.put("POST " + shop + "/tables/{qrToken}/request-bill", null);
        TOKEN_ROWS.put("GET " + shop + "/bills/{billToken}", null);
        TOKEN_ROWS.put("GET " + shop + "/bills/{billToken}/events", null);
        TOKEN_ROWS.put("GET " + shop + "/bills/{billToken}/payment-instructions", null);
        TOKEN_ROWS.put("POST " + shop + "/bills/{billToken}/payments", Map.of("method", "PROMPTPAY"));
        TOKEN_ROWS.put("POST " + shop + "/bills/{billToken}/payments/{paymentId}/slip", logoUpload());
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
        customer("PUT", base + "/me/phone", Map.of("phone", "0833333333", "currentPassword", "Latte2026z"));
        customer("POST", base + "/me/password", Map.of("currentPassword", "Latte2026z", "newPassword", "Mocha2026z"));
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
                        s -> body,
                        s -> new Object[] {"shop-b"},
                        Caller.CUSTOMER_A));
    }

    private static void notFound(String method, String path, Object body, Function<Shops, Object[]> pathVars) {
        ROWS.put(
                method + " " + path,
                new Probe(HttpMethod.valueOf(method), path, Expect.NOT_FOUND, s -> body, pathVars, Caller.STAFF_A));
    }

    // The id of shop B is in the body.
    private static void notFoundWithBody(String method, String path, Function<Shops, Object> body) {
        ROWS.put(
                method + " " + path,
                new Probe(
                        HttpMethod.valueOf(method), path, Expect.NOT_FOUND, body, s -> new Object[0], Caller.STAFF_A));
    }

    private static Map<String, Object> product(long categoryId, Integer version) {
        Map<String, Object> body =
                new java.util.HashMap<>(Map.of("categoryId", categoryId, "name", "X", "priceSatang", 100));
        if (version != null) {
            body.put("version", version);
        }
        return body;
    }

    private static void selfScopedNoAudit(String method, String path, Object body) {
        ROWS.put(
                method + " " + path,
                new Probe(
                        HttpMethod.valueOf(method),
                        path,
                        Expect.SELF_SCOPED_NO_AUDIT,
                        s -> body,
                        s -> new Object[0],
                        Caller.STAFF_A));
    }

    private static void selfScoped(String method, String path, Object body) {
        ROWS.put(
                method + " " + path,
                new Probe(
                        HttpMethod.valueOf(method),
                        path,
                        Expect.SELF_SCOPED,
                        s -> body,
                        s -> new Object[0],
                        Caller.STAFF_A));
    }
}
