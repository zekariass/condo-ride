-- Online payments (database design §11, payments §5). Drivers only for now: prepaid deposits and commission.
-- Bookings, refunds, payouts and the import of settlement reports follow with the adapters of the providers.

CREATE TABLE payment.payment_intents (
  id                    uuid        NOT NULL,
  reference             text        NOT NULL,                -- ours, known to the provider (tx_ref, nonce)
  purpose               text        NOT NULL,
  payer_user_id         uuid        NOT NULL,
  amount_minor          bigint      NOT NULL,
  currency              char(3)     NOT NULL DEFAULT 'ETB',
  provider              text        NOT NULL,
  method                text        NOT NULL,
  status                text        NOT NULL,
  provider_reference    text,
  checkout_url          text,
  verified_amount_minor bigint,                              -- what the provider says was paid
  verified_currency     text,
  provider_fee_minor    bigint,
  verification_source   text,
  expires_at            timestamptz NOT NULL,                -- until when the payer is asked to pay
  verified_at           timestamptz,
  checked_at            timestamptz NOT NULL,
  next_check_at         timestamptz,                         -- NULL: the provider is not asked any more
  notified              boolean     NOT NULL DEFAULT false,  -- a webhook came since the last check
  created_at            timestamptz NOT NULL,
  CONSTRAINT payment_intents_pkey PRIMARY KEY (id),
  CONSTRAINT payment_intents_reference_key UNIQUE (reference),
  CONSTRAINT payment_intents_payer_fkey FOREIGN KEY (payer_user_id) REFERENCES identity.users (id),
  CONSTRAINT payment_intents_purpose_check CHECK (purpose IN ('DRIVER_DEPOSIT', 'DRIVER_SETTLEMENT')),
  CONSTRAINT payment_intents_provider_check CHECK (provider IN ('CHAPA', 'ARIFPAY')),
  CONSTRAINT payment_intents_method_check CHECK (method IN ('TELEBIRR', 'CBE_BIRR')),
  CONSTRAINT payment_intents_status_check CHECK (status IN ('CREATED', 'PENDING', 'SUCCEEDED', 'FAILED', 'EXPIRED',
    'CANCELLED', 'UNDER_REVIEW')),
  CONSTRAINT payment_intents_source_check CHECK (verification_source IN ('WEBHOOK', 'POLL', 'RECONCILIATION', 'MANUAL')),
  CONSTRAINT payment_intents_amount_check CHECK (amount_minor > 0),
  CONSTRAINT payment_intents_pending_check CHECK (status <> 'PENDING' OR checkout_url IS NOT NULL),
  -- ★ Nothing counts as paid unless the provider confirmed exactly this amount
  CONSTRAINT payment_intents_succeeded_check CHECK (status <> 'SUCCEEDED' OR (verified_amount_minor IS NOT NULL
    AND verified_amount_minor = amount_minor AND verified_currency IS NOT NULL AND verified_currency = currency
    AND provider_fee_minor IS NOT NULL AND provider_fee_minor BETWEEN 0 AND amount_minor
    AND verified_at IS NOT NULL AND verification_source IS NOT NULL)),
  CONSTRAINT payment_intents_ended_check CHECK (status NOT IN ('SUCCEEDED', 'UNDER_REVIEW') OR next_check_at IS NULL)
);
-- ★ One payment at a time for each purpose: trying again leads to the same one
CREATE UNIQUE INDEX payment_intents_live_key ON payment.payment_intents (payer_user_id, purpose)
  WHERE status IN ('CREATED', 'PENDING');
CREATE INDEX payment_intents_due_idx ON payment.payment_intents (next_check_at) WHERE next_check_at IS NOT NULL;
CREATE INDEX payment_intents_payer_idx ON payment.payment_intents (payer_user_id, created_at DESC);

-- What a payment is for, when the payer chose it
CREATE TABLE payment.payment_intent_targets (
  payment_intent_id uuid NOT NULL,
  target_type       text NOT NULL,
  target_id         uuid NOT NULL,
  CONSTRAINT payment_intent_targets_pkey PRIMARY KEY (payment_intent_id, target_type, target_id),
  CONSTRAINT payment_intent_targets_intent_fkey FOREIGN KEY (payment_intent_id) REFERENCES payment.payment_intents (id),
  CONSTRAINT payment_intent_targets_type_check CHECK (target_type IN ('COMMISSION_LIABILITY'))
);

-- What providers told us. Only the fields that are needed: the body can hold names and phone numbers, and what counts
-- is what the provider answers when it is asked.
CREATE TABLE payment.provider_events (
  id            uuid        NOT NULL,
  provider      text        NOT NULL,
  dedupe_key    text        NOT NULL,                        -- SHA-256 of the body: a repeat is the same event
  event_type    text,
  reference     text        NOT NULL,
  status        text,
  authenticated boolean     NOT NULL,
  known         boolean     NOT NULL,                        -- there is a payment with this reference
  received_at   timestamptz NOT NULL,
  CONSTRAINT provider_events_pkey PRIMARY KEY (id),
  CONSTRAINT provider_events_dedupe_key UNIQUE (provider, dedupe_key),                       -- ★
  CONSTRAINT provider_events_provider_check CHECK (provider IN ('CHAPA', 'ARIFPAY'))
);
CREATE INDEX provider_events_reference_idx ON payment.provider_events (provider, reference);

-- Money that somebody has to look into
CREATE TABLE payment.reconciliation_exceptions (
  id                uuid        NOT NULL,
  exception_type    text        NOT NULL,
  provider          text        NOT NULL,
  reference         text        NOT NULL,
  payment_intent_id uuid,
  status            text        NOT NULL DEFAULT 'OPEN',
  resolution_note   text,
  created_at        timestamptz NOT NULL,
  resolved_at       timestamptz,
  CONSTRAINT reconciliation_exceptions_pkey PRIMARY KEY (id),
  CONSTRAINT reconciliation_exceptions_key UNIQUE (exception_type, provider, reference),     -- ★ told once
  CONSTRAINT reconciliation_exceptions_intent_fkey FOREIGN KEY (payment_intent_id) REFERENCES payment.payment_intents (id),
  CONSTRAINT reconciliation_exceptions_type_check CHECK (exception_type IN ('AMOUNT_MISMATCH', 'UNKNOWN_REFERENCE')),
  CONSTRAINT reconciliation_exceptions_provider_check CHECK (provider IN ('CHAPA', 'ARIFPAY')),
  CONSTRAINT reconciliation_exceptions_status_check CHECK (status IN ('OPEN', 'INVESTIGATING', 'RESOLVED', 'WRITTEN_OFF')),
  CONSTRAINT reconciliation_exceptions_resolved_check CHECK ((status IN ('RESOLVED', 'WRITTEN_OFF'))
    = (resolved_at IS NOT NULL) AND (resolved_at IS NULL) = (resolution_note IS NULL))
);
CREATE INDEX reconciliation_exceptions_open_idx ON payment.reconciliation_exceptions (created_at)
  WHERE status IN ('OPEN', 'INVESTIGATING');
