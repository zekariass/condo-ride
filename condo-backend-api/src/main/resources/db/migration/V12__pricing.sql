-- Platform pricing (database design §10, technical design §12): fare tables, distance rules, directional rules,
-- commission rules and stored quotes. All amounts are santim; a rule is always in ETB.
--
-- Fare tables, distance rules and commission rules share one life cycle and the same life-cycle columns:
-- DRAFT → PENDING_APPROVAL → ACTIVE → RETIRED, and PENDING_APPROVAL → DRAFT when an approver returns it.
-- An approved rule is in effect during [effective_from, effective_to). Approving a rule ends the one it replaces at the
-- new rule's effective_from. A replaced rule keeps status ACTIVE while it is still in effect; once effective_to has
-- passed the application reports it as RETIRED. A rule replaced before it ever took effect is RETIRED with an empty period.

CREATE EXTENSION IF NOT EXISTS btree_gist;                 -- equality on scope inside the exclusion constraints

CREATE TABLE pricing.fare_tables (
  id                    uuid        NOT NULL,
  route_id              uuid        NOT NULL,
  vehicle_category_code text        NOT NULL,
  rounding_step_minor   bigint      NOT NULL DEFAULT 100,
  -- What the rule applies to; at most one rule per scope is in effect at any instant.
  scope                 text        NOT NULL GENERATED ALWAYS AS (route_id::text || ':' || vehicle_category_code) STORED,
  version               int         NOT NULL,
  status                text        NOT NULL DEFAULT 'DRAFT',
  effective_from        timestamptz NOT NULL,
  effective_to          timestamptz,
  change_note           text,
  return_reason         text,
  created_by            uuid,                              -- NULL for the system (local seed)
  submitted_by          uuid,
  approved_by           uuid,
  contributor_ids       uuid[]      NOT NULL DEFAULT '{}', -- everyone who created, edited or submitted it
  created_at            timestamptz NOT NULL DEFAULT now(),
  submitted_at          timestamptz,
  approved_at           timestamptz,
  CONSTRAINT fare_tables_pkey PRIMARY KEY (id),
  CONSTRAINT fare_tables_route_fkey FOREIGN KEY (route_id) REFERENCES geo.routes (id),
  CONSTRAINT fare_tables_category_fkey FOREIGN KEY (vehicle_category_code) REFERENCES fleet.vehicle_categories (code),
  CONSTRAINT fare_tables_created_by_fkey FOREIGN KEY (created_by) REFERENCES identity.staff_users (id),
  CONSTRAINT fare_tables_submitted_by_fkey FOREIGN KEY (submitted_by) REFERENCES identity.staff_users (id),
  CONSTRAINT fare_tables_approved_by_fkey FOREIGN KEY (approved_by) REFERENCES identity.staff_users (id),
  CONSTRAINT fare_tables_version_key UNIQUE (scope, version),
  CONSTRAINT fare_tables_version_positive CHECK (version > 0),
  CONSTRAINT fare_tables_status_check CHECK (status IN ('DRAFT', 'PENDING_APPROVAL', 'ACTIVE', 'RETIRED')),
  CONSTRAINT fare_tables_period_check CHECK (effective_to >= effective_from),
  CONSTRAINT fare_tables_approved_check CHECK ((status IN ('ACTIVE', 'RETIRED')) = (approved_at IS NOT NULL)),
  CONSTRAINT fare_tables_retired_check CHECK (status <> 'RETIRED' OR effective_to IS NOT NULL),
  -- ★ separation of duties: nobody approves what they created, edited or submitted
  CONSTRAINT fare_tables_approver_check CHECK (approved_by IS NULL OR approved_by <> ALL (contributor_ids)),
  CONSTRAINT fare_tables_rounding_step_check CHECK (rounding_step_minor BETWEEN 1 AND 10000),
  -- ★ one approved rule per scope at any instant (empty periods never overlap)
  CONSTRAINT fare_tables_one_in_effect EXCLUDE USING gist
    (scope WITH =, tstzrange(effective_from, effective_to) WITH &&) WHERE (status IN ('ACTIVE', 'RETIRED'))
);
CREATE INDEX fare_tables_created_idx ON pricing.fare_tables (created_at DESC, id DESC);

CREATE TABLE pricing.fare_table_entries (
  fare_table_id       uuid   NOT NULL,
  from_place_id       uuid   NOT NULL,
  to_place_id         uuid   NOT NULL,
  fare_per_seat_minor bigint NOT NULL,
  CONSTRAINT fare_table_entries_pkey PRIMARY KEY (fare_table_id, from_place_id, to_place_id),
  CONSTRAINT fare_table_entries_table_fkey FOREIGN KEY (fare_table_id) REFERENCES pricing.fare_tables (id),
  CONSTRAINT fare_table_entries_from_fkey FOREIGN KEY (from_place_id) REFERENCES geo.places (id),
  CONSTRAINT fare_table_entries_to_fkey FOREIGN KEY (to_place_id) REFERENCES geo.places (id),
  CONSTRAINT fare_table_entries_places_differ CHECK (from_place_id <> to_place_id),
  CONSTRAINT fare_table_entries_fare_positive CHECK (fare_per_seat_minor > 0)
);

CREATE TABLE pricing.distance_fare_rules (
  id                    uuid        NOT NULL,
  vehicle_category_code text        NOT NULL,
  base_minor            bigint      NOT NULL,
  per_km_minor          bigint      NOT NULL,
  per_min_minor         bigint      NOT NULL,
  min_fare_minor        bigint      NOT NULL,
  max_fare_minor        bigint      NOT NULL,
  rounding_step_minor   bigint      NOT NULL DEFAULT 100,
  scope                 text        NOT NULL GENERATED ALWAYS AS (vehicle_category_code) STORED,
  version               int         NOT NULL,
  status                text        NOT NULL DEFAULT 'DRAFT',
  effective_from        timestamptz NOT NULL,
  effective_to          timestamptz,
  change_note           text,
  return_reason         text,
  created_by            uuid,
  submitted_by          uuid,
  approved_by           uuid,
  contributor_ids       uuid[]      NOT NULL DEFAULT '{}',
  created_at            timestamptz NOT NULL DEFAULT now(),
  submitted_at          timestamptz,
  approved_at           timestamptz,
  CONSTRAINT distance_fare_rules_pkey PRIMARY KEY (id),
  CONSTRAINT distance_fare_rules_category_fkey FOREIGN KEY (vehicle_category_code) REFERENCES fleet.vehicle_categories (code),
  CONSTRAINT distance_fare_rules_created_by_fkey FOREIGN KEY (created_by) REFERENCES identity.staff_users (id),
  CONSTRAINT distance_fare_rules_submitted_by_fkey FOREIGN KEY (submitted_by) REFERENCES identity.staff_users (id),
  CONSTRAINT distance_fare_rules_approved_by_fkey FOREIGN KEY (approved_by) REFERENCES identity.staff_users (id),
  CONSTRAINT distance_fare_rules_version_key UNIQUE (scope, version),
  CONSTRAINT distance_fare_rules_version_positive CHECK (version > 0),
  CONSTRAINT distance_fare_rules_status_check CHECK (status IN ('DRAFT', 'PENDING_APPROVAL', 'ACTIVE', 'RETIRED')),
  CONSTRAINT distance_fare_rules_period_check CHECK (effective_to >= effective_from),
  CONSTRAINT distance_fare_rules_approved_check CHECK ((status IN ('ACTIVE', 'RETIRED')) = (approved_at IS NOT NULL)),
  CONSTRAINT distance_fare_rules_retired_check CHECK (status <> 'RETIRED' OR effective_to IS NOT NULL),
  CONSTRAINT distance_fare_rules_approver_check CHECK (approved_by IS NULL OR approved_by <> ALL (contributor_ids)),
  CONSTRAINT distance_fare_rules_rounding_step_check CHECK (rounding_step_minor BETWEEN 1 AND 10000),
  CONSTRAINT distance_fare_rules_amounts_check CHECK (base_minor >= 0 AND per_km_minor >= 0 AND per_min_minor >= 0
    AND min_fare_minor > 0 AND max_fare_minor >= min_fare_minor),
  -- Rounding can then never carry a fare past its minimum or maximum.
  CONSTRAINT distance_fare_rules_limits_on_step CHECK (min_fare_minor % rounding_step_minor = 0
    AND max_fare_minor % rounding_step_minor = 0),
  CONSTRAINT distance_fare_rules_one_in_effect EXCLUDE USING gist
    (scope WITH =, tstzrange(effective_from, effective_to) WITH &&) WHERE (status IN ('ACTIVE', 'RETIRED'))
);

-- Transparent direction/time variation. Several rules may match a trip; exactly one applies: the highest priority,
-- then the most specific, then the newest. No admin endpoints yet.
CREATE TABLE pricing.directional_pricing_rules (
  id                     uuid        NOT NULL,
  route_id               uuid,                             -- NULL = any (also for the next three)
  direction_type         text,
  community_id           uuid,                             -- origin community of the route
  vehicle_category_code  text,
  days_of_week           smallint,                         -- bit 0 = Monday … bit 6 = Sunday, Addis Ababa days
  start_time             time,                             -- [start, end) in Addis Ababa; end before start = past midnight
  end_time               time,
  adjustment_bps         int         NOT NULL DEFAULT 0,
  fixed_adjustment_minor bigint      NOT NULL DEFAULT 0,
  min_fare_minor         bigint,
  max_fare_minor         bigint,
  priority               int         NOT NULL DEFAULT 100, -- higher wins
  status                 text        NOT NULL DEFAULT 'DRAFT',
  effective_from         timestamptz NOT NULL,
  effective_to           timestamptz,
  change_note            text,
  created_by             uuid,
  approved_by            uuid,
  created_at             timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT directional_pricing_rules_pkey PRIMARY KEY (id),
  CONSTRAINT directional_pricing_rules_route_fkey FOREIGN KEY (route_id) REFERENCES geo.routes (id),
  CONSTRAINT directional_pricing_rules_community_fkey FOREIGN KEY (community_id) REFERENCES geo.communities (id),
  CONSTRAINT directional_pricing_rules_category_fkey FOREIGN KEY (vehicle_category_code)
    REFERENCES fleet.vehicle_categories (code),
  CONSTRAINT directional_pricing_rules_created_by_fkey FOREIGN KEY (created_by) REFERENCES identity.staff_users (id),
  CONSTRAINT directional_pricing_rules_approved_by_fkey FOREIGN KEY (approved_by) REFERENCES identity.staff_users (id),
  CONSTRAINT directional_pricing_rules_direction_check CHECK (direction_type IN ('OUTBOUND', 'RETURN', 'OTHER')),
  CONSTRAINT directional_pricing_rules_days_check CHECK (days_of_week BETWEEN 1 AND 127),
  CONSTRAINT directional_pricing_rules_times_check CHECK ((start_time IS NULL) = (end_time IS NULL) AND start_time <> end_time),
  CONSTRAINT directional_pricing_rules_adjustment_check CHECK (adjustment_bps BETWEEN -10000 AND 10000
    AND fixed_adjustment_minor BETWEEN -10000000 AND 10000000),
  CONSTRAINT directional_pricing_rules_limits_check CHECK (min_fare_minor >= 0 AND max_fare_minor >= 0
    AND min_fare_minor <= max_fare_minor),
  CONSTRAINT directional_pricing_rules_status_check CHECK (status IN ('DRAFT', 'PENDING_APPROVAL', 'ACTIVE', 'RETIRED')),
  CONSTRAINT directional_pricing_rules_period_check CHECK (effective_to >= effective_from),
  CONSTRAINT directional_pricing_rules_approver_check CHECK (approved_by <> created_by)
);
CREATE INDEX directional_pricing_rules_in_effect_idx ON pricing.directional_pricing_rules (effective_from)
  WHERE status IN ('ACTIVE', 'RETIRED');

CREATE TABLE pricing.commission_rules (
  id              uuid        NOT NULL,
  -- The most specific scope in effect applies: ROUTE, then CATEGORY, then GLOBAL.
  scope_type      text        NOT NULL,
  scope_ref       text,                                    -- category code or route id; NULL for GLOBAL
  rate_bps        int         NOT NULL,
  fixed_minor     bigint      NOT NULL DEFAULT 0,          -- once per priced booking, on top of the rate
  -- Only these values are implemented; a migration widens the checks together with the engine (D-09, D-14).
  base            text        NOT NULL DEFAULT 'DRIVER_FARE',
  vat_mode        text        NOT NULL DEFAULT 'NONE',
  scope           text        NOT NULL GENERATED ALWAYS AS (scope_type || ':' || coalesce(scope_ref, '')) STORED,
  version         int         NOT NULL,
  status          text        NOT NULL DEFAULT 'DRAFT',
  effective_from  timestamptz NOT NULL,
  effective_to    timestamptz,
  change_note     text,
  return_reason   text,
  created_by      uuid,
  submitted_by    uuid,
  approved_by     uuid,
  contributor_ids uuid[]      NOT NULL DEFAULT '{}',
  created_at      timestamptz NOT NULL DEFAULT now(),
  submitted_at    timestamptz,
  approved_at     timestamptz,
  CONSTRAINT commission_rules_pkey PRIMARY KEY (id),
  CONSTRAINT commission_rules_created_by_fkey FOREIGN KEY (created_by) REFERENCES identity.staff_users (id),
  CONSTRAINT commission_rules_submitted_by_fkey FOREIGN KEY (submitted_by) REFERENCES identity.staff_users (id),
  CONSTRAINT commission_rules_approved_by_fkey FOREIGN KEY (approved_by) REFERENCES identity.staff_users (id),
  CONSTRAINT commission_rules_scope_type_check CHECK (scope_type IN ('GLOBAL', 'CATEGORY', 'ROUTE')),
  CONSTRAINT commission_rules_scope_ref_check CHECK ((scope_type = 'GLOBAL') = (scope_ref IS NULL)),
  CONSTRAINT commission_rules_rate_check CHECK (rate_bps BETWEEN 0 AND 10000),
  CONSTRAINT commission_rules_fixed_check CHECK (fixed_minor >= 0),
  CONSTRAINT commission_rules_base_check CHECK (base = 'DRIVER_FARE'),
  CONSTRAINT commission_rules_vat_mode_check CHECK (vat_mode = 'NONE'),
  CONSTRAINT commission_rules_version_key UNIQUE (scope, version),
  CONSTRAINT commission_rules_version_positive CHECK (version > 0),
  CONSTRAINT commission_rules_status_check CHECK (status IN ('DRAFT', 'PENDING_APPROVAL', 'ACTIVE', 'RETIRED')),
  CONSTRAINT commission_rules_period_check CHECK (effective_to >= effective_from),
  CONSTRAINT commission_rules_approved_check CHECK ((status IN ('ACTIVE', 'RETIRED')) = (approved_at IS NOT NULL)),
  CONSTRAINT commission_rules_retired_check CHECK (status <> 'RETIRED' OR effective_to IS NOT NULL),
  CONSTRAINT commission_rules_approver_check CHECK (approved_by IS NULL OR approved_by <> ALL (contributor_ids)),
  CONSTRAINT commission_rules_one_in_effect EXCLUDE USING gist
    (scope WITH =, tstzrange(effective_from, effective_to) WITH &&) WHERE (status IN ('ACTIVE', 'RETIRED'))
);

-- A price promised to a passenger. Everything is copied, so later rule changes never alter it.
CREATE TABLE pricing.fare_quotes (
  id                      uuid        NOT NULL,
  context                 text        NOT NULL,
  ride_id                 uuid,                            -- no foreign key: pricing knows nothing about rides
  passenger_user_id       uuid,
  route_id                uuid        NOT NULL,
  direction_type          text,
  origin_community_id     uuid,
  vehicle_category_code   text        NOT NULL,
  from_place_id           uuid        NOT NULL,
  to_place_id             uuid        NOT NULL,
  distance_m              int         NOT NULL,
  duration_s              int         NOT NULL,
  pickup_at               timestamptz NOT NULL,            -- the instant whose rules were used
  seats                   smallint    NOT NULL,
  fare_per_seat_minor     bigint      NOT NULL,
  fare_total_minor        bigint      NOT NULL,
  platform_discount_minor bigint      NOT NULL DEFAULT 0,
  tax_minor               bigint      NOT NULL DEFAULT 0,
  passenger_payable_minor bigint      NOT NULL,
  currency                char(3)     NOT NULL DEFAULT 'ETB',
  lines                   jsonb       NOT NULL,            -- [{code, amount}] per seat, adding up to the fare per seat
  fare_rule_ref           jsonb       NOT NULL,            -- ids and versions of the rules used
  commission_rule_id      uuid        NOT NULL,
  commission_rate_bps     int         NOT NULL,
  commission_minor        bigint      NOT NULL,
  tax_regime              text        NOT NULL DEFAULT 'NONE',
  expires_at              timestamptz NOT NULL,
  created_at              timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT fare_quotes_pkey PRIMARY KEY (id),
  CONSTRAINT fare_quotes_passenger_fkey FOREIGN KEY (passenger_user_id) REFERENCES identity.users (id),
  CONSTRAINT fare_quotes_commission_rule_fkey FOREIGN KEY (commission_rule_id) REFERENCES pricing.commission_rules (id),
  CONSTRAINT fare_quotes_context_check CHECK (context IN ('RIDE', 'ROUTE_ALERT_ESTIMATE')),
  CONSTRAINT fare_quotes_ride_check CHECK (context <> 'RIDE' OR (ride_id IS NOT NULL AND passenger_user_id IS NOT NULL)),
  CONSTRAINT fare_quotes_direction_check CHECK (direction_type IN ('OUTBOUND', 'RETURN', 'OTHER')),
  CONSTRAINT fare_quotes_measures_check CHECK (distance_m >= 0 AND duration_s >= 0 AND seats > 0),
  -- ★ the totals add up
  CONSTRAINT fare_quotes_total_check CHECK (fare_per_seat_minor >= 0 AND fare_total_minor = fare_per_seat_minor * seats),
  CONSTRAINT fare_quotes_payable_check CHECK (platform_discount_minor BETWEEN 0 AND fare_total_minor AND tax_minor >= 0
    AND passenger_payable_minor = fare_total_minor - platform_discount_minor + tax_minor),
  CONSTRAINT fare_quotes_commission_check CHECK (commission_minor BETWEEN 0 AND fare_total_minor),
  CONSTRAINT fare_quotes_expiry_check CHECK (expires_at > created_at)
);
CREATE INDEX fare_quotes_passenger_idx ON pricing.fare_quotes (passenger_user_id, created_at DESC);
