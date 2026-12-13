package com.vendora.ordering;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import java.util.Map;

// design ITER3 §4.2 and §9.
public final class OrderLimits {

    public static final int MAX_ITEMS_PER_ORDER = 50;
    public static final int MAX_ORDERS_PER_BILL = 50;
    public static final int MAX_ITEMS_PER_BILL = 300;
    public static final long MAX_BILL_SATANG = 100_000_000L;
    public static final int MAX_TABLES = 100;

    private OrderLimits() {}

    // Totals of the bill with the new order in it.
    public static void checkBill(long orders, long items, long totalSatang) {
        check("ORDER", orders, MAX_ORDERS_PER_BILL);
        check("ITEM", items, MAX_ITEMS_PER_BILL);
        check("AMOUNT", totalSatang, MAX_BILL_SATANG);
    }

    private static void check(String resource, long value, long limit) {
        if (value > limit) {
            throw new BusinessException(ErrorCode.BILL_LIMIT_REACHED, Map.of("resource", resource, "limit", limit));
        }
    }
}
