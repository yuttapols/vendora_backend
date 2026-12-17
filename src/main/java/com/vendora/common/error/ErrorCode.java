package com.vendora.common.error;

import org.springframework.http.HttpStatus;

// Business error codes: ER-MMM-NNN (MMM = module, NNN = item). Codes are permanent — never renumber or reuse.
// description = why the error happens; shown as errorDesc. Catalog: vendora_document docs/09 §4.
public enum ErrorCode {
    VALIDATION("ER-000-001", HttpStatus.BAD_REQUEST, "Request fields failed validation; see data.fieldErrors"),
    MALFORMED_REQUEST(
            "ER-000-002",
            HttpStatus.BAD_REQUEST,
            "Body is not valid JSON, a parameter has the wrong type, or a required parameter is missing"),
    IDEMPOTENCY_KEY_REQUIRED(
            "ER-000-003",
            HttpStatus.BAD_REQUEST,
            "Idempotency-Key header is missing on an endpoint that creates orders or payments"),
    NOT_FOUND("ER-000-004", HttpStatus.NOT_FOUND, "Resource does not exist or belongs to another shop"),
    CONCURRENT_UPDATE(
            "ER-000-005",
            HttpStatus.CONFLICT,
            "Record was modified by another request after it was loaded (optimistic lock)"),
    DATA_CONFLICT("ER-000-006", HttpStatus.CONFLICT, "Database constraint violated with no specific business mapping"),
    RATE_LIMITED(
            "ER-000-007",
            HttpStatus.TOO_MANY_REQUESTS,
            "Too many requests from this IP/user/email within the rate-limit window; retry after Retry-After seconds"),
    FILE_TOO_LARGE(
            "ER-000-008", HttpStatus.CONTENT_TOO_LARGE, "Uploaded file exceeds the size limit for this upload type"),
    UNSUPPORTED_FILE_TYPE(
            "ER-000-009",
            HttpStatus.UNSUPPORTED_MEDIA_TYPE,
            "File content is not a JPEG, PNG or WEBP image (checked by magic bytes) or cannot be decoded"),
    IMAGE_STORAGE_FAILED(
            "ER-000-010",
            HttpStatus.SERVICE_UNAVAILABLE,
            "Image storage is not configured, unreachable, or returned an unexpected result; nothing was saved"),
    IDEMPOTENCY_KEY_REUSED(
            "ER-000-011", HttpStatus.CONFLICT, "Idempotency-Key was already used for a different request"),
    INVALID_CREDENTIALS(
            "ER-001-001",
            HttpStatus.UNAUTHORIZED,
            "Login failed: email/phone not found, password wrong, or account not yet activated"),
    ACCOUNT_LOCKED(
            "ER-001-002",
            HttpStatus.LOCKED,
            "Account locked for 15 minutes after 5 consecutive failed logins (or 20 failures from one IP in 15 minutes)"),
    ACCOUNT_DISABLED("ER-001-003", HttpStatus.FORBIDDEN, "Account was disabled by the shop admin or Vendora"),
    EMAIL_NOT_VERIFIED(
            "ER-001-004", HttpStatus.FORBIDDEN, "Shop owner has not clicked the email verification link yet"),
    TOKEN_EXPIRED("ER-001-005", HttpStatus.UNAUTHORIZED, "Access or refresh token has expired"),
    REFRESH_REUSED(
            "ER-001-006",
            HttpStatus.UNAUTHORIZED,
            "An already-rotated refresh token was used again; all sessions of this account were revoked"),
    ACTION_TOKEN_INVALID(
            "ER-001-007",
            HttpStatus.BAD_REQUEST,
            "Verify/invite/reset link is unknown, expired, already used, or for another purpose"),
    PASSWORD_POLICY(
            "ER-001-008",
            HttpStatus.BAD_REQUEST,
            "Password must be 8-72 characters, at most 72 bytes, contain a letter and a digit, differ from the email, and not be a common password"),
    CURRENT_PASSWORD_WRONG(
            "ER-001-009", HttpStatus.BAD_REQUEST, "Current password supplied for change-password does not match"),
    EMAIL_TAKEN(
            "ER-001-010",
            HttpStatus.CONFLICT,
            "Email is already used by another staff account (emails are unique across all shops)"),
    CUSTOMER_ALREADY_EXISTS(
            "ER-001-011", HttpStatus.CONFLICT, "Phone or email is already registered as a member of this shop"),
    LAST_ADMIN("ER-001-012", HttpStatus.CONFLICT, "Action would leave the shop without an active ADMIN_COMPANY"),
    TENANT_MISMATCH(
            "ER-001-013", HttpStatus.FORBIDDEN, "Customer token belongs to a different shop than the one in the URL"),
    PERMISSION_DENIED("ER-001-014", HttpStatus.FORBIDDEN, "Shop setting does not grant this permission to employees"),
    MEMBER_LOGIN_REQUIRED(
            "ER-001-015", HttpStatus.UNAUTHORIZED, "Points can only be redeemed by a member who is signed in"),
    SLUG_TAKEN("ER-002-001", HttpStatus.CONFLICT, "Shop URL (slug) is already used by another shop"),
    SLUG_RESERVED("ER-002-002", HttpStatus.BAD_REQUEST, "Slug is a reserved word (admin, api, console, ...)"),
    SLUG_CHANGE_TOO_SOON("ER-002-003", HttpStatus.CONFLICT, "Slug was already changed within the last 30 days"),
    COMPANY_SUSPENDED("ER-002-004", HttpStatus.FORBIDDEN, "Shop is suspended by Vendora; staff APIs are blocked"),
    SHOP_NOT_PUBLISHED(
            "ER-002-005",
            HttpStatus.NOT_FOUND,
            "Shop is not published or not verified yet, so it is hidden from customers"),
    SHOP_CLOSED("ER-002-006", HttpStatus.CONFLICT, "Shop is temporarily closed or outside business hours"),
    PUBLISH_REQUIREMENTS(
            "ER-002-007", HttpStatus.CONFLICT, "Shop cannot be published until at least one payment method is enabled"),
    CAPABILITY_NOT_ENABLED("ER-002-008", HttpStatus.CONFLICT, "Feature is not available for this shop type"),
    PAYMENT_METHOD_DISABLED("ER-002-009", HttpStatus.CONFLICT, "Shop has not enabled the requested payment method"),
    CATEGORY_NOT_EMPTY("ER-003-001", HttpStatus.CONFLICT, "Category still contains products"),
    CATEGORY_NAME_DUPLICATE("ER-003-002", HttpStatus.CONFLICT, "Another category in this shop has the same name"),
    SKU_DUPLICATE("ER-003-003", HttpStatus.CONFLICT, "Another product in this shop has the same SKU"),
    PRODUCT_UNAVAILABLE("ER-003-004", HttpStatus.CONFLICT, "Product is unavailable, deleted, or out of stock"),
    INVALID_OPTION_SELECTION(
            "ER-003-005",
            HttpStatus.BAD_REQUEST,
            "Selected options violate the option group's min/max rules or do not belong to the product"),
    INSUFFICIENT_STOCK("ER-003-006", HttpStatus.CONFLICT, "Requested quantity exceeds remaining stock"),
    STOCK_NOT_TRACKED(
            "ER-003-007", HttpStatus.CONFLICT, "Stock adjustment requested for a product without stock tracking"),
    STOCK_OUT_OF_RANGE("ER-003-008", HttpStatus.CONFLICT, "Stock after adjustment would be below 0 or above 1,000,000"),
    CATALOG_LIMIT_REACHED(
            "ER-003-009",
            HttpStatus.CONFLICT,
            "Shop has reached the maximum number of categories, products, option groups or options"),
    ORDER_INVALID_STATUS("ER-004-001", HttpStatus.CONFLICT, "Action is not allowed in the order's current status"),
    ORDER_TOO_MANY_ITEMS("ER-004-002", HttpStatus.BAD_REQUEST, "Order contains more than 50 line items"),
    BILL_NOT_PAID("ER-004-003", HttpStatus.CONFLICT, "Action requires the bill to be paid first"),
    BILL_NOT_OPEN("ER-004-004", HttpStatus.CONFLICT, "Bill is already closed"),
    BILL_PAYMENT_IN_PROGRESS(
            "ER-004-005", HttpStatus.CONFLICT, "Bill has a pending payment, so new orders are blocked"),
    TABLE_NOT_OPEN("ER-004-006", HttpStatus.CONFLICT, "Shop requires staff to open the table before ordering"),
    TABLE_ORDERING_DISABLED("ER-004-007", HttpStatus.CONFLICT, "Ordering is disabled for this table"),
    TABLE_HAS_OPEN_BILL("ER-004-008", HttpStatus.CONFLICT, "Table already has an open bill"),
    TABLE_NAME_DUPLICATE("ER-004-009", HttpStatus.CONFLICT, "Another table in this shop has the same name"),
    TABLE_NOT_FOUND("ER-004-010", HttpStatus.NOT_FOUND, "QR token is unknown or the table was deleted/regenerated"),
    BILL_LIMIT_REACHED(
            "ER-004-011", HttpStatus.CONFLICT, "Order or bill would exceed the maximum rounds, line items or amount"),
    TABLE_LIMIT_REACHED("ER-004-012", HttpStatus.CONFLICT, "Shop has reached the maximum number of tables"),
    PAYMENT_INVALID_STATUS(
            "ER-005-001",
            HttpStatus.CONFLICT,
            "Payment status does not allow this action (already confirmed, rejected or voided)"),
    PAYMENT_ALREADY_ACTIVE("ER-005-002", HttpStatus.CONFLICT, "Bill already has a PENDING or PAID payment"),
    CASH_INSUFFICIENT("ER-005-003", HttpStatus.BAD_REQUEST, "Cash received is less than the amount due"),
    SLIP_NOT_ALLOWED("ER-005-004", HttpStatus.CONFLICT, "Shop has disabled slip upload"),
    POINTS_DISABLED("ER-005-005", HttpStatus.CONFLICT, "Shop has not enabled loyalty points"),
    INSUFFICIENT_POINTS("ER-005-006", HttpStatus.CONFLICT, "Customer's points balance is lower than requested"),
    POINTS_EXCEED_BILL(
            "ER-005-007",
            HttpStatus.BAD_REQUEST,
            "Redeemed points would exceed what is left of the bill after the promotion and the special discount"),
    POINTS_ALREADY_REDEEMED("ER-005-008", HttpStatus.CONFLICT, "Points were already redeemed on this bill"),
    NOTHING_TO_PAY("ER-005-009", HttpStatus.CONFLICT, "Bill has no items, or a transfer was asked for a total of zero"),
    DISCOUNT_OVER_CAP(
            "ER-005-010",
            HttpStatus.CONFLICT,
            "Employee discount is above the shop's cap, or the shop allows employees no discount"),
    DISCOUNT_EXCEEDS_BILL(
            "ER-005-011",
            HttpStatus.BAD_REQUEST,
            "Special discount is more than what is left of the bill, including points already redeemed"),
    BILL_MEMBER_MISMATCH(
            "ER-005-012", HttpStatus.CONFLICT, "Points are redeemed or removed on a bill of another member"),
    MEMBER_NOT_ACTIVE("ER-005-013", HttpStatus.CONFLICT, "The member account to attach to the bill is disabled"),
    REPORT_RANGE_TOO_LARGE(
            "ER-006-001",
            HttpStatus.BAD_REQUEST,
            "Report date range exceeds the allowed maximum (92 days / 36 months / 10 years)"),
    EXPORT_TOO_LARGE("ER-006-002", HttpStatus.BAD_REQUEST, "Export would exceed 100,000 rows"),
    SHOP_TYPE_LOCKED("ER-006-003", HttpStatus.CONFLICT, "Shop type cannot change because the shop already has orders");

    private final String code;
    private final HttpStatus httpStatus;
    private final String description;

    ErrorCode(String code, HttpStatus httpStatus, String description) {
        this.code = code;
        this.httpStatus = httpStatus;
        this.description = description;
    }

    public HttpStatus httpStatus() {
        return httpStatus;
    }

    public String description() {
        return description;
    }

    public String code() {
        return code;
    }

    public String messageKey() {
        return "error." + name();
    }
}
