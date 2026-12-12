-- Deleting a refresh token checks that no other token still points at it; without an index that is a table scan per row.
CREATE INDEX idx_refresh_replaced_by ON refresh_tokens (replaced_by_id) WHERE replaced_by_id IS NOT NULL;
