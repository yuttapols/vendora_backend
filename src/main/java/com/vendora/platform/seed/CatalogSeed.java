package com.vendora.platform.seed;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;

// Demo menu of the dev/sit shops (doc 06 §4.4). Only runs for a shop that has no category at all.
// Stock that starts above zero gets a RESTOCK movement, so the history matches the stock (BR-S5).
final class CatalogSeed {

    record Item(String name, String nameEn, long priceSatang, Integer stock, boolean drink) {

        Item(String name, String nameEn, long priceSatang, Integer stock) {
            this(name, nameEn, priceSatang, stock, false);
        }
    }

    record Choice(String name, String nameEn, long priceDeltaSatang) {}

    record Group(String name, String nameEn, int min, int max, List<Choice> choices) {}

    // Options of every coffee-shop drink.
    static final List<Group> DRINK_OPTIONS = List.of(
            new Group(
                    "ความหวาน",
                    "Sweetness",
                    1,
                    1,
                    List.of(
                            new Choice("หวานน้อย", "Less sweet", 0),
                            new Choice("หวานปกติ", "Normal", 0),
                            new Choice("หวานมาก", "Extra sweet", 0))),
            new Group(
                    "ขนาด", "Size", 1, 1, List.of(new Choice("ปกติ", "Regular", 0), new Choice("ใหญ่", "Large", 1000))),
            new Group("เพิ่ม", "Extra", 0, 1, List.of(new Choice("+shot", "+shot", 1500))));

    record Section(String name, String nameEn, List<Item> items) {}

    static final List<Section> COFFEE = List.of(
            new Section(
                    "กาแฟ",
                    "Coffee",
                    List.of(
                            new Item("อเมริกาโน่", "Americano", 5500, null, true),
                            new Item("ลาเต้", "Latte", 6500, null, true),
                            new Item("คาปูชิโน่", "Cappuccino", 6500, null, true),
                            new Item("มอคค่า", "Mocha", 7000, null, true))),
            new Section(
                    "ชาและนม",
                    "Tea & milk",
                    List.of(
                            new Item("ชาไทย", "Thai tea", 5500, null, true),
                            new Item("ชาเขียวมัทฉะ", "Matcha latte", 7000, null, true),
                            new Item("โกโก้", "Cocoa", 6000, null, true),
                            new Item("นมสด", "Fresh milk", 5000, null, true))),
            new Section(
                    "เบเกอรี่",
                    "Bakery",
                    List.of(
                            new Item("ครัวซองต์", "Croissant", 6500, 12),
                            new Item("บราวนี่", "Brownie", 5500, 8),
                            new Item("ชีสเค้ก", "Cheesecake", 9500, 3),
                            new Item("คุกกี้", "Cookie", 3500, 0))));

    static final List<Section> SOMTAM = List.of(
            new Section(
                    "ส้มตำ",
                    "Papaya salad",
                    List.of(
                            new Item("ส้มตำไทย", "Thai papaya salad", 6000, null),
                            new Item("ส้มตำปูปลาร้า", "Papaya salad with crab", 6000, null),
                            new Item("ตำซั่ว", "Papaya salad with noodles", 7000, null),
                            new Item("ตำข้าวโพด", "Corn salad", 6000, null))),
            new Section(
                    "ย่าง",
                    "Grilled",
                    List.of(
                            new Item("ไก่ย่าง", "Grilled chicken", 12000, 20),
                            new Item("คอหมูย่าง", "Grilled pork neck", 10000, 15),
                            new Item("ปลาเผา", "Grilled fish", 25000, 4),
                            new Item("ไส้กรอกอีสาน", "Isan sausage", 8000, 30))),
            new Section(
                    "ยำและลาบ",
                    "Salads",
                    List.of(
                            new Item("ลาบหมู", "Spicy minced pork", 9000, null),
                            new Item("น้ำตกหมู", "Spicy grilled pork", 9000, null),
                            new Item("ยำวุ้นเส้น", "Glass noodle salad", 8000, null),
                            new Item("ต้มแซ่บ", "Spicy soup", 10000, null))),
            new Section(
                    "เครื่องเคียงและเครื่องดื่ม",
                    "Sides & drinks",
                    List.of(
                            new Item("น้ำเปล่า", "Water", 1500, null),
                            new Item("ข้าวเหนียว", "Sticky rice", 1500, null),
                            new Item("ชาเย็น", "Iced tea", 3500, null),
                            new Item("น้ำมะพร้าว", "Coconut water", 4500, null))));

    private CatalogSeed() {}

    static boolean insertIfEmpty(JdbcClient jdbc, long companyId, List<Section> sections) {
        long existing = jdbc.sql("SELECT count(*) FROM categories WHERE company_id = :cid")
                .param("cid", companyId)
                .query(Long.class)
                .single();
        if (existing > 0) {
            return false;
        }
        int categoryOrder = 0;
        for (Section section : sections) {
            long categoryId = jdbc.sql("""
                            INSERT INTO categories (company_id, name, name_en, sort_order)
                            VALUES (:cid, :name, :nameEn, :ord) RETURNING id
                            """)
                    .param("cid", companyId)
                    .param("name", section.name())
                    .param("nameEn", section.nameEn())
                    .param("ord", ++categoryOrder)
                    .query(Long.class)
                    .single();
            int productOrder = 0;
            for (Item item : section.items()) {
                insertProduct(jdbc, companyId, categoryId, item, productOrder++);
            }
        }
        return true;
    }

    private static void insertOptions(JdbcClient jdbc, long companyId, long productId) {
        int groupOrder = 0;
        for (Group group : DRINK_OPTIONS) {
            long groupId = jdbc.sql("""
                            INSERT INTO option_groups (company_id, product_id, name, name_en, min_select, max_select,
                                                       sort_order)
                            VALUES (:cid, :pid, :name, :nameEn, :min, :max, :ord) RETURNING id
                            """)
                    .param("cid", companyId)
                    .param("pid", productId)
                    .param("name", group.name())
                    .param("nameEn", group.nameEn())
                    .param("min", group.min())
                    .param("max", group.max())
                    .param("ord", groupOrder++)
                    .query(Long.class)
                    .single();
            int choiceOrder = 0;
            for (Choice choice : group.choices()) {
                jdbc.sql("""
                                INSERT INTO options (company_id, option_group_id, name, name_en, price_delta_satang,
                                                     sort_order)
                                VALUES (:cid, :gid, :name, :nameEn, :delta, :ord)
                                """)
                        .param("cid", companyId)
                        .param("gid", groupId)
                        .param("name", choice.name())
                        .param("nameEn", choice.nameEn())
                        .param("delta", choice.priceDeltaSatang())
                        .param("ord", choiceOrder++)
                        .update();
            }
        }
    }

    private static void insertProduct(JdbcClient jdbc, long companyId, long categoryId, Item item, int order) {
        int stock = item.stock() == null ? 0 : item.stock();
        long productId = jdbc.sql("""
                        INSERT INTO products (company_id, category_id, name, name_en, price_satang, track_stock,
                                              stock_qty, sort_order)
                        VALUES (:cid, :cat, :name, :nameEn, :price, :track, :stock, :ord) RETURNING id
                        """)
                .param("cid", companyId)
                .param("cat", categoryId)
                .param("name", item.name())
                .param("nameEn", item.nameEn())
                .param("price", item.priceSatang())
                .param("track", item.stock() != null)
                .param("stock", stock)
                .param("ord", order)
                .query(Long.class)
                .single();
        if (item.drink()) {
            insertOptions(jdbc, companyId, productId);
        }
        if (stock > 0) {
            jdbc.sql("""
                            INSERT INTO stock_movements (company_id, product_id, qty_change, qty_after, reason, note)
                            VALUES (:cid, :pid, :qty, :qty, 'RESTOCK', 'Seed')
                            """)
                    .param("cid", companyId)
                    .param("pid", productId)
                    .param("qty", stock)
                    .update();
        }
    }
}
