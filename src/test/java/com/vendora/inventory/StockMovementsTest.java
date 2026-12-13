package com.vendora.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.support.CatalogTestSupport;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.transaction.support.TransactionTemplate;

class StockMovementsTest extends CatalogTestSupport {

    static final String BASE = "/admin/stock/movements";

    @Autowired
    TransactionTemplate tx;

    long cake;
    long cookie;

    @BeforeEach
    void products() {
        long cakes = category(shopA, "Cakes");
        cake = trackedProduct(shopA, cakes, "Cheesecake", 100);
        cookie = trackedProduct(shopA, cakes, "Cookie", 100);
    }

    private long movement(long product, int change, String reason, String createdAt, Long by) {
        return jdbc.sql("""
                        INSERT INTO stock_movements (company_id, product_id, qty_change, qty_after, reason, note,
                                                     created_by_user_id, created_at)
                        VALUES ((SELECT company_id FROM products WHERE id = :pid), :pid, :change, 50, :reason,
                                CASE WHEN :reason = 'ADJUST' THEN 'count' END, :by, CAST(:at AS timestamptz))
                        RETURNING id""")
                .param("pid", product)
                .param("change", change)
                .param("reason", reason)
                .param("by", by, java.sql.Types.BIGINT)
                .param("at", createdAt)
                .query(Long.class)
                .single();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> page(String query) {
        return data(call(HttpMethod.GET, ownerA, BASE + "?" + query, null));
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> items(Map<String, Object> page) {
        return (List<Map<String, Object>>) page.get("items");
    }

    @Test
    void newestFirst_withProductNameAndActor_evenForDeletedProduct() {
        long older = movement(cake, 5, "RESTOCK", "2026-12-01T03:00:00Z", ownerAId);
        long newer = movement(cookie, -2, "ADJUST", "2026-12-02T03:00:00Z", null);
        jdbc.sql("UPDATE products SET deleted_at = now() WHERE id = :id")
                .param("id", cake)
                .update();

        List<Map<String, Object>> rows = items(data(call(HttpMethod.GET, employeeA, BASE, null)));

        assertThat(rows).extracting(r -> r.get("id")).containsExactly((int) newer, (int) older);
        assertThat(rows.get(1))
                .containsEntry("productId", (int) cake)
                .containsEntry("productName", "Cheesecake")
                .containsEntry("qtyChange", 5)
                .containsEntry("qtyAfter", 50)
                .containsEntry("reason", "RESTOCK")
                .containsEntry("createdBy", Map.of("id", (int) ownerAId, "fullName", "Staff"))
                .containsKey("createdAt");
        assertThat(rows.get(0)).containsEntry("note", "count").doesNotContainKey("createdBy");
    }

    // Keyset paging must neither skip nor repeat rows that share the same created_at.
    @Test
    void keyset_sameTimestamp_noSkipNoDuplicate() {
        Set<Long> inserted = new HashSet<>();
        for (int i = 0; i < 7; i++) {
            inserted.add(movement(cake, 1, "RESTOCK", "2026-12-01T03:00:00.123456Z", null));
        }
        inserted.add(movement(cake, 1, "RESTOCK", "2026-12-01T03:00:00.123457Z", null));
        List<Long> seen = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            Map<String, Object> page = page("size=3" + (cursor == null ? "" : "&cursor=" + cursor));
            items(page).forEach(r -> seen.add(((Number) r.get("id")).longValue()));
            cursor = (String) page.get("nextCursor");
            pages++;
        } while (cursor != null && pages < 10);
        assertThat(seen).doesNotHaveDuplicates().hasSize(8);
        assertThat(Set.copyOf(seen)).isEqualTo(inserted);
        assertThat(pages).isEqualTo(3);
    }

    @Test
    void filters_productAndReason() {
        movement(cake, 5, "RESTOCK", "2026-12-01T03:00:00Z", null);
        long adj = movement(cake, -1, "ADJUST", "2026-12-01T04:00:00Z", null);
        movement(cookie, 5, "RESTOCK", "2026-12-01T05:00:00Z", null);
        assertThat(items(page("productId=" + cake))).hasSize(2);
        assertThat(items(page("productId=" + cake + "&reason=ADJUST")))
                .extracting(r -> r.get("id"))
                .containsExactly((int) adj);
    }

    // from/to are calendar days in the shop's timezone (Asia/Bangkok, UTC+7), both included.
    @Test
    void dateRange_inShopTimezone() {
        long lateNight = movement(cake, 1, "RESTOCK", "2026-12-12T17:30:00Z", null); // 13 Dec 00:30 Bangkok
        long evening = movement(cake, 1, "RESTOCK", "2026-12-12T16:59:59Z", null); // 12 Dec 23:59:59 Bangkok
        assertThat(items(page("from=2026-12-13&to=2026-12-13")))
                .extracting(r -> r.get("id"))
                .containsExactly((int) lateNight);
        assertThat(items(page("from=2026-12-12&to=2026-12-12")))
                .extracting(r -> r.get("id"))
                .containsExactly((int) evening);
        assertThat(items(page("to=2026-12-12"))).extracting(r -> r.get("id")).containsExactly((int) evening);
    }

    @Test
    void badParameters() {
        expectError(call(HttpMethod.GET, ownerA, BASE + "?cursor=not-a-cursor", null), 400, "ER-000-001");
        expectError(call(HttpMethod.GET, ownerA, BASE + "?from=2026-12-13&to=2026-12-12", null), 400, "ER-000-001");
        expectError(call(HttpMethod.GET, ownerA, BASE + "?size=101", null), 400, "ER-000-001");
        expectError(call(HttpMethod.GET, ownerA, BASE + "?reason=THEFT", null), 400, "ER-000-001");
        expectError(call(HttpMethod.GET, ownerA, BASE + "?from=yesterday", null), 400, "ER-000-002");
    }

    // security-A L1: dates and cursors at the edge of java.time or timestamptz are a bad request, not a 500.
    @Test
    void extremeDatesAndCursors_areBadRequest() {
        expectError(raw("?to=%2B999999999-12-31"), 400, "ER-000-001");
        expectError(raw("?from=%2B300000-01-01"), 400, "ER-000-001");
        expectError(call(HttpMethod.GET, ownerA, BASE + "?from=1899-12-31", null), 400, "ER-000-001");
        expectError(
                call(HttpMethod.GET, ownerA, BASE + "?cursor=" + cursor(Long.MIN_VALUE + ":1"), null),
                400,
                "ER-000-001");
        expectError(
                call(HttpMethod.GET, ownerA, BASE + "?cursor=" + cursor(Long.MAX_VALUE + ":1"), null),
                400,
                "ER-000-001");
        expectError(
                call(HttpMethod.GET, ownerA, BASE + "?cursor=" + cursor("1:99999999999999999999"), null),
                400,
                "ER-000-001");
    }

    // The "+" of an ISO year must reach the server as %2B, so the URI is sent as written.
    private org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec raw(String query) {
        return http.get()
                .uri(java.net.URI.create("http://localhost:" + port + "/api/v1" + BASE + query))
                .header(org.springframework.http.HttpHeaders.AUTHORIZATION, "Bearer " + ownerA)
                .exchange();
    }

    private static String cursor(String raw) {
        return java.util.Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(raw.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
    }

    @Test
    void productOfOtherShop_notFound_andOtherShopRowsNeverShow() {
        long ofB = trackedProduct(shopB, category(shopB, "B"), "Secret of B", 5);
        movement(ofB, 5, "RESTOCK", "2026-12-01T03:00:00Z", null);
        expectError(call(HttpMethod.GET, ownerA, BASE + "?productId=" + ofB, null), 404, "ER-000-004");
        assertThat(items(page(""))).isEmpty();
    }

    // schema.md §4 item 9: the keyset query runs on its index without a sort step.
    @Test
    void movementQuery_usesKeysetIndex_withoutSort() {
        movement(cake, 1, "RESTOCK", "2026-12-01T03:00:00Z", null);
        String plan = tx.execute(s -> {
            jdbc.sql("SET LOCAL enable_seqscan = off").update();
            return String.join(
                    "\n", jdbc.sql("""
                            EXPLAIN SELECT m.id FROM stock_movements m
                             WHERE m.company_id = :cid AND (m.created_at, m.id) < (now(), 9223372036854775807)
                             ORDER BY m.created_at DESC, m.id DESC LIMIT 51""").param("cid", shopA).query(String.class).list());
        });
        assertThat(plan).contains("idx_stock_mv_company_time").doesNotContain("Sort");
    }
}
