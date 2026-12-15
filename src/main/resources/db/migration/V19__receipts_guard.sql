-- V19: the database enforces the two rules V18's column GRANT cannot (review I5-S L2).
-- voided_at goes from NULL to a value once and never changes again (BR-PM7: void once).
-- print_count only grows (the first print is the original, later ones are copies).
-- The app already writes only "SET voided_at = :now ... AND voided_at IS NULL" and "print_count + 1"; this stops a
-- bug or an injected UPDATE run as vendora_app from bringing a voided receipt back or printing a second original.

CREATE FUNCTION receipts_guard() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.voided_at IS NOT NULL AND NEW.voided_at IS DISTINCT FROM OLD.voided_at THEN
        RAISE EXCEPTION 'receipt % is already voided', OLD.id
            USING ERRCODE = '23514', CONSTRAINT = 'ck_receipts_void_once';
    END IF;
    IF NEW.print_count < OLD.print_count THEN
        RAISE EXCEPTION 'print_count of receipt % cannot go down', OLD.id
            USING ERRCODE = '23514', CONSTRAINT = 'ck_receipts_print_count_grows';
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER trg_receipts_guard
    BEFORE UPDATE ON receipts
    FOR EACH ROW EXECUTE FUNCTION receipts_guard();
