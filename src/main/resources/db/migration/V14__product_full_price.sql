-- V14: the price before a markdown, shown struck through next to the price. Display only: orders and bills
-- are always worked out from price_satang. NULL = not marked down.
ALTER TABLE products
    ADD COLUMN full_price_satang BIGINT,
    ADD CONSTRAINT ck_products_full_price
        CHECK (full_price_satang > price_satang AND full_price_satang <= 10000000);

INSERT INTO app_messages (message_key, locale, category, message) VALUES
    ('validation.product.fullPrice', 'th', 'VALIDATION', 'ราคาก่อนลดต้องมากกว่าราคาขาย'),
    ('validation.product.fullPrice', 'en', 'VALIDATION', 'The price before discount must be above the price.')
ON CONFLICT (message_key, locale) DO NOTHING;
