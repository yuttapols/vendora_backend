-- V17: the cash taken and the change given are written once, on INSERT, and never change (security review I4-S L4).
-- V16 granted UPDATE on both columns; the entity already marks them updatable = false. V16 took the table-level
-- UPDATE away, so a column-level REVOKE now takes effect.
REVOKE UPDATE (cash_received_satang, change_satang) ON payments FROM vendora_app;
