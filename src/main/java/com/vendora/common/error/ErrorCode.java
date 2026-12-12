package com.vendora.common.error;

import org.springframework.http.HttpStatus;

// Business error codes: ER-GGNNN (GG = group). Codes are permanent — never renumber or reuse.
// description = why the error happens; shown as errorDesc. Catalog: vendora_document docs/09 §4.
public enum ErrorCode {
    VALIDATION("ER-00001", HttpStatus.BAD_REQUEST, "Request fields failed validation; see data.fieldErrors"),
    MALFORMED_REQUEST(
            "ER-00002",
            HttpStatus.BAD_REQUEST,
            "Body is not valid JSON, a parameter has the wrong type, or a required parameter is missing"),
    IDEMPOTENCY_KEY_REQUIRED(
            "ER-00003",
            HttpStatus.BAD_REQUEST,
            "Idempotency-Key header is missing on an endpoint that creates orders or payments"),
    NOT_FOUND("ER-00004", HttpStatus.NOT_FOUND, "Resource does not exist or belongs to another shop"),
    CONCURRENT_UPDATE(
            "ER-00005",
            HttpStatus.CONFLICT,
            "Record was modified by another request after it was loaded (optimistic lock)"),
    DATA_CONFLICT("ER-00006", HttpStatus.CONFLICT, "Database constraint violated with no specific business mapping"),
    RATE_LIMITED(
            "ER-00007",
            HttpStatus.TOO_MANY_REQUESTS,
            "Too many requests from this IP/user/email within the rate-limit window; retry after Retry-After seconds"),
    FILE_TOO_LARGE(
            "ER-00008", HttpStatus.CONTENT_TOO_LARGE, "Uploaded file exceeds the size limit for this upload type"),
    UNSUPPORTED_FILE_TYPE(
            "ER-00009",
            HttpStatus.UNSUPPORTED_MEDIA_TYPE,
            "File content is not a JPEG, PNG or WEBP image (checked by magic bytes) or cannot be decoded"),
    INVALID_CREDENTIALS(
            "ER-01001",
            HttpStatus.UNAUTHORIZED,
            "Login failed: email/phone not found, password wrong, or account not yet activated"),
    ACCOUNT_LOCKED(
            "ER-01002",
            HttpStatus.LOCKED,
            "Account locked for 15 minutes after 5 consecutive failed logins (or 20 failures from one IP in 15 minutes)"),
    ACCOUNT_DISABLED("ER-01003", HttpStatus.FORBIDDEN, "Account was disabled by the shop admin or Vendora"),
    EMAIL_NOT_VERIFIED("ER-01004", HttpStatus.FORBIDDEN, "Shop owner has not clicked the email verification link yet"),
    TOKEN_EXPIRED("ER-01005", HttpStatus.UNAUTHORIZED, "Access or refresh token has expired"),
    REFRESH_REUSED(
            "ER-01006",
            HttpStatus.UNAUTHORIZED,
            "An already-rotated refresh token was used again; all sessions of this account were revoked"),
    ACTION_TOKEN_INVALID(
            "ER-01007",
            HttpStatus.BAD_REQUEST,
            "Verify/invite/reset link is unknown, expired, already used, or for another purpose"),
    PASSWORD_POLICY(
            "ER-01008",
            HttpStatus.BAD_REQUEST,
            "Password must be 8-72 characters, at most 72 bytes, contain a letter and a digit, differ from the email, and not be a common password"),
    CURRENT_PASSWORD_WRONG(
            "ER-01009", HttpStatus.BAD_REQUEST, "Current password supplied for change-password does not match"),
    EMAIL_TAKEN(
            "ER-01010",
            HttpStatus.CONFLICT,
            "Email is already used by another staff account (emails are unique across all shops)"),
    CUSTOMER_ALREADY_EXISTS(
            "ER-01011", HttpStatus.CONFLICT, "Phone or email is already registered as a member of this shop"),
    LAST_ADMIN("ER-01012", HttpStatus.CONFLICT, "Action would leave the shop without an active ADMIN_COMPANY"),
    TENANT_MISMATCH(
            "ER-01013", HttpStatus.FORBIDDEN, "Customer token belongs to a different shop than the one in the URL"),
    SLUG_TAKEN("ER-02001", HttpStatus.CONFLICT, "Shop URL (slug) is already used by another shop"),
    SLUG_RESERVED("ER-02002", HttpStatus.BAD_REQUEST, "Slug is a reserved word (admin, api, console, ...)"),
    SLUG_CHANGE_TOO_SOON("ER-02003", HttpStatus.CONFLICT, "Slug was already changed within the last 30 days"),
    COMPANY_SUSPENDED("ER-02004", HttpStatus.FORBIDDEN, "Shop is suspended by Vendora; staff APIs are blocked"),
    SHOP_NOT_PUBLISHED(
            "ER-02005",
            HttpStatus.NOT_FOUND,
            "Shop is not published or not verified yet, so it is hidden from customers"),
    SHOP_CLOSED("ER-02006", HttpStatus.CONFLICT, "Shop is temporarily closed or outside business hours"),
    PUBLISH_REQUIREMENTS(
            "ER-02007", HttpStatus.CONFLICT, "Shop cannot be published until at least one payment method is enabled"),
    CAPABILITY_NOT_ENABLED("ER-02008", HttpStatus.CONFLICT, "Feature is not available for this shop type"),
    PAYMENT_METHOD_DISABLED("ER-02009", HttpStatus.CONFLICT, "Shop has not enabled the requested payment method"),
    CATEGORY_NOT_EMPTY("ER-03001", HttpStatus.CONFLICT, "Category still contains products"),
    CATEGORY_NAME_DUPLICATE("ER-03002", HttpStatus.CONFLICT, "Another category in this shop has the same name"),
    SKU_DUPLICATE("ER-03003", HttpStatus.CONFLICT, "Another product in this shop has the same SKU"),
    PRODUCT_UNAVAILABLE("ER-03004", HttpStatus.CONFLICT, "Product is unavailable, deleted, or out of stock"),
    INVALID_OPTION_SELECTION(
            "ER-03005",
            HttpStatus.BAD_REQUEST,
            "Selected options violate the option group's min/max rules or do not belong to the product"),
    INSUFFICIENT_STOCK("ER-03006", HttpStatus.CONFLICT, "Requested quantity exceeds remaining stock"),
    STOCK_NOT_TRACKED(
            "ER-03007", HttpStatus.CONFLICT, "Stock adjustment requested for a product without stock tracking"),
    ORDER_INVALID_STATUS("ER-04001", HttpStatus.CONFLICT, "Action is not allowed in the order's current status"),
    ORDER_TOO_MANY_ITEMS("ER-04002", HttpStatus.BAD_REQUEST, "Order contains more than 50 line items"),
    BILL_NOT_PAID("ER-04003", HttpStatus.CONFLICT, "Action requires the bill to be paid first"),
    BILL_NOT_OPEN("ER-04004", HttpStatus.CONFLICT, "Bill is already closed"),
    BILL_PAYMENT_IN_PROGRESS("ER-04005", HttpStatus.CONFLICT, "Bill has a pending payment, so new orders are blocked"),
    TABLE_NOT_OPEN("ER-04006", HttpStatus.CONFLICT, "Shop requires staff to open the table before ordering"),
    TABLE_ORDERING_DISABLED("ER-04007", HttpStatus.CONFLICT, "Ordering is disabled for this table"),
    TABLE_HAS_OPEN_BILL("ER-04008", HttpStatus.CONFLICT, "Table already has an open bill"),
    TABLE_NAME_DUPLICATE("ER-04009", HttpStatus.CONFLICT, "Another table in this shop has the same name"),
    TABLE_NOT_FOUND("ER-04010", HttpStatus.NOT_FOUND, "QR token is unknown or the table was deleted/regenerated"),
    PAYMENT_INVALID_STATUS(
            "ER-05001", HttpStatus.CONFLICT, "Payment is not PENDING (already confirmed, rejected or voided)"),
    PAYMENT_ALREADY_ACTIVE("ER-05002", HttpStatus.CONFLICT, "Bill already has a PENDING or PAID payment"),
    CASH_INSUFFICIENT("ER-05003", HttpStatus.BAD_REQUEST, "Cash received is less than the amount due"),
    SLIP_NOT_ALLOWED("ER-05004", HttpStatus.CONFLICT, "Shop has disabled slip upload"),
    POINTS_DISABLED("ER-05005", HttpStatus.CONFLICT, "Shop has not enabled loyalty points"),
    INSUFFICIENT_POINTS("ER-05006", HttpStatus.CONFLICT, "Customer's points balance is lower than requested"),
    POINTS_EXCEED_BILL("ER-05007", HttpStatus.BAD_REQUEST, "Redeemed points would exceed the bill total"),
    POINTS_ALREADY_REDEEMED("ER-05008", HttpStatus.CONFLICT, "Points were already redeemed on this bill"),
    REPORT_RANGE_TOO_LARGE(
            "ER-06001",
            HttpStatus.BAD_REQUEST,
            "Report date range exceeds the allowed maximum (92 days / 36 months / 10 years)"),
    EXPORT_TOO_LARGE("ER-06002", HttpStatus.BAD_REQUEST, "Export would exceed 100,000 rows"),
    SHOP_TYPE_LOCKED("ER-06003", HttpStatus.CONFLICT, "Shop type cannot change because the shop already has orders");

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
