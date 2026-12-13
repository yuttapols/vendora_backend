package com.vendora.ordering.repository;

import com.vendora.ordering.model.PricedOrder;
import com.vendora.ordering.model.PricedOrder.Choice;
import com.vendora.ordering.model.PricedOrder.Line;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

// order_items and order_item_options: written once with the order, then only read.
@Repository
public class OrderItemRepository {

    public record StoredItem(
            long id,
            long orderId,
            String name,
            String nameEn,
            long unitPriceSatang,
            Long fullUnitPriceSatang,
            long optionsTotalSatang,
            int quantity,
            long lineTotalSatang,
            String note,
            List<StoredOption> options) {}

    public record StoredOption(String groupName, String name, String nameEn, long priceDeltaSatang) {}

    private final NamedParameterJdbcTemplate batch;
    private final JdbcClient jdbc;

    public OrderItemRepository(NamedParameterJdbcTemplate batch, JdbcClient jdbc) {
        this.batch = batch;
        this.jdbc = jdbc;
    }

    // One batch per table.
    public void insert(long cid, long orderId, PricedOrder order) {
        List<Line> lines = order.lines();
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        batch.batchUpdate(
                """
                INSERT INTO order_items (company_id, order_id, product_id, product_name, product_name_en,
                                         unit_price_satang, full_unit_price_satang, options_total_satang, quantity,
                                         line_total_satang, note)
                VALUES (:cid, :orderId, :productId, :name, :nameEn, :unitPrice, :fullUnitPrice, :optionsTotal, :quantity,
                        :lineTotal, :note)
                """,
                lines.stream()
                        .map(l -> new MapSqlParameterSource()
                                .addValue("cid", cid)
                                .addValue("orderId", orderId)
                                .addValue("productId", l.productId())
                                .addValue("name", l.name())
                                .addValue("nameEn", l.nameEn(), Types.VARCHAR)
                                .addValue("unitPrice", l.unitPriceSatang())
                                .addValue("fullUnitPrice", l.fullUnitPriceSatang(), Types.BIGINT)
                                .addValue("optionsTotal", l.optionsTotalSatang())
                                .addValue("quantity", l.quantity())
                                .addValue("lineTotal", l.lineTotalSatang())
                                .addValue("note", l.note(), Types.VARCHAR))
                        .toArray(MapSqlParameterSource[]::new),
                keys,
                new String[] {"id"});
        List<Map<String, Object>> ids = keys.getKeyList();
        if (ids.size() != lines.size()) {
            throw new IllegalStateException("Expected " + lines.size() + " item ids, got " + ids.size());
        }
        List<MapSqlParameterSource> options = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            long itemId = ((Number) ids.get(i).get("id")).longValue();
            for (Choice c : lines.get(i).options()) {
                options.add(new MapSqlParameterSource()
                        .addValue("cid", cid)
                        .addValue("itemId", itemId)
                        .addValue("optionId", c.optionId())
                        .addValue("groupName", c.groupName())
                        .addValue("name", c.name())
                        .addValue("nameEn", c.nameEn(), Types.VARCHAR)
                        .addValue("priceDelta", c.priceDeltaSatang()));
            }
        }
        if (!options.isEmpty()) {
            batch.batchUpdate("""
                    INSERT INTO order_item_options (company_id, order_item_id, option_id, group_name, option_name,
                                                    option_name_en, price_delta_satang)
                    VALUES (:cid, :itemId, :optionId, :groupName, :name, :nameEn, :priceDelta)
                    """, options.toArray(MapSqlParameterSource[]::new));
        }
    }

    // Items of each order in the order they were sent. Two queries however many orders are asked for.
    public Map<Long, List<StoredItem>> ofOrders(long cid, Collection<Long> orderIds) {
        Map<Long, List<StoredItem>> byOrder = new LinkedHashMap<>();
        if (orderIds.isEmpty()) {
            return byOrder;
        }
        Long[] ids = orderIds.toArray(Long[]::new);
        Map<Long, List<StoredOption>> options = new LinkedHashMap<>();
        jdbc.sql("""
                        SELECT o.order_item_id, o.group_name, o.option_name, o.option_name_en, o.price_delta_satang
                          FROM order_item_options o
                          JOIN order_items i ON i.company_id = o.company_id AND i.id = o.order_item_id
                         WHERE i.company_id = :cid AND i.order_id = ANY(CAST(:ids AS bigint[]))
                         ORDER BY o.id
                        """).param("cid", cid).param("ids", ids).query(rs -> {
            options.computeIfAbsent(rs.getLong("order_item_id"), k -> new ArrayList<>())
                    .add(new StoredOption(
                            rs.getString("group_name"),
                            rs.getString("option_name"),
                            rs.getString("option_name_en"),
                            rs.getLong("price_delta_satang")));
        });
        jdbc.sql("""
                        SELECT id, order_id, product_name, product_name_en, unit_price_satang, full_unit_price_satang,
                               options_total_satang, quantity, line_total_satang, note
                          FROM order_items
                         WHERE company_id = :cid AND order_id = ANY(CAST(:ids AS bigint[]))
                         ORDER BY order_id, id
                        """).param("cid", cid).param("ids", ids).query(rs -> {
            long id = rs.getLong("id");
            long orderId = rs.getLong("order_id");
            byOrder.computeIfAbsent(orderId, k -> new ArrayList<>())
                    .add(new StoredItem(
                            id,
                            orderId,
                            rs.getString("product_name"),
                            rs.getString("product_name_en"),
                            rs.getLong("unit_price_satang"),
                            rs.getObject("full_unit_price_satang", Long.class),
                            rs.getLong("options_total_satang"),
                            rs.getInt("quantity"),
                            rs.getLong("line_total_satang"),
                            rs.getString("note"),
                            options.getOrDefault(id, List.of())));
        });
        return byOrder;
    }

    // Lines of the orders that are not cancelled.
    public long countOfBill(long cid, long billId) {
        return jdbc.sql("""
                        SELECT count(*) FROM order_items i
                          JOIN orders o ON o.company_id = i.company_id AND o.id = i.order_id
                         WHERE o.company_id = :cid AND o.bill_id = :billId AND o.status <> 'CANCELLED'
                        """)
                .param("cid", cid)
                .param("billId", billId)
                .query(Long.class)
                .single();
    }

    // Several lines of one product are added up; sorted by id, the order in which stock is locked.
    public SortedMap<Long, Integer> quantities(long cid, long orderId) {
        SortedMap<Long, Integer> quantities = new TreeMap<>();
        jdbc.sql("""
                        SELECT product_id, SUM(quantity) AS qty FROM order_items
                         WHERE company_id = :cid AND order_id = :orderId
                         GROUP BY product_id
                        """).param("cid", cid).param("orderId", orderId).query(rs -> {
            quantities.put(rs.getLong("product_id"), rs.getInt("qty"));
        });
        return quantities;
    }
}
