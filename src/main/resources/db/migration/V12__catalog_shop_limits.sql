-- V12: per-shop catalog limits (security-B H1, fix-plan-B 3.2). Live rows per shop:
-- categories 50, products 300, option groups 1,000, options 3,000. Keep in step with CatalogLimits.MAX_*.
-- Changing a limit later needs a new migration that replaces the function body.
--
-- Advisory lock key (the service must use the same expression, see fix-plan-B "V12 ที่เขียนแล้ว"):
--   pg_advisory_xact_lock(hashtextextended('vendora.catalog_limits:' || <company_id>, 0))

-- 1. Backfill: groups and options of deleted products are soft-deleted too (fix-plan-B 3.1 item 4) ------------
UPDATE option_groups g
   SET deleted_at = p.deleted_at
  FROM products p
 WHERE p.company_id = g.company_id AND p.id = g.product_id
   AND p.deleted_at IS NOT NULL AND g.deleted_at IS NULL;

UPDATE options o
   SET deleted_at = g.deleted_at
  FROM option_groups g
 WHERE g.company_id = o.company_id AND g.id = o.option_group_id
   AND g.deleted_at IS NOT NULL AND o.deleted_at IS NULL;

-- 2. Deferred constraint triggers (same shape as V9) -----------------------------------------------------------
-- Deferred because a replace-all inserts the new rows before it soft-deletes the old ones. The lock serialises
-- commits of the same shop; under READ COMMITTED each count then sees rows committed by the previous holder.
CREATE FUNCTION categories_shop_limit() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    PERFORM pg_advisory_xact_lock(hashtextextended('vendora.catalog_limits:' || NEW.company_id, 0));
    IF (SELECT count(*) FROM categories WHERE company_id = NEW.company_id AND deleted_at IS NULL) > 50 THEN
        RAISE EXCEPTION 'company % has more than 50 categories', NEW.company_id
            USING ERRCODE = '23514', CONSTRAINT = 'ck_categories_max_per_shop';
    END IF;
    RETURN NULL;
END $$;

CREATE CONSTRAINT TRIGGER trg_categories_shop_limit
    AFTER INSERT OR UPDATE OF deleted_at ON categories
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW WHEN (NEW.deleted_at IS NULL)
    EXECUTE FUNCTION categories_shop_limit();

CREATE FUNCTION products_shop_limit() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    PERFORM pg_advisory_xact_lock(hashtextextended('vendora.catalog_limits:' || NEW.company_id, 0));
    IF (SELECT count(*) FROM products WHERE company_id = NEW.company_id AND deleted_at IS NULL) > 300 THEN
        RAISE EXCEPTION 'company % has more than 300 products', NEW.company_id
            USING ERRCODE = '23514', CONSTRAINT = 'ck_products_max_per_shop';
    END IF;
    RETURN NULL;
END $$;

CREATE CONSTRAINT TRIGGER trg_products_shop_limit
    AFTER INSERT OR UPDATE OF deleted_at ON products
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW WHEN (NEW.deleted_at IS NULL)
    EXECUTE FUNCTION products_shop_limit();

CREATE FUNCTION option_groups_shop_limit() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    PERFORM pg_advisory_xact_lock(hashtextextended('vendora.catalog_limits:' || NEW.company_id, 0));
    IF (SELECT count(*) FROM option_groups WHERE company_id = NEW.company_id AND deleted_at IS NULL) > 1000 THEN
        RAISE EXCEPTION 'company % has more than 1000 option groups', NEW.company_id
            USING ERRCODE = '23514', CONSTRAINT = 'ck_option_groups_max_per_shop';
    END IF;
    RETURN NULL;
END $$;

CREATE CONSTRAINT TRIGGER trg_option_groups_shop_limit
    AFTER INSERT OR UPDATE OF deleted_at ON option_groups
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW WHEN (NEW.deleted_at IS NULL)
    EXECUTE FUNCTION option_groups_shop_limit();

CREATE FUNCTION options_shop_limit() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    PERFORM pg_advisory_xact_lock(hashtextextended('vendora.catalog_limits:' || NEW.company_id, 0));
    IF (SELECT count(*) FROM options WHERE company_id = NEW.company_id AND deleted_at IS NULL) > 3000 THEN
        RAISE EXCEPTION 'company % has more than 3000 options', NEW.company_id
            USING ERRCODE = '23514', CONSTRAINT = 'ck_options_max_per_shop';
    END IF;
    RETURN NULL;
END $$;

CREATE CONSTRAINT TRIGGER trg_options_shop_limit
    AFTER INSERT OR UPDATE OF deleted_at ON options
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW WHEN (NEW.deleted_at IS NULL)
    EXECUTE FUNCTION options_shop_limit();

-- 3. Message ER-003-009 CATALOG_LIMIT_REACHED ------------------------------------------------------------------
INSERT INTO app_messages (message_key, locale, category, message) VALUES
    ('error.CATALOG_LIMIT_REACHED', 'th', 'ERROR', 'เพิ่มไม่ได้ เพราะร้านมีรายการถึงจำนวนสูงสุดแล้ว กรุณาลบรายการที่ไม่ใช้ก่อน'),
    ('error.CATALOG_LIMIT_REACHED', 'en', 'ERROR', 'This shop has reached its limit. Please delete items you no longer use first.')
ON CONFLICT (message_key, locale) DO NOTHING;
