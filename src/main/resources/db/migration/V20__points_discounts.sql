-- V20: points, manual discounts and the discount split (Iteration 6, phase 1). See .team/ITER6/design.md section 14.1.
-- The promotion columns are created here too so phase 2 (V21) never touches bills again.

-- 1. bills: the discount is split into promo + manual + points --------------------------------------------------
ALTER TABLE bills
    ADD COLUMN promo_discount_satang      BIGINT       NOT NULL DEFAULT 0,
    ADD COLUMN manual_discount_satang     BIGINT       NOT NULL DEFAULT 0,
    ADD COLUMN points_discount_satang     BIGINT       NOT NULL DEFAULT 0,
    ADD COLUMN promo_snapshot             JSONB,
    ADD COLUMN manual_discount_type       VARCHAR(7),
    ADD COLUMN manual_discount_value      BIGINT,
    ADD COLUMN manual_discount_reason     VARCHAR(200),
    ADD COLUMN manual_discount_by_user_id BIGINT REFERENCES users(id),
    ADD COLUMN manual_discount_at         TIMESTAMPTZ;

-- Nothing wrote a discount before this migration; if a row has one anyway it was a points discount.
UPDATE bills SET points_discount_satang = discount_satang WHERE discount_satang > 0;

ALTER TABLE bills
    ADD CONSTRAINT ck_bills_discount_parts CHECK (
        promo_discount_satang >= 0 AND manual_discount_satang >= 0 AND points_discount_satang >= 0),
    ADD CONSTRAINT ck_bills_discount_split CHECK (
        discount_satang = promo_discount_satang + manual_discount_satang + points_discount_satang),
    ADD CONSTRAINT ck_bills_points_pair CHECK ((points_redeemed = 0) = (points_discount_satang = 0)),
    ADD CONSTRAINT ck_bills_promo CHECK (
        (promo_snapshot IS NOT NULL OR promo_discount_satang = 0)
        AND (promo_snapshot IS NULL OR jsonb_typeof(promo_snapshot) = 'object')),
    ADD CONSTRAINT ck_bills_manual CHECK (
        ((manual_discount_type IS NULL) = (manual_discount_value IS NULL)
            AND (manual_discount_type IS NULL) = (manual_discount_reason IS NULL)
            AND (manual_discount_type IS NULL) = (manual_discount_by_user_id IS NULL)
            AND (manual_discount_type IS NULL) = (manual_discount_at IS NULL))
        AND (manual_discount_type IS NULL OR manual_discount_type IN ('AMOUNT', 'PERCENT'))
        AND (manual_discount_type IS DISTINCT FROM 'PERCENT' OR manual_discount_value BETWEEN 1 AND 100)
        AND (manual_discount_type IS DISTINCT FROM 'AMOUNT' OR manual_discount_value >= 1)
        AND (manual_discount_type IS NOT NULL OR manual_discount_satang = 0));

-- 2. daily_sales: the discount by kind ---------------------------------------------------------------------------
ALTER TABLE daily_sales
    ADD COLUMN promo_discount_satang  BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN manual_discount_satang BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN points_discount_satang BIGINT NOT NULL DEFAULT 0;

UPDATE daily_sales SET points_discount_satang = discount_satang WHERE discount_satang > 0;

ALTER TABLE daily_sales
    ADD CONSTRAINT ck_daily_sales_discount_split CHECK (
        promo_discount_satang >= 0 AND manual_discount_satang >= 0 AND points_discount_satang >= 0
        AND discount_satang = promo_discount_satang + manual_discount_satang + points_discount_satang);

-- 3. point_transactions: a ledger. Rows are written once and never change ----------------------------------------
ALTER TABLE point_transactions ADD COLUMN ref_label VARCHAR(40);

ALTER TABLE point_transactions
    ADD CONSTRAINT ck_point_tx_by_type CHECK (
        (type <> 'EARN' OR (points > 0 AND payment_id IS NOT NULL AND bill_id IS NOT NULL))
        AND (type <> 'REDEEM' OR (points < 0 AND bill_id IS NOT NULL))
        AND (type <> 'REVERSAL' OR bill_id IS NOT NULL)
        AND (type <> 'ADJUST' OR note IS NOT NULL));

-- One take-back per payment (a void takes back the points that payment earned, once).
CREATE UNIQUE INDEX uq_points_takeback_per_payment ON point_transactions (payment_id)
    WHERE payment_id IS NOT NULL AND points < 0;

DROP INDEX idx_points_customer;
CREATE INDEX idx_points_customer ON point_transactions (company_id, customer_id, created_at DESC, id DESC);

REVOKE UPDATE, DELETE ON point_transactions FROM vendora_app;

-- 4. companies: the staff discount cap and bounds for the points rates ---------------------------------------------
ALTER TABLE companies
    ADD COLUMN employee_discount_max_satang  BIGINT   NOT NULL DEFAULT 0
        CHECK (employee_discount_max_satang BETWEEN 0 AND 100000000),
    ADD COLUMN employee_discount_max_percent SMALLINT NOT NULL DEFAULT 0
        CHECK (employee_discount_max_percent BETWEEN 0 AND 100),
    ADD CONSTRAINT ck_companies_points_rates CHECK (
        points_earn_satang_per_point BETWEEN 100 AND 100000
        AND points_redeem_satang_per_point BETWEEN 1 AND 10000);

-- 5. payments: method NONE (a bill whose total is 0 closes itself), created by SYSTEM -----------------------------
-- The V1 checks have generated names, so find them by what they say. Each must match exactly one.
DO $$
DECLARE
    c RECORD;
    n INT;
BEGIN
    FOR c IN
        SELECT * FROM (VALUES
            ('method',  '%BANK_TRANSFER%'),
            ('created_by_type', '%GUEST%'),
            ('paid_by', '%confirmed_by_user_id IS NOT NULL%')
        ) AS t(kind, pattern)
    LOOP
        SELECT count(*) INTO n FROM pg_constraint
         WHERE conrelid = 'payments'::regclass AND contype = 'c'
           AND pg_get_constraintdef(oid) LIKE c.pattern
           AND pg_get_constraintdef(oid) NOT LIKE '%voided_by_user_id%';
        IF n <> 1 THEN
            RAISE EXCEPTION 'V20: expected one payments check for %, found %', c.kind, n;
        END IF;
        EXECUTE (SELECT format('ALTER TABLE payments DROP CONSTRAINT %I', conname) FROM pg_constraint
                  WHERE conrelid = 'payments'::regclass AND contype = 'c'
                    AND pg_get_constraintdef(oid) LIKE c.pattern
                    AND pg_get_constraintdef(oid) NOT LIKE '%voided_by_user_id%');
    END LOOP;
END $$;

ALTER TABLE payments
    ADD CONSTRAINT ck_payments_method CHECK (method IN ('CASH', 'PROMPTPAY', 'BANK_TRANSFER', 'NONE')),
    ADD CONSTRAINT ck_payments_created_by_type CHECK (created_by_type IN ('GUEST', 'CUSTOMER', 'STAFF', 'SYSTEM')),
    ADD CONSTRAINT ck_payments_paid_by CHECK (
        status <> 'PAID'
        OR (confirmed_at IS NOT NULL AND (confirmed_by_user_id IS NOT NULL OR created_by_type = 'SYSTEM'))),
    ADD CONSTRAINT ck_payments_none CHECK (
        method <> 'NONE'
        OR (amount_satang = 0 AND status IN ('PAID', 'VOIDED') AND idempotency_key IS NULL)),
    ADD CONSTRAINT ck_payments_amount_positive CHECK (method = 'NONE' OR amount_satang > 0);
-- ck_payments_cash_fields (V16) already holds for NONE (no cash_received_satang). No new payments column, so the
-- V16 column GRANT stays as it is.

-- 6. daily_sales: bills closed with no money --------------------------------------------------------------------
ALTER TABLE daily_sales ADD COLUMN none_count INT NOT NULL DEFAULT 0 CHECK (none_count >= 0);

ALTER TABLE daily_sales DROP CONSTRAINT ck_daily_sales_net;
ALTER TABLE daily_sales
    ADD CONSTRAINT ck_daily_sales_net CHECK (
        net_satang = gross_satang - discount_satang
        AND net_satang = cash_satang + promptpay_satang + transfer_satang
        AND bill_count = cash_count + promptpay_count + transfer_count + none_count);

-- 7. Messages -----------------------------------------------------------------------------------------------------
INSERT INTO app_messages (message_key, locale, category, message) VALUES
    ('error.MEMBER_LOGIN_REQUIRED', 'th', 'ERROR', 'กรุณาเข้าสู่ระบบสมาชิกเพื่อใช้แต้ม'),
    ('error.MEMBER_LOGIN_REQUIRED', 'en', 'ERROR', 'Please sign in as a member to use points.'),
    ('error.DISCOUNT_OVER_CAP', 'th', 'ERROR', 'ส่วนลดเกินวงเงินที่เจ้าของร้านกำหนด'),
    ('error.DISCOUNT_OVER_CAP', 'en', 'ERROR', 'The discount is above the limit set by the shop owner.'),
    ('error.DISCOUNT_EXCEEDS_BILL', 'th', 'ERROR', 'ส่วนลดเกินยอดบิล'),
    ('error.DISCOUNT_EXCEEDS_BILL', 'en', 'ERROR', 'The discount is more than the bill.'),
    ('error.BILL_MEMBER_MISMATCH', 'th', 'ERROR', 'บิลนี้ผูกกับสมาชิกคนอื่น กรุณาแจ้งพนักงาน'),
    ('error.BILL_MEMBER_MISMATCH', 'en', 'ERROR', 'This bill belongs to another member. Please ask staff.'),
    ('error.MEMBER_NOT_ACTIVE', 'th', 'ERROR', 'บัญชีสมาชิกนี้ถูกปิดใช้งาน'),
    ('error.MEMBER_NOT_ACTIVE', 'en', 'ERROR', 'This member account is disabled.'),
    ('validation.discount.percent', 'th', 'VALIDATION', 'เปอร์เซ็นต์ส่วนลดต้องอยู่ระหว่าง 1 ถึง 100'),
    ('validation.discount.percent', 'en', 'VALIDATION', 'The discount percent must be between 1 and 100.'),
    ('validation.points.range', 'th', 'VALIDATION', 'จำนวนแต้มอยู่นอกช่วงที่ใช้ได้'),
    ('validation.points.range', 'en', 'VALIDATION', 'The number of points is out of range.'),
    ('success.points.adjusted', 'th', 'SUCCESS', 'ปรับแต้มแล้ว'),
    ('success.points.adjusted', 'en', 'SUCCESS', 'Points adjusted'),
    ('success.discount.saved', 'th', 'SUCCESS', 'บันทึกส่วนลดแล้ว'),
    ('success.discount.saved', 'en', 'SUCCESS', 'Discount saved')
ON CONFLICT (message_key, locale) DO NOTHING;
