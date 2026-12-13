-- V16: back office (Iteration 4). Payment confirmation fields, sales ledger guards, indexes and messages.
-- See .team/ITER4/design.md section 8.

-- 1. Payments: the shop-local day a payment was confirmed. Void takes the sale back from this same day. ---------
ALTER TABLE payments ADD COLUMN business_date DATE;

-- Backfill before the CHECK: rows that are already PAID or VOIDED get the day of confirmed_at in the shop's zone.
UPDATE payments p
   SET business_date = (p.confirmed_at AT TIME ZONE c.timezone)::date
  FROM companies c
 WHERE c.id = p.company_id
   AND p.status IN ('PAID', 'VOIDED')
   AND p.business_date IS NULL;

ALTER TABLE payments ADD CONSTRAINT ck_payments_business_date
    CHECK ((status IN ('PAID', 'VOIDED')) = (business_date IS NOT NULL));

-- 2. Payments: cash, void and reason rules ---------------------------------------------------------------------
ALTER TABLE payments
    ADD CONSTRAINT ck_payments_cash_fields CHECK (
        (method = 'CASH') = (cash_received_satang IS NOT NULL)
        AND (cash_received_satang IS NULL) = (change_satang IS NULL)
        AND (cash_received_satang IS NULL OR change_satang = cash_received_satang - amount_satang)),
    ADD CONSTRAINT ck_payments_cash_not_pending CHECK (method <> 'CASH' OR status <> 'PENDING'),
    ADD CONSTRAINT ck_payments_void_by CHECK (status <> 'VOIDED' OR voided_by_user_id IS NOT NULL),
    ADD CONSTRAINT ck_payments_reasons_not_blank CHECK (
        (reject_reason IS NULL OR btrim(reject_reason) <> '')
        AND (void_reason IS NULL OR btrim(void_reason) <> ''));

-- 3. The queue of payments waiting to be confirmed, oldest first -----------------------------------------------
DROP INDEX idx_payments_pending;
CREATE INDEX idx_payments_pending ON payments (company_id, created_at, id) WHERE status = 'PENDING';

-- 4. Sales rebuild and reconcile read PAID payments by day -----------------------------------------------------
CREATE INDEX idx_payments_paid_date ON payments (company_id, business_date) WHERE status = 'PAID';

-- 5. daily_sales: bills per method, and no negative or inconsistent day --------------------------------------
ALTER TABLE daily_sales
    ADD COLUMN cash_count      INT NOT NULL DEFAULT 0,
    ADD COLUMN promptpay_count INT NOT NULL DEFAULT 0,
    ADD COLUMN transfer_count  INT NOT NULL DEFAULT 0;

ALTER TABLE daily_sales
    ADD CONSTRAINT ck_daily_sales_non_negative CHECK (
        bill_count >= 0 AND order_count >= 0 AND items_sold >= 0
        AND gross_satang >= 0 AND discount_satang >= 0 AND net_satang >= 0
        AND cash_satang >= 0 AND promptpay_satang >= 0 AND transfer_satang >= 0
        AND cash_count >= 0 AND promptpay_count >= 0 AND transfer_count >= 0),
    ADD CONSTRAINT ck_daily_sales_net CHECK (
        net_satang = gross_satang - discount_satang
        AND net_satang = cash_satang + promptpay_satang + transfer_satang
        AND bill_count = cash_count + promptpay_count + transfer_count);

-- 6. daily_product_sales: no negative day ----------------------------------------------------------------------
ALTER TABLE daily_product_sales
    ADD CONSTRAINT ck_dps_non_negative CHECK (quantity >= 0 AND net_satang >= 0);

-- 7. The app role may not change what a payment is worth or which bill it belongs to ---------------------------
-- A column-level REVOKE does nothing while the role holds table-level UPDATE (the default privilege), so take
-- the table-level grant away and grant every column except the immutable ones. The entity already marks the
-- same columns updatable = false. A column added to payments later MUST be added to this GRANT in its own
-- migration, otherwise the app cannot update it.
REVOKE UPDATE ON payments FROM vendora_app;
GRANT UPDATE (
    status, cash_received_satang, change_satang, slip_uploaded_at, slip_image_id,
    confirmed_by_user_id, confirmed_at, business_date,
    rejected_by_user_id, rejected_at, reject_reason,
    voided_by_user_id, voided_at, void_reason,
    updated_at, version
) ON payments TO vendora_app;

-- 8. Messages ---------------------------------------------------------------------------------------------------
INSERT INTO app_messages (message_key, locale, category, message) VALUES
    ('success.payment.confirmed', 'th', 'SUCCESS', 'ยืนยันการชำระเงินแล้ว'),
    ('success.payment.confirmed', 'en', 'SUCCESS', 'Payment confirmed'),
    ('success.payment.rejected', 'th', 'SUCCESS', 'ปฏิเสธการชำระเงินแล้ว'),
    ('success.payment.rejected', 'en', 'SUCCESS', 'Payment rejected'),
    ('success.payment.voided', 'th', 'SUCCESS', 'ยกเลิกการชำระเงินแล้ว บิลกลับมาเปิดอีกครั้ง'),
    ('success.payment.voided', 'en', 'SUCCESS', 'Payment voided. The bill is open again.'),
    ('success.payment.cashReceived', 'th', 'SUCCESS', 'รับเงินสดแล้ว'),
    ('success.payment.cashReceived', 'en', 'SUCCESS', 'Cash received')
ON CONFLICT (message_key, locale) DO NOTHING;
