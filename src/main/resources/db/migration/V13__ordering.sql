-- V13: ordering (Iteration 3). Idempotency, keyset indexes, round uniqueness, table name check, no-delete on
-- financial tables, and messages. See .team/ITER3/design.md section 11.

-- 1. Orders: idempotency key + request hash, both set or both NULL ------------------------------------------
ALTER TABLE orders ADD COLUMN idempotency_key UUID, ADD COLUMN request_hash CHAR(64);
ALTER TABLE orders ADD CONSTRAINT ck_orders_idempotency_pair
    CHECK ((idempotency_key IS NULL) = (request_hash IS NULL));
CREATE UNIQUE INDEX uq_orders_idempotency ON orders (company_id, idempotency_key) WHERE idempotency_key IS NOT NULL;

-- 2. Payments: idempotency key (compared against bill and method in the service) ------------------------------
ALTER TABLE payments ADD COLUMN idempotency_key UUID;
CREATE UNIQUE INDEX uq_payments_idempotency ON payments (company_id, idempotency_key) WHERE idempotency_key IS NOT NULL;

-- 3. my-orders keyset ------------------------------------------------------------------------------------------
CREATE INDEX idx_orders_my_guest ON orders (company_id, guest_id, placed_at DESC, id DESC)
    WHERE guest_id IS NOT NULL AND customer_id IS NULL;
CREATE INDEX idx_orders_my_customer ON orders (company_id, customer_id, placed_at DESC, id DESC)
    WHERE customer_id IS NOT NULL;

-- 4. One round number per bill -------------------------------------------------------------------------------
CREATE UNIQUE INDEX uq_orders_round ON orders (bill_id, round_no) WHERE round_no IS NOT NULL;

-- 5. Stock restore reads movements by order -------------------------------------------------------------------
CREATE INDEX idx_stock_mv_order ON stock_movements (company_id, order_id) WHERE order_id IS NOT NULL;

-- 6. Payment history of a bill --------------------------------------------------------------------------------
CREATE INDEX idx_payments_bill ON payments (company_id, bill_id, id DESC);

-- 7. Table name not blank; financial rows are never deleted (same approach as V10) ------------------------------
ALTER TABLE dining_tables ADD CONSTRAINT ck_tables_name_not_blank CHECK (btrim(name) <> '');
REVOKE DELETE ON bills, orders, order_items, order_item_options, payments FROM vendora_app;

-- 8. Messages ---------------------------------------------------------------------------------------------------
INSERT INTO app_messages (message_key, locale, category, message) VALUES
    ('error.IDEMPOTENCY_KEY_REUSED', 'th', 'ERROR', 'คำขอนี้ถูกส่งไปแล้วด้วยข้อมูลอื่น กรุณาตรวจสอบแล้วลองใหม่'),
    ('error.IDEMPOTENCY_KEY_REUSED', 'en', 'ERROR', 'This request was already sent with different details. Please check and try again.'),
    ('error.BILL_LIMIT_REACHED', 'th', 'ERROR', 'บิลนี้เกินจำนวนหรือยอดสูงสุดแล้ว กรุณาแจ้งพนักงาน'),
    ('error.BILL_LIMIT_REACHED', 'en', 'ERROR', 'This bill has reached its limit. Please ask staff.'),
    ('error.TABLE_LIMIT_REACHED', 'th', 'ERROR', 'เพิ่มโต๊ะไม่ได้ เพราะมีครบ 100 โต๊ะแล้ว'),
    ('error.TABLE_LIMIT_REACHED', 'en', 'ERROR', 'You already have the maximum of 100 tables.'),
    ('error.NOTHING_TO_PAY', 'th', 'ERROR', 'บิลนี้ไม่มียอดที่ต้องชำระ'),
    ('error.NOTHING_TO_PAY', 'en', 'ERROR', 'There is nothing to pay on this bill.'),
    ('email.order-placed.subject', 'th', 'EMAIL', 'ใบสั่งซื้อของคุณ'),
    ('email.order-placed.subject', 'en', 'EMAIL', 'Your order'),
    ('payment.rejectReason.orderCancelled', 'th', 'INFO', 'ออเดอร์ถูกยกเลิก'),
    ('payment.rejectReason.orderCancelled', 'en', 'INFO', 'The order was cancelled'),
    ('success.order.placed', 'th', 'SUCCESS', 'ส่งออเดอร์เรียบร้อย'),
    ('success.order.placed', 'en', 'SUCCESS', 'Order sent'),
    ('success.payment.submitted', 'th', 'SUCCESS', 'แจ้งชำระแล้ว รอร้านยืนยัน'),
    ('success.payment.submitted', 'en', 'SUCCESS', 'Payment sent. Waiting for the shop to confirm.')
ON CONFLICT (message_key, locale) DO NOTHING;
