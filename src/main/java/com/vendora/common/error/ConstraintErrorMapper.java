package com.vendora.common.error;

import java.util.Map;
import java.util.Optional;
import org.postgresql.util.PSQLException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

// Maps DB constraint names (doc 09 §3.1) to business error codes.
@Component
public class ConstraintErrorMapper {

    private static final Map<String, ErrorCode> BY_CONSTRAINT = Map.ofEntries(
            Map.entry("companies_slug_key", ErrorCode.SLUG_TAKEN),
            Map.entry("users_email_key", ErrorCode.EMAIL_TAKEN),
            Map.entry("customers_company_id_phone_key", ErrorCode.CUSTOMER_ALREADY_EXISTS),
            Map.entry("customers_company_id_email_key", ErrorCode.CUSTOMER_ALREADY_EXISTS),
            Map.entry("uq_categories_name", ErrorCode.CATEGORY_NAME_DUPLICATE),
            Map.entry("uq_products_sku", ErrorCode.SKU_DUPLICATE),
            Map.entry("uq_tables_name", ErrorCode.TABLE_NAME_DUPLICATE),
            Map.entry("uq_bills_open_table", ErrorCode.TABLE_HAS_OPEN_BILL),
            Map.entry("uq_payments_active_per_bill", ErrorCode.PAYMENT_ALREADY_ACTIVE),
            // V13 last line of defence behind the advisory lock of the key and the row lock of the bill.
            Map.entry("uq_orders_idempotency", ErrorCode.IDEMPOTENCY_KEY_REUSED),
            Map.entry("uq_payments_idempotency", ErrorCode.IDEMPOTENCY_KEY_REUSED),
            Map.entry("uq_orders_round", ErrorCode.CONCURRENT_UPDATE),
            Map.entry("uq_orders_queue_no", ErrorCode.CONCURRENT_UPDATE),
            Map.entry("products_stock_qty_check", ErrorCode.INSUFFICIENT_STOCK),
            // V12 per-shop limits: reached only when the service check was bypassed, so no data.
            Map.entry("ck_categories_max_per_shop", ErrorCode.CATALOG_LIMIT_REACHED),
            Map.entry("ck_products_max_per_shop", ErrorCode.CATALOG_LIMIT_REACHED),
            Map.entry("ck_option_groups_max_per_shop", ErrorCode.CATALOG_LIMIT_REACHED),
            Map.entry("ck_options_max_per_shop", ErrorCode.CATALOG_LIMIT_REACHED),
            Map.entry("customers_points_balance_check", ErrorCode.INSUFFICIENT_POINTS));

    public ErrorCode map(DataIntegrityViolationException ex) {
        return constraintName(ex).map(BY_CONSTRAINT::get).orElse(ErrorCode.DATA_CONFLICT);
    }

    Optional<String> constraintName(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof org.hibernate.exception.ConstraintViolationException cve
                    && cve.getConstraintName() != null) {
                return Optional.of(cve.getConstraintName());
            }
            if (t instanceof PSQLException psql && psql.getServerErrorMessage() != null) {
                return Optional.ofNullable(psql.getServerErrorMessage().getConstraint());
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return Optional.empty();
    }
}
