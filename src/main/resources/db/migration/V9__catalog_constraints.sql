-- V9: catalog hardening for Iteration 2 (categories, products, option groups, options).
-- No new tables. Soft delete for option groups and options, because order_item_options (V1) points at
-- options (company_id, id) with no cascade and a hard delete would break past orders (design C4).

-- 1. Soft delete of option groups and options ---------------------------------------------------------------
ALTER TABLE option_groups ADD COLUMN deleted_at TIMESTAMPTZ;
ALTER TABLE options       ADD COLUMN deleted_at TIMESTAMPTZ;

-- The V1 indexes cover deleted rows too. Replace them with partial indexes that match the menu and editor
-- queries (live rows only, already in display order). The order_item_options FK needs no index on options.
DROP INDEX idx_option_groups_product;
DROP INDEX idx_options_group;
CREATE INDEX idx_option_groups_product ON option_groups (company_id, product_id, sort_order, id)
    WHERE deleted_at IS NULL;
CREATE INDEX idx_options_group ON options (company_id, option_group_id, sort_order, id)
    WHERE deleted_at IS NULL;

-- 2. Value rules the API already enforces, repeated in the database (BR-P1, BR-P3, BR-P4, BR-S3, BR-S7, Q6) --
ALTER TABLE categories
    ADD CONSTRAINT ck_categories_name_not_blank CHECK (btrim(name) <> '');
ALTER TABLE products
    ADD CONSTRAINT ck_products_name_not_blank   CHECK (btrim(name) <> ''),
    ADD CONSTRAINT ck_products_sku_format       CHECK (sku IS NULL OR sku ~ '^[A-Za-z0-9._-]{1,40}$'),
    ADD CONSTRAINT ck_products_stock_qty_max    CHECK (stock_qty <= 1000000),
    ADD CONSTRAINT ck_products_low_stock_max    CHECK (low_stock_threshold <= 100000),
    ADD CONSTRAINT ck_products_sort_order_range CHECK (sort_order BETWEEN 0 AND 100000);
ALTER TABLE option_groups
    ADD CONSTRAINT ck_option_groups_name_not_blank CHECK (btrim(name) <> '');
ALTER TABLE options
    ADD CONSTRAINT ck_options_name_not_blank CHECK (btrim(name) <> '');

-- 3. A live product must sit in a live category -------------------------------------------------------------
-- The composite FK only proves the category exists and belongs to the shop. Soft delete leaves the row in place,
-- so a product could be created or moved into a category that is being deleted at the same moment.
-- FOR SHARE conflicts with the UPDATE that soft-deletes the category: whichever transaction comes second
-- waits, then sees the other one's result. Category delete must lock its row (FOR UPDATE) before it counts products.
CREATE FUNCTION products_require_live_category() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    PERFORM 1 FROM categories
        WHERE company_id = NEW.company_id AND id = NEW.category_id AND deleted_at IS NULL
        FOR SHARE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'category % of company % is deleted or missing', NEW.category_id, NEW.company_id
            USING ERRCODE = '23514', CONSTRAINT = 'ck_products_category_live';
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER trg_products_category_live
    BEFORE INSERT OR UPDATE OF category_id ON products
    FOR EACH ROW WHEN (NEW.deleted_at IS NULL)
    EXECUTE FUNCTION products_require_live_category();

-- 4. Limits per product (Q11): at most 20 live groups per product, 30 live options per group ----------------
-- Deferred, so a replace-all inside one transaction may insert the new rows before it soft-deletes the old ones
-- (Hibernate flushes inserts before updates). The API validates first; this is the last line of defence.
CREATE FUNCTION option_groups_limit() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    IF (SELECT count(*) FROM option_groups
            WHERE company_id = NEW.company_id AND product_id = NEW.product_id AND deleted_at IS NULL) > 20 THEN
        RAISE EXCEPTION 'product % has more than 20 option groups', NEW.product_id
            USING ERRCODE = '23514', CONSTRAINT = 'ck_option_groups_max_per_product';
    END IF;
    RETURN NULL;
END $$;

CREATE CONSTRAINT TRIGGER trg_option_groups_limit
    AFTER INSERT OR UPDATE OF deleted_at ON option_groups
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW WHEN (NEW.deleted_at IS NULL)
    EXECUTE FUNCTION option_groups_limit();

CREATE FUNCTION options_limit() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    IF (SELECT count(*) FROM options
            WHERE company_id = NEW.company_id AND option_group_id = NEW.option_group_id AND deleted_at IS NULL) > 30 THEN
        RAISE EXCEPTION 'option group % has more than 30 options', NEW.option_group_id
            USING ERRCODE = '23514', CONSTRAINT = 'ck_options_max_per_group';
    END IF;
    RETURN NULL;
END $$;

CREATE CONSTRAINT TRIGGER trg_options_limit
    AFTER INSERT OR UPDATE OF deleted_at ON options
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW WHEN (NEW.deleted_at IS NULL)
    EXECUTE FUNCTION options_limit();
