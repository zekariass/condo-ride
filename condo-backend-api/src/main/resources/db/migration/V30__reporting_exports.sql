-- Files made for the Transport Bureau, the Ministry and the revenue office (database design §15, REG-01/02/13).
-- Only that they were made, for whom and why: the file itself is not kept. The hash shows whether a file that somebody
-- holds is the one that was made.
CREATE TABLE reporting.exports (
  id          uuid        NOT NULL,
  kind        text        NOT NULL,
  from_day    date        NOT NULL,                          -- days in Addis Ababa, both included
  to_day      date        NOT NULL,
  recipient   text        NOT NULL,
  reason      text        NOT NULL,
  lines       int         NOT NULL,                          -- without the heading
  size_bytes  bigint      NOT NULL,
  sha256      text        NOT NULL,
  made_by     uuid        NOT NULL,
  made_at     timestamptz NOT NULL,
  CONSTRAINT exports_pkey PRIMARY KEY (id),
  CONSTRAINT exports_staff_fkey FOREIGN KEY (made_by) REFERENCES identity.staff_users (id),
  CONSTRAINT exports_kind_check CHECK (kind IN ('TRIPS', 'VEHICLES', 'DRIVERS', 'POSITIONS', 'DRIVER_EARNINGS')),
  CONSTRAINT exports_days_check CHECK (to_day >= from_day),
  CONSTRAINT exports_words_check CHECK (btrim(recipient) <> '' AND btrim(reason) <> ''),
  CONSTRAINT exports_size_check CHECK (lines >= 0 AND size_bytes > 0),
  CONSTRAINT exports_sha256_check CHECK (sha256 ~ '^[0-9a-f]{64}$')
);
CREATE INDEX exports_made_idx ON reporting.exports (made_at DESC, id DESC);
