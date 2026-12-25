-- Identity (database design §3, technical design §20.1): riders/drivers sign in by phone OTP; staff are a separate realm.

CREATE TABLE identity.users (
  id                 uuid        PRIMARY KEY,
  phone_e164         text        NOT NULL UNIQUE CHECK (phone_e164 ~ '^\+251[79][0-9]{8}$'),  -- ★ Ethio Telecom 9x / Safaricom 7x
  phone_verified_at  timestamptz,
  first_name         text        CHECK (char_length(first_name) BETWEEN 1 AND 60),
  last_name          text        CHECK (char_length(last_name) BETWEEN 1 AND 60),
  preferred_language text        NOT NULL DEFAULT 'am' CHECK (preferred_language IN ('am', 'en', 'om')),
  time_display       text        NOT NULL DEFAULT 'ETHIOPIAN' CHECK (time_display IN ('ETHIOPIAN', 'INTERNATIONAL')),
  calendar_display   text        NOT NULL DEFAULT 'GREGORIAN' CHECK (calendar_display IN ('ETHIOPIAN', 'GREGORIAN')),
  status             text        NOT NULL DEFAULT 'ACTIVE'
                                 CHECK (status IN ('ACTIVE', 'RESTRICTED', 'SUSPENDED', 'CLOSED', 'PSEUDONYMISED')),
  date_of_birth      date,
  created_at         timestamptz NOT NULL DEFAULT now(),
  updated_at         timestamptz NOT NULL DEFAULT now(),
  version            int         NOT NULL DEFAULT 0
);

CREATE TABLE identity.user_roles (
  user_id    uuid        NOT NULL REFERENCES identity.users (id),
  role       text        NOT NULL CHECK (role IN ('PASSENGER', 'DRIVER')),
  granted_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (user_id, role)
);

-- One row per code sent. The code itself is never stored: code_hash = HMAC-SHA256(pepper, id || code).
CREATE TABLE identity.otp_challenges (
  id          uuid        PRIMARY KEY,
  phone_e164  text        NOT NULL,
  purpose     text        NOT NULL CHECK (purpose IN ('LOGIN', 'CHANGE_PHONE', 'STEP_UP')),
  code_hash   text        NOT NULL,
  attempts    smallint    NOT NULL DEFAULT 0 CHECK (attempts >= 0),
  expires_at  timestamptz NOT NULL,
  consumed_at timestamptz,                                                     -- set on success or when attempts run out
  device_id   text,
  ip          inet,
  created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX otp_challenges_phone_created_idx ON identity.otp_challenges (phone_e164, created_at DESC);
CREATE INDEX otp_challenges_created_idx ON identity.otp_challenges (created_at);  -- retention purge (30 days)

-- Rotating refresh tokens. Presenting a rotated or revoked token revokes the whole family (reuse detection).
CREATE TABLE identity.refresh_tokens (
  id          uuid        PRIMARY KEY,
  user_id     uuid        NOT NULL REFERENCES identity.users (id),
  family_id   uuid        NOT NULL,
  token_hash  text        NOT NULL UNIQUE,                                     -- SHA-256 of the opaque token
  device_id   text        NOT NULL,
  expires_at  timestamptz NOT NULL,
  rotated_at  timestamptz,
  revoked_at  timestamptz,
  created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX refresh_tokens_family_idx ON identity.refresh_tokens (family_id);
CREATE INDEX refresh_tokens_user_device_idx ON identity.refresh_tokens (user_id, device_id) WHERE revoked_at IS NULL;

CREATE TABLE identity.user_devices (
  id           uuid        PRIMARY KEY,
  user_id      uuid        NOT NULL REFERENCES identity.users (id),
  device_id    text        NOT NULL,
  platform     text        NOT NULL CHECK (platform IN ('ANDROID', 'IOS', 'WEB')),
  push_token   text,
  app_version  text,
  last_seen_at timestamptz,
  UNIQUE (user_id, device_id)
);

CREATE TABLE identity.consents (
  id               uuid        PRIMARY KEY,
  user_id          uuid        NOT NULL REFERENCES identity.users (id),
  consent_type     text        NOT NULL
                               CHECK (consent_type IN ('TERMS', 'PRIVACY', 'MARKETING', 'TRUSTED_CONTACT_SHARING', 'ANALYTICS')),
  document_version text        NOT NULL,
  granted_at       timestamptz NOT NULL,
  withdrawn_at     timestamptz
);
CREATE INDEX consents_user_type_idx ON identity.consents (user_id, consent_type, granted_at DESC);

-- Staff are separate from riders and drivers.
CREATE TABLE identity.staff_users (
  id              uuid        PRIMARY KEY,
  email           citext      NOT NULL UNIQUE,
  full_name       text        NOT NULL,
  password_hash   text        NOT NULL,
  totp_secret_enc bytea,                                                       -- NULL until MFA enrolment is completed
  status          text        NOT NULL CHECK (status IN ('ACTIVE', 'DISABLED')),
  created_at      timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE identity.staff_role_assignments (
  staff_id   uuid NOT NULL REFERENCES identity.staff_users (id),
  role       text NOT NULL CHECK (role IN ('PLATFORM_ADMIN', 'OPERATIONS_MANAGER', 'VERIFICATION_OFFICER', 'FINANCE_OFFICER',
                                           'FINANCE_APPROVER', 'SUPPORT_AGENT', 'SAFETY_OFFICER', 'ANALYST')),
  scope_type text NOT NULL DEFAULT 'GLOBAL' CHECK (scope_type IN ('GLOBAL', 'COMMUNITY')),
  scope_id   uuid,
  CHECK ((scope_type = 'GLOBAL') = (scope_id IS NULL))
);
-- A primary key cannot contain the NULL scope_id of GLOBAL assignments, so uniqueness is a NULLS NOT DISTINCT index.
CREATE UNIQUE INDEX staff_role_assignments_uq ON identity.staff_role_assignments (staff_id, role, scope_type, scope_id)
  NULLS NOT DISTINCT;
