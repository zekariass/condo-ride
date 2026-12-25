-- Double-entry ledger (database design §12, payments §7). Journals and postings are never changed: a mistake is
-- corrected by another journal. Wallet holds come with the wallets.

CREATE TABLE ledger.ledger_accounts (
  id             uuid        NOT NULL,
  code           text        NOT NULL,                       -- chart of accounts, e.g. '2310' (LedgerAccount in the code)
  account_type   text        NOT NULL,
  owner_type     text        NOT NULL,
  owner_id       uuid,                                       -- NULL for platform accounts
  currency       char(3)     NOT NULL DEFAULT 'ETB',
  normal_balance text        NOT NULL,
  allow_negative boolean     NOT NULL DEFAULT false,
  created_at     timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT ledger_accounts_pkey PRIMARY KEY (id),
  -- ★ one account per owner and purpose
  CONSTRAINT ledger_accounts_owner_key UNIQUE NULLS NOT DISTINCT (code, owner_type, owner_id, currency),
  -- Lets a posting prove that it is in the currency of its account
  CONSTRAINT ledger_accounts_currency_key UNIQUE (id, currency),
  CONSTRAINT ledger_accounts_type_check CHECK (account_type IN ('ASSET', 'LIABILITY', 'REVENUE', 'EXPENSE', 'EQUITY')),
  CONSTRAINT ledger_accounts_owner_type_check CHECK (owner_type IN ('PLATFORM', 'PASSENGER', 'DRIVER')),
  CONSTRAINT ledger_accounts_owner_check CHECK ((owner_type = 'PLATFORM') = (owner_id IS NULL)),
  CONSTRAINT ledger_accounts_normal_balance_check CHECK (normal_balance IN ('DEBIT', 'CREDIT'))
);
CREATE INDEX ledger_accounts_owner_idx ON ledger.ledger_accounts (owner_id, code) WHERE owner_id IS NOT NULL;

CREATE TABLE ledger.ledger_journals (
  id                  uuid        NOT NULL,
  journal_type        text        NOT NULL,                  -- CASH_COMMISSION, PREPAID_APPLIED, MANUAL_SETTLEMENT, …
  idempotency_key     text        NOT NULL,                  -- e.g. RIDE_COMPLETED:{rideId}:COMMISSION
  business_ref_type   text        NOT NULL,
  business_ref_id     uuid        NOT NULL,
  reverses_journal_id uuid,
  description         text,                                  -- no names or numbers of people
  occurred_at         timestamptz NOT NULL,                  -- of the business event
  posted_at           timestamptz NOT NULL DEFAULT now(),    -- always the default: the balance trigger relies on it
  actor_type          text        NOT NULL,
  actor_id            uuid,
  approval_id         uuid,
  correlation_id      text,
  CONSTRAINT ledger_journals_pkey PRIMARY KEY (id),
  CONSTRAINT ledger_journals_idempotency_key UNIQUE (idempotency_key),                       -- ★ posted at most once
  CONSTRAINT ledger_journals_reverses_fkey FOREIGN KEY (reverses_journal_id) REFERENCES ledger.ledger_journals (id),
  CONSTRAINT ledger_journals_actor_type_check CHECK (actor_type IN ('DRIVER', 'PASSENGER', 'STAFF', 'SYSTEM')),
  CONSTRAINT ledger_journals_actor_check CHECK ((actor_type = 'SYSTEM') = (actor_id IS NULL))
);
CREATE INDEX ledger_journals_ref_idx ON ledger.ledger_journals (business_ref_type, business_ref_id);

CREATE TABLE ledger.ledger_postings (
  id           bigint  GENERATED ALWAYS AS IDENTITY,
  journal_id   uuid    NOT NULL,
  account_id   uuid    NOT NULL,
  direction    text    NOT NULL,
  amount_minor bigint  NOT NULL,
  currency     char(3) NOT NULL,
  sub_ref_type text,                                         -- what this line is about, e.g. RIDE on a driver's receivable
  sub_ref_id   uuid,
  CONSTRAINT ledger_postings_pkey PRIMARY KEY (id),
  CONSTRAINT ledger_postings_journal_fkey FOREIGN KEY (journal_id) REFERENCES ledger.ledger_journals (id),
  CONSTRAINT ledger_postings_account_fkey FOREIGN KEY (account_id, currency)
    REFERENCES ledger.ledger_accounts (id, currency),
  CONSTRAINT ledger_postings_direction_check CHECK (direction IN ('DEBIT', 'CREDIT')),
  CONSTRAINT ledger_postings_amount_check CHECK (amount_minor > 0),                          -- ★
  CONSTRAINT ledger_postings_sub_ref_check CHECK ((sub_ref_type IS NULL) = (sub_ref_id IS NULL))
);
CREATE INDEX ledger_postings_account_idx ON ledger.ledger_postings (account_id, id);
CREATE INDEX ledger_postings_journal_idx ON ledger.ledger_postings (journal_id);

-- Materialised in the transaction of the postings
CREATE TABLE ledger.account_balances (
  account_id      uuid   NOT NULL,
  balance_minor   bigint NOT NULL DEFAULT 0,                 -- in the normal direction of the account
  held_minor      bigint NOT NULL DEFAULT 0,                 -- active wallet holds; always 0 until there are wallets
  last_posting_id bigint,
  version         int    NOT NULL DEFAULT 0,
  CONSTRAINT account_balances_pkey PRIMARY KEY (account_id),
  CONSTRAINT account_balances_account_fkey FOREIGN KEY (account_id) REFERENCES ledger.ledger_accounts (id),
  CONSTRAINT account_balances_held_check CHECK (held_minor >= 0)
);

-- ★ Nothing that was posted is ever changed
CREATE FUNCTION ledger.refuse_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION '%.% is append-only: % refused', TG_TABLE_SCHEMA, TG_TABLE_NAME, TG_OP
    USING ERRCODE = 'restrict_violation';
END $$;

CREATE TRIGGER ledger_journals_immutable BEFORE UPDATE OR DELETE OR TRUNCATE ON ledger.ledger_journals
  FOR EACH STATEMENT EXECUTE FUNCTION ledger.refuse_change();
CREATE TRIGGER ledger_postings_immutable BEFORE UPDATE OR DELETE OR TRUNCATE ON ledger.ledger_postings
  FOR EACH STATEMENT EXECUTE FUNCTION ledger.refuse_change();

-- ★ Checked at the end of the transaction: a journal has at least two postings, debits equal credits in every currency,
-- and all of its postings were made together with it (now() is the start of the transaction).
CREATE FUNCTION ledger.check_journal(journal uuid) RETURNS void LANGUAGE plpgsql AS $$
BEGIN
  IF (SELECT count(*) FROM ledger.ledger_postings WHERE journal_id = journal) < 2 THEN
    RAISE EXCEPTION 'journal % has fewer than two postings', journal USING ERRCODE = 'check_violation';
  END IF;
  IF EXISTS (SELECT 1 FROM ledger.ledger_postings WHERE journal_id = journal GROUP BY currency
             HAVING sum(CASE direction WHEN 'DEBIT' THEN amount_minor ELSE -amount_minor END) <> 0) THEN
    RAISE EXCEPTION 'journal % does not balance', journal USING ERRCODE = 'check_violation';
  END IF;
  IF (SELECT posted_at FROM ledger.ledger_journals WHERE id = journal) <> now() THEN
    RAISE EXCEPTION 'journal % is already closed', journal USING ERRCODE = 'check_violation';
  END IF;
END $$;

CREATE FUNCTION ledger.check_new_journal() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  PERFORM ledger.check_journal(NEW.id);
  RETURN NULL;
END $$;

CREATE FUNCTION ledger.check_new_posting() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  PERFORM ledger.check_journal(NEW.journal_id);
  RETURN NULL;
END $$;

CREATE CONSTRAINT TRIGGER ledger_journals_balance AFTER INSERT ON ledger.ledger_journals
  DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION ledger.check_new_journal();
CREATE CONSTRAINT TRIGGER ledger_postings_balance AFTER INSERT ON ledger.ledger_postings
  DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION ledger.check_new_posting();

-- The platform's own accounts. Accounts of drivers and passengers are created when they are first used.
INSERT INTO ledger.ledger_accounts (id, code, account_type, owner_type, normal_balance, allow_negative)
VALUES (gen_random_uuid(), '1010', 'ASSET',     'PLATFORM', 'DEBIT',  true),   -- Bank, operating
       (gen_random_uuid(), '1110', 'ASSET',     'PLATFORM', 'DEBIT',  true),   -- Gateway clearing, Chapa
       (gen_random_uuid(), '1120', 'ASSET',     'PLATFORM', 'DEBIT',  true),   -- Gateway clearing, ArifPay
       (gen_random_uuid(), '2110', 'LIABILITY', 'PLATFORM', 'CREDIT', true),   -- Booking funds held
       (gen_random_uuid(), '2410', 'LIABILITY', 'PLATFORM', 'CREDIT', true),   -- Refunds payable
       (gen_random_uuid(), '2420', 'LIABILITY', 'PLATFORM', 'CREDIT', true),   -- Payouts in transit
       (gen_random_uuid(), '2430', 'LIABILITY', 'PLATFORM', 'CREDIT', true),   -- Unidentified receipts
       (gen_random_uuid(), '2510', 'LIABILITY', 'PLATFORM', 'CREDIT', true),   -- VAT payable
       (gen_random_uuid(), '2520', 'LIABILITY', 'PLATFORM', 'CREDIT', true),   -- Withholding tax payable
       (gen_random_uuid(), '4110', 'REVENUE',   'PLATFORM', 'CREDIT', true),   -- Commission revenue
       (gen_random_uuid(), '4120', 'REVENUE',   'PLATFORM', 'CREDIT', true),   -- Platform fee revenue
       (gen_random_uuid(), '5110', 'EXPENSE',   'PLATFORM', 'DEBIT',  true),   -- Gateway fee expense
       (gen_random_uuid(), '5210', 'EXPENSE',   'PLATFORM', 'DEBIT',  true),   -- Driver incentive expense
       (gen_random_uuid(), '5220', 'EXPENSE',   'PLATFORM', 'DEBIT',  true),   -- Passenger promotion expense
       (gen_random_uuid(), '5310', 'EXPENSE',   'PLATFORM', 'DEBIT',  true),   -- Bad debt expense
       (gen_random_uuid(), '5320', 'EXPENSE',   'PLATFORM', 'DEBIT',  true);   -- Goodwill and refund expense
INSERT INTO ledger.account_balances (account_id) SELECT id FROM ledger.ledger_accounts;
