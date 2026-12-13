-- V10: stock history (BR-S5, BR-S6) and its keyset index.

-- 1. Rules per movement kind. Sign and bounds follow BR-S6 and Q6; an ADJUST needs a real note.
ALTER TABLE stock_movements
    ADD CONSTRAINT ck_stock_mv_after_max   CHECK (qty_after <= 1000000),
    ADD CONSTRAINT ck_stock_mv_sign        CHECK (
        CASE reason WHEN 'RESTOCK' THEN qty_change > 0
                    WHEN 'ORDER_CANCELLED' THEN qty_change > 0
                    WHEN 'ORDER_ACCEPTED' THEN qty_change < 0
                    ELSE TRUE END),
    ADD CONSTRAINT ck_stock_mv_note_not_blank CHECK (note IS NULL OR btrim(note) <> ''),
    ADD CONSTRAINT ck_stock_mv_order_reason   CHECK ((reason IN ('ORDER_ACCEPTED','ORDER_CANCELLED')) = (order_id IS NOT NULL));

-- 2. Keyset paging: ORDER BY created_at DESC, id DESC with (created_at, id) < (:t, :id).
-- One index per access path, each ending in id so the order is total and no sort step is needed.
-- Replaces idx_stock_mv_time and idx_stock_mv_product_time (neither has id, and the second is ascending).
DROP INDEX idx_stock_mv_time;
DROP INDEX idx_stock_mv_product_time;
CREATE INDEX idx_stock_mv_company_time ON stock_movements (company_id, created_at DESC, id DESC);
CREATE INDEX idx_stock_mv_product_time ON stock_movements (company_id, product_id, created_at DESC, id DESC);
CREATE INDEX idx_stock_mv_reason_time ON stock_movements (company_id, reason, created_at DESC, id DESC);

-- 3. The history is append-only. The application role may read and insert but never rewrite or delete it.
-- (The default privileges set up at database creation grant all four; take two back for this table only.)
REVOKE UPDATE, DELETE ON stock_movements FROM vendora_app;
