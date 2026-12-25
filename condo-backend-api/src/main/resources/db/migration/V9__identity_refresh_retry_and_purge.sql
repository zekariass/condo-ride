-- Refresh retry grace (technical design §20.1): a rotated token points at the token that replaced it, so a retry of
-- a rotation whose response was lost can be told apart from reuse of a stolen token.
ALTER TABLE identity.refresh_tokens
  ADD COLUMN replaced_by uuid REFERENCES identity.refresh_tokens (id) ON DELETE SET NULL;

-- The daily purge (OtpPurgeJob) deletes refresh-token families and staff sessions expired more than 30 days ago.
CREATE INDEX refresh_tokens_expires_idx ON identity.refresh_tokens (expires_at);
CREATE INDEX staff_sessions_expires_idx ON identity.staff_sessions (expires_at);
