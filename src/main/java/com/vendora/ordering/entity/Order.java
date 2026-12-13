package com.vendora.ordering.entity;

import com.vendora.common.persistence.TenantScopedEntity;
import com.vendora.ordering.model.OrderActor;
import com.vendora.ordering.model.OrderChannel;
import com.vendora.ordering.model.OrderStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

// "Order" is a reserved word in queries, so the entity is called ShopOrder there. Lock the bill before the order.
@Entity(name = "ShopOrder")
@Table(name = "orders")
public class Order extends TenantScopedEntity {

    // Personal data: shown to the shop's staff only, never in a public response, log or email.
    public record Contact(String name, String phone, String email) {

        @Override
        public String toString() {
            return "Contact[***]";
        }
    }

    public record Idempotency(UUID key, String requestHash) {}

    @Column(name = "bill_id", nullable = false, updatable = false)
    private long billId;

    @Column(name = "public_token", nullable = false, updatable = false, length = 32)
    private String publicToken;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 10)
    private OrderChannel channel;

    @Column(name = "queue_no", updatable = false, length = 8)
    private String queueNo;

    @Column(name = "business_date", nullable = false, updatable = false)
    private LocalDate businessDate;

    @Column(name = "table_id", updatable = false)
    private Long tableId;

    @Column(name = "round_no", updatable = false)
    private Short roundNo;

    @Column(name = "customer_id")
    private Long customerId;

    @Column(name = "guest_id")
    private UUID guestId;

    @Column(name = "guest_name", updatable = false, length = 40)
    private String guestName;

    @Column(name = "guest_phone", updatable = false, length = 10)
    private String guestPhone;

    @Column(name = "guest_email", updatable = false, columnDefinition = "citext")
    private String guestEmail;

    @Column(nullable = false, updatable = false, length = 5)
    private String locale;

    @Column(updatable = false, length = 200)
    private String note;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private OrderStatus status = OrderStatus.PLACED;

    @Column(name = "subtotal_satang", nullable = false, updatable = false)
    private long subtotalSatang;

    @Column(name = "stock_deducted", nullable = false)
    private boolean stockDeducted;

    @Column(name = "cancelled_reason", length = 200)
    private String cancelledReason;

    @Column(name = "placed_at", nullable = false, updatable = false)
    private Instant placedAt;

    @Column(name = "accepted_at")
    private Instant acceptedAt;

    @Column(name = "accepted_by_user_id")
    private Long acceptedByUserId;

    @Column(name = "ready_at")
    private Instant readyAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "cancelled_by_user_id")
    private Long cancelledByUserId;

    @Column(name = "idempotency_key", updatable = false)
    private UUID idempotencyKey;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "request_hash", updatable = false, length = 64)
    private String requestHash;

    protected Order() {}

    public static Order forQueue(
            long billId,
            String publicToken,
            String queueNo,
            LocalDate businessDate,
            OrderActor owner,
            Contact contact,
            String locale,
            String note,
            long subtotalSatang,
            Instant placedAt,
            Idempotency idempotency) {
        Order o = new Order();
        o.channel = OrderChannel.QUEUE;
        o.billId = billId;
        o.publicToken = publicToken;
        o.queueNo = queueNo;
        o.businessDate = businessDate;
        o.customerId = owner.customerId();
        o.guestId = owner.guestIdToStore();
        o.guestName = contact.name();
        o.guestPhone = contact.phone();
        o.guestEmail = contact.email();
        o.locale = locale;
        o.note = note;
        o.subtotalSatang = subtotalSatang;
        o.placedAt = placedAt;
        o.idempotencyKey = idempotency.key();
        o.requestHash = idempotency.requestHash();
        return o;
    }

    // No contact: the kitchen goes by the name of the table (BR-O6).
    public static Order forTable(
            Bill bill,
            String publicToken,
            int roundNo,
            LocalDate businessDate,
            OrderActor owner,
            String locale,
            String note,
            long subtotalSatang,
            Instant placedAt,
            Idempotency idempotency) {
        Order o = new Order();
        o.channel = OrderChannel.TABLE;
        o.billId = bill.getId();
        o.tableId = bill.getTableId();
        o.publicToken = publicToken;
        o.roundNo = (short) roundNo;
        o.businessDate = businessDate;
        o.customerId = owner.customerId();
        o.guestId = owner.guestIdToStore();
        o.locale = locale;
        o.note = note;
        o.subtotalSatang = subtotalSatang;
        o.placedAt = placedAt;
        o.idempotencyKey = idempotency.key();
        o.requestHash = idempotency.requestHash();
        return o;
    }

    public void accept(long staffId, Instant now) {
        status = OrderStatus.PREPARING;
        stockDeducted = true;
        acceptedAt = now;
        acceptedByUserId = staffId;
    }

    public void ready(Instant now) {
        status = OrderStatus.READY;
        readyAt = now;
    }

    // COMPLETED for a queue order, SERVED for a table order.
    public void finish(OrderStatus end, Instant now) {
        status = end;
        finishedAt = now;
    }

    // staffId and reason are null when the customer cancels.
    public void cancel(String reason, Long staffId, Instant now) {
        status = OrderStatus.CANCELLED;
        cancelledReason = reason;
        cancelledByUserId = staffId;
        cancelledAt = now;
    }

    public long getBillId() {
        return billId;
    }

    public String getPublicToken() {
        return publicToken;
    }

    public OrderChannel getChannel() {
        return channel;
    }

    public String getQueueNo() {
        return queueNo;
    }

    public Long getTableId() {
        return tableId;
    }

    public Integer getRoundNo() {
        return roundNo == null ? null : roundNo.intValue();
    }

    public Long getCustomerId() {
        return customerId;
    }

    public UUID getGuestId() {
        return guestId;
    }

    public String getGuestName() {
        return guestName;
    }

    public String getGuestPhone() {
        return guestPhone;
    }

    public String getGuestEmail() {
        return guestEmail;
    }

    public String getLocale() {
        return locale;
    }

    public String getNote() {
        return note;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public long getSubtotalSatang() {
        return subtotalSatang;
    }

    public boolean isStockDeducted() {
        return stockDeducted;
    }

    public String getCancelledReason() {
        return cancelledReason;
    }

    public Instant getPlacedAt() {
        return placedAt;
    }

    public Instant getAcceptedAt() {
        return acceptedAt;
    }

    public Instant getReadyAt() {
        return readyAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public boolean isFinal() {
        return status == OrderStatus.COMPLETED || status == OrderStatus.SERVED || status == OrderStatus.CANCELLED;
    }

    public String getRequestHash() {
        return requestHash;
    }
}
