-- V18: receipts (Iteration 5). Append-only financial records, one active receipt per bill, messages.
-- See .team/ITER5/design.md section 6.

-- 1. A receipt is financial data: never deleted, never edited except print_count and voided_at ----------------
-- A column-level GRANT only restricts anything once the table-level UPDATE is gone, so take it away first.
-- A column added to receipts later MUST be added to this GRANT in its own migration, otherwise the app cannot
-- update it. snapshot is never added: it is written once at issue time.
REVOKE DELETE ON receipts FROM vendora_app;
REVOKE UPDATE ON receipts FROM vendora_app;
GRANT UPDATE (print_count, voided_at) ON receipts TO vendora_app;

-- 2. At most one active (not voided) receipt per bill (BR-R1) ---------------------------------------------------
CREATE UNIQUE INDEX uq_receipts_active_bill ON receipts (company_id, bill_id) WHERE voided_at IS NULL;

-- 3. Shape checks ------------------------------------------------------------------------------------------------
ALTER TABLE receipts
    ADD CONSTRAINT ck_receipts_no_format CHECK (receipt_no ~ '^[0-9]{4}-[0-9]{6,9}$'),
    ADD CONSTRAINT ck_receipts_print_count CHECK (print_count >= 0),
    ADD CONSTRAINT ck_receipts_snapshot CHECK (jsonb_typeof(snapshot) = 'object' AND snapshot ? 'v');

-- 4. Messages ----------------------------------------------------------------------------------------------------
INSERT INTO app_messages (message_key, locale, category, message) VALUES
    ('email.receipt.subject', 'th', 'EMAIL', 'ใบเสร็จรับเงินของคุณ'),
    ('email.receipt.subject', 'en', 'EMAIL', 'Your receipt')
ON CONFLICT (message_key, locale) DO NOTHING;
