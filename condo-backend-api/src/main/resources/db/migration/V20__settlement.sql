-- What a completed ride means in money, and what drivers owe for cash rides (database design §13, payments §6.3, §8).

-- One row per completed ride: what the driver is shown. Digital fares, waivers and taxes stay 0 for now (M6, M7).
CREATE TABLE settlement.ride_earnings (
  ride_id                  uuid        NOT NULL,
  driver_id                uuid        NOT NULL,
  completed_at             timestamptz NOT NULL,
  riders                   int         NOT NULL,             -- travellers who were carried, one per seat
  seats_offered            int         NOT NULL,
  digital_fares_minor      bigint      NOT NULL,
  cash_fares_minor         bigint      NOT NULL,             -- collected cash only
  commission_digital_minor bigint      NOT NULL,
  commission_cash_minor    bigint      NOT NULL,
  waived_minor             bigint      NOT NULL DEFAULT 0,
  tax_minor                bigint      NOT NULL DEFAULT 0,
  net_to_earnings_minor    bigint      NOT NULL,             -- credited to account 2310; cash is already with the driver
  journal_ids              uuid[]      NOT NULL,
  computed_at              timestamptz NOT NULL,
  CONSTRAINT ride_earnings_pkey PRIMARY KEY (ride_id),                                       -- ★ settled at most once
  CONSTRAINT ride_earnings_ride_fkey FOREIGN KEY (ride_id) REFERENCES ride.rides (id),
  CONSTRAINT ride_earnings_driver_fkey FOREIGN KEY (driver_id) REFERENCES driver.driver_profiles (user_id),
  CONSTRAINT ride_earnings_amounts_check CHECK (digital_fares_minor >= 0 AND cash_fares_minor >= 0
    AND commission_digital_minor >= 0 AND commission_cash_minor >= 0 AND waived_minor >= 0 AND tax_minor >= 0),
  CONSTRAINT ride_earnings_seats_check CHECK (riders >= 0 AND seats_offered > 0)
);
CREATE INDEX ride_earnings_driver_idx ON settlement.ride_earnings (driver_id, completed_at);

CREATE TABLE settlement.commission_liabilities (
  id                uuid        NOT NULL,
  driver_id         uuid        NOT NULL,
  ride_id           uuid        NOT NULL,
  commission_minor  bigint      NOT NULL,
  tax_minor         bigint      NOT NULL DEFAULT 0,
  amount_minor      bigint      NOT NULL,
  outstanding_minor bigint      NOT NULL,
  reduced_minor     bigint      NOT NULL DEFAULT 0,          -- what a reversal or write-off took off the outstanding part
  status            text        NOT NULL,
  journal_id        uuid        NOT NULL,
  closing_journal_id uuid,                                   -- of the reversal or write-off
  created_at        timestamptz NOT NULL DEFAULT now(),
  settled_at        timestamptz,                             -- when it was closed, in whatever way
  CONSTRAINT commission_liabilities_pkey PRIMARY KEY (id),
  CONSTRAINT commission_liabilities_ride_key UNIQUE (ride_id),                               -- ★ one liability per ride
  CONSTRAINT commission_liabilities_driver_fkey FOREIGN KEY (driver_id) REFERENCES driver.driver_profiles (user_id),
  CONSTRAINT commission_liabilities_ride_fkey FOREIGN KEY (ride_id) REFERENCES ride.rides (id),
  CONSTRAINT commission_liabilities_amount_check CHECK (amount_minor > 0 AND amount_minor = commission_minor + tax_minor),
  CONSTRAINT commission_liabilities_outstanding_check CHECK (outstanding_minor >= 0 AND reduced_minor >= 0
    AND outstanding_minor + reduced_minor <= amount_minor),
  CONSTRAINT commission_liabilities_status_check CHECK (status IN ('OPEN', 'PARTIALLY_SETTLED', 'SETTLED', 'REVERSED',
    'WRITTEN_OFF')),
  CONSTRAINT commission_liabilities_open_check CHECK ((status IN ('OPEN', 'PARTIALLY_SETTLED')) = (outstanding_minor > 0)),
  CONSTRAINT commission_liabilities_closed_check CHECK ((outstanding_minor = 0) = (settled_at IS NOT NULL)),
  CONSTRAINT commission_liabilities_reduced_check CHECK ((status IN ('REVERSED', 'WRITTEN_OFF'))
    = (closing_journal_id IS NOT NULL) AND (status IN ('REVERSED', 'WRITTEN_OFF') OR reduced_minor = 0))
);
CREATE INDEX liabilities_fifo_idx ON settlement.commission_liabilities (driver_id, created_at, id)
  WHERE status IN ('OPEN', 'PARTIALLY_SETTLED');
CREATE INDEX liabilities_driver_idx ON settlement.commission_liabilities (driver_id, created_at, id);

CREATE TABLE settlement.settlement_allocations (
  id           uuid        NOT NULL,
  liability_id uuid        NOT NULL,
  source_type  text        NOT NULL,
  source_ref   uuid        NOT NULL,                         -- PREPAID_BALANCE: the journal; ADJUSTMENT: the approval
  amount_minor bigint      NOT NULL,
  journal_id   uuid        NOT NULL,
  created_at   timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT settlement_allocations_pkey PRIMARY KEY (id),
  -- ★ never the same source twice
  CONSTRAINT settlement_allocations_source_key UNIQUE (liability_id, source_type, source_ref),
  CONSTRAINT settlement_allocations_liability_fkey FOREIGN KEY (liability_id)
    REFERENCES settlement.commission_liabilities (id),
  CONSTRAINT settlement_allocations_source_check CHECK (source_type IN ('PREPAID_BALANCE', 'DIRECT_PAYMENT',
    'DIGITAL_PROCEEDS', 'EARNINGS_BALANCE', 'PROMO_OFFSET', 'ADJUSTMENT')),
  CONSTRAINT settlement_allocations_amount_check CHECK (amount_minor > 0)
);

-- The row every cash booking of the driver locks, created when it is first needed
CREATE TABLE settlement.driver_cash_positions (
  driver_id                  uuid        NOT NULL,
  unsettled_rides_count      int         NOT NULL DEFAULT 0,
  outstanding_minor          bigint      NOT NULL DEFAULT 0,
  max_rides_threshold        int         NOT NULL,           -- the limits in force, copied at every change
  max_amount_threshold_minor bigint      NOT NULL,
  cash_eligible              boolean     NOT NULL,           -- at updated_at; an override ends by itself
  restriction_reason         text,
  override_until             timestamptz,
  override_by                uuid,
  updated_at                 timestamptz NOT NULL DEFAULT now(),
  version                    int         NOT NULL DEFAULT 0,
  CONSTRAINT driver_cash_positions_pkey PRIMARY KEY (driver_id),
  CONSTRAINT driver_cash_positions_driver_fkey FOREIGN KEY (driver_id) REFERENCES driver.driver_profiles (user_id),
  CONSTRAINT driver_cash_positions_counts_check CHECK (unsettled_rides_count >= 0 AND outstanding_minor >= 0),
  CONSTRAINT driver_cash_positions_reason_check CHECK (restriction_reason IN ('MAX_RIDES', 'MAX_AMOUNT', 'BOTH')),
  CONSTRAINT driver_cash_positions_eligible_check CHECK (cash_eligible = (restriction_reason IS NULL)),
  CONSTRAINT driver_cash_positions_override_check CHECK ((override_until IS NULL) = (override_by IS NULL))
);
CREATE INDEX driver_cash_positions_override_idx ON settlement.driver_cash_positions (override_until)
  WHERE override_until IS NOT NULL;

CREATE TABLE settlement.driver_cash_eligibility_history (
  id                    uuid        NOT NULL,
  driver_id             uuid        NOT NULL,
  cash_eligible         boolean     NOT NULL,
  unsettled_rides_count int         NOT NULL,
  outstanding_minor     bigint      NOT NULL,
  thresholds            jsonb       NOT NULL,                -- {maxRides, maxAmountMinor, overrideUntil?}
  reason                text        NOT NULL,                -- what caused it
  note                  text,                                -- the words of the approved request
  approval_id           uuid,
  actor_type            text        NOT NULL,
  actor_id              uuid,
  at                    timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT driver_cash_eligibility_history_pkey PRIMARY KEY (id),
  CONSTRAINT driver_cash_eligibility_history_driver_fkey FOREIGN KEY (driver_id)
    REFERENCES driver.driver_profiles (user_id),
  CONSTRAINT driver_cash_eligibility_history_reason_check CHECK (reason IN ('RIDE_COMPLETED', 'PAYMENT_RECEIVED',
    'COMMISSION_REVERSED', 'COMMISSION_WRITTEN_OFF', 'OVERRIDE_SET', 'OVERRIDE_REMOVED', 'OVERRIDE_ENDED',
    'LIMITS_CHANGED', 'REPAIRED')),
  CONSTRAINT driver_cash_eligibility_history_actor_type_check CHECK (actor_type IN ('DRIVER', 'STAFF', 'SYSTEM')),
  CONSTRAINT driver_cash_eligibility_history_actor_check CHECK ((actor_type = 'SYSTEM') = (actor_id IS NULL))
);
CREATE INDEX driver_cash_eligibility_history_driver_idx
  ON settlement.driver_cash_eligibility_history (driver_id, at DESC, id DESC);

-- The latest row counts. Without a general one the configuration applies (condoride.settlement.default-limits).
CREATE TABLE settlement.cash_limits (
  id               uuid        NOT NULL,
  driver_id        uuid,                                     -- NULL: everybody without limits of their own
  max_rides        int,                                      -- both NULL: the driver is back on the general limits
  max_amount_minor bigint,
  approval_id      uuid        NOT NULL,
  created_by       uuid        NOT NULL,                     -- who asked for it; the approval says who agreed
  created_at       timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT cash_limits_pkey PRIMARY KEY (id),
  CONSTRAINT cash_limits_approval_key UNIQUE (approval_id),
  CONSTRAINT cash_limits_driver_fkey FOREIGN KEY (driver_id) REFERENCES driver.driver_profiles (user_id),
  CONSTRAINT cash_limits_values_check CHECK ((max_rides IS NULL) = (max_amount_minor IS NULL)
    AND (driver_id IS NOT NULL OR max_rides IS NOT NULL)),
  CONSTRAINT cash_limits_positive_check CHECK (max_rides > 0 AND max_amount_minor > 0)
);
CREATE INDEX cash_limits_latest_idx ON settlement.cash_limits (driver_id, created_at DESC, id DESC);

-- ★ An approved decision is carried out once, however often it is asked for
CREATE TABLE settlement.executed_decisions (
  approval_id uuid        NOT NULL,
  action      text        NOT NULL,
  target_id   uuid,                                          -- driver or liability; NULL: everybody
  executed_at timestamptz NOT NULL,
  CONSTRAINT executed_decisions_pkey PRIMARY KEY (approval_id)
);

CREATE TABLE settlement.check_runs (
  id          uuid        NOT NULL,
  started_at  timestamptz NOT NULL,
  finished_at timestamptz NOT NULL,
  ok          boolean     NOT NULL,
  findings    jsonb       NOT NULL,                          -- [{check, count, repaired}]
  CONSTRAINT check_runs_pkey PRIMARY KEY (id)
);
CREATE INDEX check_runs_latest_idx ON settlement.check_runs (finished_at DESC);

-- Rides that ended before this migration were never settled, and the nightly check must not look for them.
CREATE TABLE settlement.settled_since (
  only_row boolean     NOT NULL DEFAULT true,
  at       timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT settled_since_pkey PRIMARY KEY (only_row),
  CONSTRAINT settled_since_only_row_check CHECK (only_row)
);
INSERT INTO settlement.settled_since DEFAULT VALUES;

CREATE FUNCTION settlement.refuse_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION '%.% is append-only: % refused', TG_TABLE_SCHEMA, TG_TABLE_NAME, TG_OP
    USING ERRCODE = 'restrict_violation';
END $$;

CREATE TRIGGER settlement_allocations_immutable BEFORE UPDATE OR DELETE OR TRUNCATE ON settlement.settlement_allocations
  FOR EACH STATEMENT EXECUTE FUNCTION settlement.refuse_change();
CREATE TRIGGER cash_limits_immutable BEFORE UPDATE OR DELETE OR TRUNCATE ON settlement.cash_limits
  FOR EACH STATEMENT EXECUTE FUNCTION settlement.refuse_change();
CREATE TRIGGER driver_cash_eligibility_history_immutable BEFORE UPDATE OR DELETE OR TRUNCATE
  ON settlement.driver_cash_eligibility_history FOR EACH STATEMENT EXECUTE FUNCTION settlement.refuse_change();
