-- Messages to users: the inbox, what went to their phones, and what they turned off (database design §15).

-- The inbox: one row per user and event. The text is written when it is read or sent.
CREATE TABLE notification.messages (
  id         uuid        NOT NULL,
  user_id    uuid        NOT NULL,
  type       text        NOT NULL,
  category   text        NOT NULL,
  params     jsonb       NOT NULL,             -- times, amounts and place names for the text; never a phone number, a PIN or anything typed
  target     jsonb,                            -- what a tap opens
  dedupe_key text        NOT NULL,
  created_at timestamptz NOT NULL,
  read_at    timestamptz,
  CONSTRAINT messages_pkey PRIMARY KEY (id),
  CONSTRAINT messages_dedupe_key UNIQUE (dedupe_key),       -- ★ an event delivered twice is one message
  CONSTRAINT messages_user_fkey FOREIGN KEY (user_id) REFERENCES identity.users (id)
);
CREATE INDEX messages_user_idx ON notification.messages (user_id, created_at DESC, id DESC);
CREATE INDEX messages_unread_idx ON notification.messages (user_id) WHERE read_at IS NULL;

-- What went to a phone, and how often it was tried
CREATE TABLE notification.deliveries (
  id              uuid        NOT NULL,
  message_id      uuid        NOT NULL,
  channel         text        NOT NULL,
  device_id       text,                        -- PUSH only
  status          text        NOT NULL,
  attempts        smallint    NOT NULL DEFAULT 0,
  next_attempt_at timestamptz NOT NULL,        -- while somebody sends it: when another instance may take over
  expires_at      timestamptz NOT NULL,
  provider_ref    text,                        -- PUSH: the ticket, until its receipt has been read
  error_code      text,
  sms_segments    smallint,
  sent_at         timestamptz,
  created_at      timestamptz NOT NULL,
  CONSTRAINT deliveries_pkey PRIMARY KEY (id),
  CONSTRAINT deliveries_message_fkey FOREIGN KEY (message_id) REFERENCES notification.messages (id) ON DELETE CASCADE,
  CONSTRAINT deliveries_channel_check CHECK (channel IN ('PUSH', 'SMS')),
  CONSTRAINT deliveries_status_check CHECK (status IN ('PENDING', 'SENT', 'FAILED', 'EXPIRED'))
);
CREATE INDEX deliveries_due_idx ON notification.deliveries (next_attempt_at) WHERE status = 'PENDING';
CREATE INDEX deliveries_message_idx ON notification.deliveries (message_id);
-- Pushes whose receipt has not been read yet
CREATE INDEX deliveries_receipt_idx ON notification.deliveries (sent_at)
  WHERE status = 'SENT' AND channel = 'PUSH' AND provider_ref IS NOT NULL;

-- No row: the default of the category
CREATE TABLE notification.preferences (
  user_id  uuid    NOT NULL,
  category text    NOT NULL,
  enabled  boolean NOT NULL,
  CONSTRAINT preferences_pkey PRIMARY KEY (user_id, category),
  CONSTRAINT preferences_user_fkey FOREIGN KEY (user_id) REFERENCES identity.users (id)
);

-- ★ A push token belongs to one account and device. Nothing was sent to the stored ones so far: the last user keeps it.
UPDATE identity.user_devices d SET push_token = NULL
WHERE d.push_token = '' OR EXISTS (
  SELECT 1 FROM identity.user_devices other
  WHERE other.push_token = d.push_token
    AND (coalesce(other.last_seen_at, '-infinity'), other.id) > (coalesce(d.last_seen_at, '-infinity'), d.id));
CREATE UNIQUE INDEX user_devices_push_token_key ON identity.user_devices (push_token) WHERE push_token IS NOT NULL;
