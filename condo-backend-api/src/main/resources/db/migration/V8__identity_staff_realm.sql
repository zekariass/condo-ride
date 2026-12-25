-- Staff realm (technical design §20.1, API specification §2.9): email + password (Argon2id) + TOTP MFA,
-- 8-hour server-side sessions that every /admin/v1 request checks.

-- MFA state on the account. totp_secret_enc is AES-256-GCM ciphertext (platform FieldCipher); it and
-- mfa_enrolled_at are set together when enrolment is confirmed.
ALTER TABLE identity.staff_users
  ADD COLUMN mfa_enrolled_at   timestamptz,
  ADD COLUMN totp_last_step    bigint,                                       -- last accepted RFC 6238 time step (replay guard)
  ADD COLUMN last_signed_in_at timestamptz,
  ADD COLUMN updated_at        timestamptz NOT NULL DEFAULT now(),
  ADD CONSTRAINT staff_users_mfa_chk CHECK ((totp_secret_enc IS NULL) = (mfa_enrolled_at IS NULL));

CREATE INDEX staff_role_assignments_staff_idx ON identity.staff_role_assignments (staff_id);

-- One row per correct password: the opaque mfaToken (stored as SHA-256) that the MFA step must present.
-- It lives 5 minutes, allows 5 wrong codes and is consumed on success. During enrolment it carries the
-- not-yet-confirmed TOTP secret, encrypted like the final one.
CREATE TABLE identity.staff_mfa_challenges (
  id                      uuid        PRIMARY KEY,
  staff_id                uuid        NOT NULL REFERENCES identity.staff_users (id),
  token_hash              text        NOT NULL UNIQUE,
  attempts                smallint    NOT NULL DEFAULT 0 CHECK (attempts >= 0),
  pending_totp_secret_enc bytea,
  expires_at              timestamptz NOT NULL,
  consumed_at             timestamptz,                                       -- set on success or when attempts run out
  ip                      inet,
  created_at              timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX staff_mfa_challenges_staff_idx ON identity.staff_mfa_challenges (staff_id);
CREATE INDEX staff_mfa_challenges_created_idx ON identity.staff_mfa_challenges (created_at);  -- retention purge (30 days)

-- Staff sessions. The access token carries the id as its "sid" claim; revoking the row ends the session at once.
CREATE TABLE identity.staff_sessions (
  id         uuid        PRIMARY KEY,
  staff_id   uuid        NOT NULL REFERENCES identity.staff_users (id),
  created_at timestamptz NOT NULL DEFAULT now(),
  expires_at timestamptz NOT NULL,
  revoked_at timestamptz,
  ip         inet,
  user_agent text        CHECK (char_length(user_agent) <= 256),
  CHECK (expires_at > created_at)
);
CREATE INDEX staff_sessions_staff_idx ON identity.staff_sessions (staff_id) WHERE revoked_at IS NULL;
