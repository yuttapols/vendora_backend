-- V15: the price before a markdown, as it was when the order was sent (products.full_price_satang). Display only:
-- line_total_satang never includes it. NULL = not marked down, and every order from before this version.
ALTER TABLE order_items
    ADD COLUMN full_unit_price_satang BIGINT,
    ADD CONSTRAINT ck_order_items_full_price CHECK (full_unit_price_satang > unit_price_satang);
