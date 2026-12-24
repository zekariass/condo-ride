-- Platform tables shared by all modules (database design §15, technical design §11.1).

-- Transactional outbox: Spring Modulith's JDBC event publication registry (schema v2 for PostgreSQL).
-- An event is stored in the same transaction as the state change and re-submitted until its listener completes.
CREATE TABLE platform.event_publication (
  id                     uuid        NOT NULL PRIMARY KEY,
  listener_id            text        NOT NULL,
  event_type             text        NOT NULL,
  serialized_event       text        NOT NULL,
  publication_date       timestamptz NOT NULL,
  completion_date        timestamptz,
  status                 text,
  completion_attempts    int,
  last_resubmission_date timestamptz
);
CREATE INDEX event_publication_serialized_event_hash_idx ON platform.event_publication USING hash (serialized_event);
CREATE INDEX event_publication_by_completion_date_idx ON platform.event_publication (completion_date);

-- Idempotent consumers: a consumer records each event id it has handled.
CREATE TABLE platform.processed_events (
  consumer     text        NOT NULL,
  event_id     uuid        NOT NULL,
  processed_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (consumer, event_id)                                             -- ★ exactly-once handling
);

-- Idempotency-Key store for (I) endpoints (API specification §1.4).
-- response_status IS NULL while the first request is still being processed.
CREATE TABLE platform.idempotency_records (
  scope           text        NOT NULL,                                        -- caller + method + path pattern
  key             text        NOT NULL,
  request_hash    text        NOT NULL,
  response_status int,
  response_body   text,
  content_type    text,
  created_at      timestamptz NOT NULL DEFAULT now(),
  expires_at      timestamptz NOT NULL,
  PRIMARY KEY (scope, key)                                                     -- ★
);
CREATE INDEX idempotency_records_expires_at_idx ON platform.idempotency_records (expires_at);
