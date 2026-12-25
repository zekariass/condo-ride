-- Append-only audit trail of staff actions and sensitive reads (technical design §20, §22).
-- Partitioned by month on `at`; rows that fall outside a monthly partition land in the default one.
CREATE TABLE admin.audit_logs (
  id             bigint      GENERATED ALWAYS AS IDENTITY,
  actor_type     text        NOT NULL CHECK (actor_type IN ('STAFF', 'USER', 'SYSTEM')),
  actor_id       uuid,
  actor_role     text,
  action         text        NOT NULL,                 -- e.g. GEO_ROUTE_CREATED, STAFF_MFA_ENROLLED
  target_type    text,
  target_id      text,
  before         jsonb,
  after          jsonb,
  reason         text,
  ip             inet,
  correlation_id text,
  at             timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (id, at),
  CHECK ((actor_type = 'SYSTEM') = (actor_id IS NULL))
) PARTITION BY RANGE (at);

CREATE TABLE admin.audit_logs_default PARTITION OF admin.audit_logs DEFAULT;

CREATE INDEX audit_logs_target_idx ON admin.audit_logs (target_type, target_id, at DESC);
CREATE INDEX audit_logs_actor_idx ON admin.audit_logs (actor_id, at DESC);
