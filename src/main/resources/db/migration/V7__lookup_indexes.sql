-- Console audit list over all shops: newest first, keyset on (created_at, id).
CREATE INDEX idx_audit_time ON audit_logs (created_at DESC, id DESC);

-- A new link cancels the account's older unused ones.
CREATE INDEX idx_action_tokens_open ON action_tokens (principal_type, principal_id, purpose) WHERE used_at IS NULL;
