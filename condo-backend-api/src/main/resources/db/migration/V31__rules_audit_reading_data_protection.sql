-- Rules that staff change in the console, reading the audit log, and the data-protection records
-- (product requirements §22 items 15 and 16, technical design §22, REG-08).

-- One row per change; the newest version of a key counts. Without a row the usual values of application.yaml count.
-- The values are whole numbers by name. Append only: what counted when can always be looked up.
CREATE TABLE admin.policy_settings (
  id          uuid        NOT NULL,
  key         text        NOT NULL,
  version     int         NOT NULL,
  value       jsonb       NOT NULL,
  reason      text        NOT NULL,
  created_by  uuid        NOT NULL,
  created_at  timestamptz NOT NULL,
  CONSTRAINT policy_settings_pkey PRIMARY KEY (id),
  CONSTRAINT policy_settings_version_key UNIQUE (key, version),          -- two people changing at once: the second is refused
  CONSTRAINT policy_settings_staff_fkey FOREIGN KEY (created_by) REFERENCES identity.staff_users (id),
  CONSTRAINT policy_settings_key_check CHECK (key ~ '^[a-z][a-z_]*$'),
  CONSTRAINT policy_settings_version_check CHECK (version > 0),
  CONSTRAINT policy_settings_value_check CHECK (jsonb_typeof(value) = 'object'),
  CONSTRAINT policy_settings_reason_check CHECK (btrim(reason) <> '')
);

CREATE FUNCTION admin.refuse_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION '%.% is append-only: % refused', TG_TABLE_SCHEMA, TG_TABLE_NAME, TG_OP
    USING ERRCODE = 'restrict_violation';
END;
$$;
CREATE TRIGGER policy_settings_immutable BEFORE UPDATE OR DELETE OR TRUNCATE ON admin.policy_settings
  FOR EACH STATEMENT EXECUTE FUNCTION admin.refuse_change();

-- Joining rides on their way is now the rule 'joining'. Nothing ever read this flag.
DELETE FROM admin.feature_flags WHERE key = 'en_route_booking';

-- The audit log is read newest first, also without a filter.
CREATE INDEX audit_logs_at_idx ON admin.audit_logs (at DESC, id DESC);

-- What people asked about their personal data (Proclamation 1321/2024, Arts. 24–32). It names a support case, never a
-- phone number or an ID number, so that the log does not become another place with personal data.
CREATE TABLE admin.data_requests (
  id           uuid        NOT NULL,
  kind         text        NOT NULL,
  received_on  date        NOT NULL,                     -- a day in Addis Ababa
  due_on       date        NOT NULL,
  case_code    text,                                     -- safety.support_cases.code, when it came that way
  summary      text        NOT NULL,
  status       text        NOT NULL,
  outcome      text,                                     -- what was done, or why not
  created_by   uuid        NOT NULL,
  created_at   timestamptz NOT NULL,
  closed_by    uuid,
  closed_at    timestamptz,
  CONSTRAINT data_requests_pkey PRIMARY KEY (id),
  CONSTRAINT data_requests_created_by_fkey FOREIGN KEY (created_by) REFERENCES identity.staff_users (id),
  CONSTRAINT data_requests_closed_by_fkey FOREIGN KEY (closed_by) REFERENCES identity.staff_users (id),
  CONSTRAINT data_requests_kind_check CHECK (kind IN ('COPY', 'CORRECTION', 'DELETION', 'OBJECTION', 'OTHER')),
  CONSTRAINT data_requests_due_check CHECK (due_on >= received_on),
  CONSTRAINT data_requests_summary_check CHECK (btrim(summary) <> ''),
  CONSTRAINT data_requests_status_check CHECK (status IN ('OPEN', 'DONE', 'REFUSED')),
  CONSTRAINT data_requests_closed_check CHECK ((status = 'OPEN') = (closed_at IS NULL)
    AND (status = 'OPEN') = (closed_by IS NULL) AND (status = 'OPEN') = (outcome IS NULL))
);
CREATE INDEX data_requests_open_idx ON admin.data_requests (received_on, id) WHERE status = 'OPEN';
CREATE INDEX data_requests_closed_idx ON admin.data_requests (received_on DESC, id DESC) WHERE status <> 'OPEN';

-- Register of personal data breaches (Arts. 43–44: the authority and the people within 72 hours).
CREATE TABLE admin.data_breaches (
  id                  uuid        NOT NULL,
  known_since         timestamptz NOT NULL,
  what_happened       text        NOT NULL,
  affected            text        NOT NULL,              -- which data, and of how many people
  measures            text,
  authority_told_at   timestamptz,
  authority_not_told  text,                              -- why not
  people_told_at      timestamptz,
  people_not_told     text,
  created_by          uuid        NOT NULL,
  created_at          timestamptz NOT NULL,
  closed_by           uuid,
  closed_at           timestamptz,
  version             int         NOT NULL DEFAULT 0,
  CONSTRAINT data_breaches_pkey PRIMARY KEY (id),
  CONSTRAINT data_breaches_created_by_fkey FOREIGN KEY (created_by) REFERENCES identity.staff_users (id),
  CONSTRAINT data_breaches_closed_by_fkey FOREIGN KEY (closed_by) REFERENCES identity.staff_users (id),
  CONSTRAINT data_breaches_words_check CHECK (btrim(what_happened) <> '' AND btrim(affected) <> ''),
  CONSTRAINT data_breaches_told_check CHECK ((authority_told_at IS NULL OR authority_not_told IS NULL)
    AND (people_told_at IS NULL OR people_not_told IS NULL)),
  -- Closed only when it is on record what was done, and who was told or why not.
  CONSTRAINT data_breaches_closed_check CHECK ((closed_at IS NULL) = (closed_by IS NULL)
    AND (closed_at IS NULL OR (measures IS NOT NULL AND coalesce(authority_told_at::text, authority_not_told) IS NOT NULL
      AND coalesce(people_told_at::text, people_not_told) IS NOT NULL)))
);
CREATE INDEX data_breaches_known_idx ON admin.data_breaches (known_since DESC, id DESC);
