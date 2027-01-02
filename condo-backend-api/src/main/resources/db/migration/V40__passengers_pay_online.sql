-- Passengers pay online for their seat (payments §6.1, §6.9; D-35). The seat is held while they pay.

-- The person chooses telebirr, CBE Birr or another method on the provider's page, so we do not know it before.
ALTER TABLE payment.payment_intents DROP COLUMN method;

-- What a payment is for when that is one thing: a booking
ALTER TABLE payment.payment_intents ADD COLUMN subject_id uuid;
ALTER TABLE payment.payment_intents DROP CONSTRAINT payment_intents_purpose_check;
ALTER TABLE payment.payment_intents ADD CONSTRAINT payment_intents_purpose_check
  CHECK (purpose IN ('BOOKING', 'DRIVER_DEPOSIT', 'DRIVER_SETTLEMENT'));
ALTER TABLE payment.payment_intents ADD CONSTRAINT payment_intents_subject_check
  CHECK ((purpose = 'BOOKING') = (subject_id IS NOT NULL));

-- ★ One payment at a time for each booking, and for each purpose of a driver: trying again leads to the same one
DROP INDEX payment.payment_intents_live_key;
CREATE UNIQUE INDEX payment_intents_live_key ON payment.payment_intents (payer_user_id, purpose, subject_id)
  NULLS NOT DISTINCT WHERE status IN ('CREATED', 'PENDING');
CREATE INDEX payment_intents_subject_idx ON payment.payment_intents (subject_id) WHERE subject_id IS NOT NULL;

-- Money that goes back to the person who paid it. Nobody has an adapter that can do it yet, so finance sends it.
CREATE TABLE payment.refunds (
  id                uuid        NOT NULL,
  payment_intent_id uuid        NOT NULL,
  amount_minor      bigint      NOT NULL,
  currency          char(3)     NOT NULL DEFAULT 'ETB',
  reason            text        NOT NULL,
  status            text        NOT NULL,
  created_at        timestamptz NOT NULL,
  completed_at      timestamptz,
  CONSTRAINT refunds_pkey PRIMARY KEY (id),
  CONSTRAINT refunds_intent_fkey FOREIGN KEY (payment_intent_id) REFERENCES payment.payment_intents (id),
  CONSTRAINT refunds_reason_key UNIQUE (payment_intent_id, reason),                          -- ★ owed once
  CONSTRAINT refunds_amount_check CHECK (amount_minor > 0),
  CONSTRAINT refunds_reason_check CHECK (reason IN ('PAID_TOO_LATE', 'PAID_TWICE', 'PASSENGER_CANCELLED',
    'RIDE_CANCELLED', 'LATE_FEE_RETURNED')),
  CONSTRAINT refunds_status_check CHECK (status IN ('MANUAL_PENDING', 'SUCCEEDED')),
  CONSTRAINT refunds_completed_check CHECK ((status = 'SUCCEEDED') = (completed_at IS NOT NULL))
);
CREATE INDEX refunds_waiting_idx ON payment.refunds (created_at) WHERE status = 'MANUAL_PENDING';

-- Which payment paid the booking, and how much of it goes back. What is left is held for the booking until the ride ends.
ALTER TABLE booking.bookings ADD COLUMN payment_id uuid;
ALTER TABLE booking.bookings ADD COLUMN refunded_minor bigint NOT NULL DEFAULT 0;
ALTER TABLE booking.bookings ADD CONSTRAINT bookings_paid_check
  CHECK ((payment_status IN ('PAID', 'PARTIALLY_REFUNDED', 'REFUNDED')) = (payment_id IS NOT NULL));
ALTER TABLE booking.bookings ADD CONSTRAINT bookings_refunded_check CHECK (CASE payment_status
  WHEN 'PARTIALLY_REFUNDED' THEN refunded_minor > 0 AND refunded_minor < passenger_payable_minor
  WHEN 'REFUNDED' THEN refunded_minor = passenger_payable_minor
  ELSE refunded_minor = 0 END);

-- Every ride can be paid online while the platform takes online payments; no driver refuses it. Cash is the driver's choice.
UPDATE ride.rides SET digital_allowed = true;
UPDATE ride.recurring_schedules SET digital_allowed = true;

UPDATE admin.feature_flags SET description = 'Online payments, for passengers and drivers, through the provider that the server is set to.'
  WHERE key = 'digital_payments';
