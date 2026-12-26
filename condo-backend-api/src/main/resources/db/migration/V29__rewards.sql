-- What drivers and passengers can earn (database design §14, technical design §14, payments §6.8).

-- Programmes for drivers and campaigns for passengers: one table, because both have terms, dates, a budget and an
-- approval. What the terms mean depends on the kind.
CREATE TABLE reward.programmes (
  id                 uuid        NOT NULL,
  kind               text        NOT NULL,
  name_en            text        NOT NULL,
  name_am            text        NOT NULL,
  status             text        NOT NULL DEFAULT 'DRAFT',
  out_of_budget      boolean     NOT NULL DEFAULT false,     -- paused by itself: the next reward costs more than is left
  starts_on          date        NOT NULL,                   -- days in Addis Ababa
  ends_on            date,                                   -- the last day; NULL: until somebody ends it
  budget_minor       bigint      NOT NULL,
  budget_used_minor  bigint      NOT NULL DEFAULT 0,         -- given away, or set aside for free journeys not yet used
  -- What has to be reached
  metric             text,                                   -- drivers only
  threshold          int,                                    -- drivers: of the metric; REFERRAL: paid rides of the friend
  period             text,                                   -- drivers only
  min_riders         int,                                    -- drivers only: a ride with fewer travellers does not count
  peak_only          boolean     NOT NULL DEFAULT false,
  stackable          boolean     NOT NULL DEFAULT true,      -- drivers only: its rides may count elsewhere as well
  route_ids          uuid[]      NOT NULL DEFAULT '{}',      -- empty: all; not for REFERRAL
  vehicle_categories text[]      NOT NULL DEFAULT '{}',      -- empty: all; drivers only
  -- What it gives
  amount_minor       bigint,                                 -- CASH_REWARD, CASHBACK without percent; REFERRAL: who invited
  friend_amount_minor bigint,                                -- REFERRAL: who was invited
  percent            int,                                    -- CASHBACK, of the fare
  max_amount_minor   bigint,                                 -- CASHBACK in percent: at most; COMMISSION_FREE_JOURNEY: per journey
  free_journeys      int,
  valid_days         int,                                    -- free journeys and credit; NULL: credit that does not expire
  per_person_cap_minor bigint,                               -- passengers only: all credit of one person from this campaign
  created_by         uuid        NOT NULL,
  created_at         timestamptz NOT NULL,
  approved_by        uuid,
  activated_at       timestamptz,                            -- earlier rides do not count
  ended_at           timestamptz,
  version            int         NOT NULL DEFAULT 0,
  CONSTRAINT programmes_pkey PRIMARY KEY (id),
  CONSTRAINT programmes_created_by_fkey FOREIGN KEY (created_by) REFERENCES identity.staff_users (id),
  CONSTRAINT programmes_approved_by_fkey FOREIGN KEY (approved_by) REFERENCES identity.staff_users (id),
  -- ★ exactly two kinds for drivers
  CONSTRAINT programmes_kind_check CHECK (kind IN ('CASH_REWARD', 'COMMISSION_FREE_JOURNEY', 'CASHBACK', 'REFERRAL')),
  CONSTRAINT programmes_status_check CHECK (status IN ('DRAFT', 'ACTIVE', 'PAUSED', 'ENDED')),
  CONSTRAINT programmes_out_of_budget_check CHECK (NOT out_of_budget OR status = 'PAUSED'),
  CONSTRAINT programmes_names_check CHECK (char_length(name_en) BETWEEN 1 AND 60 AND char_length(name_am) BETWEEN 1 AND 60),
  CONSTRAINT programmes_dates_check CHECK (ends_on >= starts_on),
  -- ★ never more than two people agreed on
  CONSTRAINT programmes_budget_check CHECK (budget_minor > 0 AND budget_used_minor BETWEEN 0 AND budget_minor),
  CONSTRAINT programmes_started_check CHECK (status = 'DRAFT' OR (approved_by IS NOT NULL AND activated_at IS NOT NULL)
    OR (status = 'ENDED' AND activated_at IS NULL)),
  CONSTRAINT programmes_ended_check CHECK ((status = 'ENDED') = (ended_at IS NOT NULL)),
  CONSTRAINT programmes_metric_check CHECK (metric IN ('COMPLETED_RIDES', 'OCCUPIED_SEATS', 'ON_TIME_RIDES')),
  CONSTRAINT programmes_period_check CHECK (period IN ('WEEKLY', 'MONTHLY', 'WHOLE')),
  CONSTRAINT programmes_positive_check CHECK (threshold > 0 AND min_riders > 0 AND amount_minor > 0
    AND friend_amount_minor > 0 AND percent BETWEEN 1 AND 100 AND max_amount_minor > 0 AND free_journeys > 0
    AND valid_days > 0 AND per_person_cap_minor > 0),
  CONSTRAINT programmes_terms_check CHECK (CASE kind
    WHEN 'CASH_REWARD' THEN num_nonnulls(metric, threshold, period, min_riders, amount_minor) = 5
      AND num_nonnulls(friend_amount_minor, percent, max_amount_minor, free_journeys, valid_days, per_person_cap_minor) = 0
    WHEN 'COMMISSION_FREE_JOURNEY' THEN
      num_nonnulls(metric, threshold, period, min_riders, free_journeys, max_amount_minor, valid_days) = 7
      AND num_nonnulls(amount_minor, friend_amount_minor, percent, per_person_cap_minor) = 0
    WHEN 'CASHBACK' THEN num_nonnulls(amount_minor, percent) = 1 AND (percent IS NULL) = (max_amount_minor IS NULL)
      AND num_nonnulls(metric, threshold, period, min_riders, friend_amount_minor, free_journeys) = 0
      AND vehicle_categories = '{}'
    WHEN 'REFERRAL' THEN num_nonnulls(threshold, amount_minor, friend_amount_minor) = 3
      AND num_nonnulls(metric, period, min_riders, percent, max_amount_minor, free_journeys) = 0
      AND route_ids = '{}' AND vehicle_categories = '{}' AND NOT peak_only
    END)
);
CREATE INDEX programmes_newest_idx ON reward.programmes (created_at DESC, id DESC);
CREATE INDEX programmes_active_idx ON reward.programmes (kind) WHERE status = 'ACTIVE';

-- ★ A ride counts once per programme, however often its completion is delivered
CREATE TABLE reward.qualifying_rides (
  programme_id uuid        NOT NULL,
  ride_id      uuid        NOT NULL,
  driver_id    uuid        NOT NULL,
  period_key   text        NOT NULL,                         -- first day of the week or month; WHOLE
  value        int         NOT NULL,
  counted_at   timestamptz NOT NULL,
  CONSTRAINT qualifying_rides_pkey PRIMARY KEY (programme_id, ride_id),
  CONSTRAINT qualifying_rides_programme_fkey FOREIGN KEY (programme_id) REFERENCES reward.programmes (id),
  CONSTRAINT qualifying_rides_ride_fkey FOREIGN KEY (ride_id) REFERENCES ride.rides (id),
  CONSTRAINT qualifying_rides_driver_fkey FOREIGN KEY (driver_id) REFERENCES driver.driver_profiles (user_id),
  CONSTRAINT qualifying_rides_value_check CHECK (value > 0)
);

CREATE TABLE reward.progress (
  programme_id uuid        NOT NULL,
  driver_id    uuid        NOT NULL,
  period_key   text        NOT NULL,
  value        int         NOT NULL,
  reached_at   timestamptz,
  awarded_at   timestamptz,                                  -- NULL although reached: the budget was used up
  CONSTRAINT progress_pkey PRIMARY KEY (programme_id, driver_id, period_key),
  CONSTRAINT progress_programme_fkey FOREIGN KEY (programme_id) REFERENCES reward.programmes (id),
  CONSTRAINT progress_driver_fkey FOREIGN KEY (driver_id) REFERENCES driver.driver_profiles (user_id),
  CONSTRAINT progress_awarded_check CHECK (awarded_at IS NULL OR reached_at IS NOT NULL)
);
CREATE INDEX progress_waiting_idx ON reward.progress (programme_id, reached_at)
  WHERE reached_at IS NOT NULL AND awarded_at IS NULL;
CREATE INDEX progress_driver_idx ON reward.progress (driver_id);

CREATE TABLE reward.driver_awards (
  id               uuid        NOT NULL,
  programme_id     uuid        NOT NULL,
  driver_id        uuid        NOT NULL,
  period_key       text        NOT NULL,
  reward_type      text        NOT NULL,
  amount_minor     bigint,
  journeys_granted int,
  journeys_left    int,
  max_waiver_minor bigint,                                   -- per journey, as promised when it was given
  expires_at       timestamptz,
  status           text        NOT NULL,
  journal_id       uuid,
  issued_at        timestamptz NOT NULL,
  closed_at        timestamptz,
  CONSTRAINT driver_awards_pkey PRIMARY KEY (id),
  -- ★ issued exactly once
  CONSTRAINT driver_awards_once_key UNIQUE (programme_id, driver_id, period_key),
  CONSTRAINT driver_awards_programme_fkey FOREIGN KEY (programme_id) REFERENCES reward.programmes (id),
  CONSTRAINT driver_awards_driver_fkey FOREIGN KEY (driver_id) REFERENCES driver.driver_profiles (user_id),
  -- ★ exactly two types [AGREED]
  CONSTRAINT driver_awards_type_check CHECK (CASE reward_type
    WHEN 'CASH_REWARD' THEN amount_minor > 0 AND journal_id IS NOT NULL
      AND num_nonnulls(journeys_granted, journeys_left, max_waiver_minor, expires_at) = 0
    WHEN 'COMMISSION_FREE_JOURNEY' THEN journeys_granted > 0 AND journeys_left BETWEEN 0 AND journeys_granted
      AND max_waiver_minor > 0 AND expires_at IS NOT NULL AND num_nonnulls(amount_minor, journal_id) = 0
    ELSE false END),
  -- PAID: money, on the driver's earnings balance. ACTIVE: there are journeys left.
  CONSTRAINT driver_awards_status_check CHECK (status IN ('PAID', 'ACTIVE', 'USED', 'EXPIRED', 'TAKEN_BACK')),
  CONSTRAINT driver_awards_active_check CHECK ((status = 'ACTIVE') = (coalesce(journeys_left, 0) > 0)
    OR status IN ('EXPIRED', 'TAKEN_BACK'))
);
CREATE INDEX driver_awards_free_idx ON reward.driver_awards (driver_id, expires_at, id) WHERE status = 'ACTIVE';
CREATE INDEX driver_awards_expiry_idx ON reward.driver_awards (expires_at) WHERE status = 'ACTIVE';
CREATE INDEX driver_awards_driver_idx ON reward.driver_awards (driver_id, issued_at DESC, id DESC);
CREATE INDEX driver_awards_programme_idx ON reward.driver_awards (programme_id, issued_at DESC, id DESC);

CREATE TABLE reward.commission_waivers (
  ride_id      uuid        NOT NULL,
  award_id     uuid        NOT NULL,
  waived_minor bigint      NOT NULL,
  applied_at   timestamptz NOT NULL,
  CONSTRAINT commission_waivers_pkey PRIMARY KEY (ride_id),                                  -- ★ one waiver per ride
  CONSTRAINT commission_waivers_ride_fkey FOREIGN KEY (ride_id) REFERENCES ride.rides (id),
  CONSTRAINT commission_waivers_award_fkey FOREIGN KEY (award_id) REFERENCES reward.driver_awards (id),
  CONSTRAINT commission_waivers_amount_check CHECK (waived_minor > 0)
);
CREATE INDEX commission_waivers_award_idx ON reward.commission_waivers (award_id);
CREATE INDEX commission_waivers_applied_idx ON reward.commission_waivers (applied_at);

CREATE TABLE reward.referral_codes (
  user_id    uuid        NOT NULL,
  code       text        NOT NULL,
  created_at timestamptz NOT NULL,
  CONSTRAINT referral_codes_pkey PRIMARY KEY (user_id),
  CONSTRAINT referral_codes_code_key UNIQUE (code),
  CONSTRAINT referral_codes_user_fkey FOREIGN KEY (user_id) REFERENCES identity.users (id)
);

CREATE TABLE reward.referrals (
  id           uuid        NOT NULL,
  programme_id uuid        NOT NULL,                         -- whose terms were promised
  inviter_id   uuid        NOT NULL,
  friend_id    uuid        NOT NULL,
  status       text        NOT NULL DEFAULT 'PENDING',
  created_at   timestamptz NOT NULL,
  rewarded_at  timestamptz,
  CONSTRAINT referrals_pkey PRIMARY KEY (id),
  CONSTRAINT referrals_friend_key UNIQUE (friend_id),                                        -- ★ invited once
  CONSTRAINT referrals_programme_fkey FOREIGN KEY (programme_id) REFERENCES reward.programmes (id),
  CONSTRAINT referrals_inviter_fkey FOREIGN KEY (inviter_id) REFERENCES identity.users (id),
  CONSTRAINT referrals_friend_fkey FOREIGN KEY (friend_id) REFERENCES identity.users (id),
  CONSTRAINT referrals_people_check CHECK (inviter_id <> friend_id),
  CONSTRAINT referrals_status_check CHECK (status IN ('PENDING', 'REWARDED')),
  CONSTRAINT referrals_rewarded_check CHECK ((status = 'REWARDED') = (rewarded_at IS NOT NULL))
);
CREATE INDEX referrals_inviter_idx ON reward.referrals (inviter_id);
CREATE INDEX referrals_pending_idx ON reward.referrals (programme_id) WHERE status = 'PENDING';

-- Ride credit of passengers: never bought, never paid out. Using it comes with digital payments (M6).
CREATE TABLE reward.credits (
  id              uuid        NOT NULL,
  user_id         uuid        NOT NULL,
  programme_id    uuid        NOT NULL,
  source          text        NOT NULL,
  source_ref      uuid        NOT NULL,                      -- booking or referral
  amount_minor    bigint      NOT NULL,
  remaining_minor bigint      NOT NULL,
  expires_at      timestamptz,
  status          text        NOT NULL,
  journal_id      uuid        NOT NULL,
  created_at      timestamptz NOT NULL,
  closed_at       timestamptz,
  CONSTRAINT credits_pkey PRIMARY KEY (id),
  -- ★ given once
  CONSTRAINT credits_once_key UNIQUE (user_id, source, source_ref),
  CONSTRAINT credits_user_fkey FOREIGN KEY (user_id) REFERENCES identity.users (id),
  CONSTRAINT credits_programme_fkey FOREIGN KEY (programme_id) REFERENCES reward.programmes (id),
  CONSTRAINT credits_source_check CHECK (source IN ('CASHBACK', 'INVITED_SOMEBODY', 'WAS_INVITED')),
  CONSTRAINT credits_amount_check CHECK (amount_minor > 0 AND remaining_minor BETWEEN 0 AND amount_minor),
  CONSTRAINT credits_status_check CHECK (status IN ('ACTIVE', 'USED', 'EXPIRED', 'TAKEN_BACK')),
  CONSTRAINT credits_active_check CHECK ((status = 'ACTIVE') = (remaining_minor > 0)
    AND (status = 'ACTIVE') = (closed_at IS NULL))
);
CREATE INDEX credits_user_idx ON reward.credits (user_id, created_at DESC, id DESC);
CREATE INDEX credits_programme_idx ON reward.credits (programme_id, created_at DESC, id DESC);
CREATE INDEX credits_expiry_idx ON reward.credits (expires_at) WHERE status = 'ACTIVE';
