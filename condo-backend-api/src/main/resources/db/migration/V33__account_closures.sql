-- Closing an account and deleting what it says about the person (technical design §20.3, database design §3, §18).

-- ★ A phone number belongs to a living account. Deleting takes it away, and with it the way back to a person: bookings,
-- rides and the ledger keep the id only. The same number can then sign up anew.
ALTER TABLE identity.users ALTER COLUMN phone_e164 DROP NOT NULL;
ALTER TABLE identity.users
  ADD CONSTRAINT users_erased_check CHECK (CASE WHEN status = 'PSEUDONYMISED'
    THEN num_nonnulls(phone_e164, phone_verified_at, first_name, last_name, date_of_birth) = 0
    ELSE phone_e164 IS NOT NULL END);

-- One row each time somebody asks to have the account deleted.
CREATE TABLE identity.account_closures (
  id            uuid        NOT NULL,
  user_id       uuid        NOT NULL,
  status_before text        NOT NULL,                        -- what it is again when the person signs in before erase_after
  requested_at  timestamptz NOT NULL,
  erase_after   timestamptz NOT NULL,
  cancelled_at  timestamptz,
  erased_at     timestamptz,
  CONSTRAINT account_closures_pkey PRIMARY KEY (id),
  CONSTRAINT account_closures_user_fkey FOREIGN KEY (user_id) REFERENCES identity.users (id),
  CONSTRAINT account_closures_status_check CHECK (status_before IN ('ACTIVE', 'RESTRICTED')),
  CONSTRAINT account_closures_time_check CHECK (erase_after > requested_at),
  CONSTRAINT account_closures_end_check CHECK (cancelled_at IS NULL OR erased_at IS NULL)
);
CREATE UNIQUE INDEX account_closures_one_open_uq ON identity.account_closures (user_id)
  WHERE cancelled_at IS NULL AND erased_at IS NULL;
CREATE INDEX account_closures_due_idx ON identity.account_closures (erase_after)
  WHERE cancelled_at IS NULL AND erased_at IS NULL;
