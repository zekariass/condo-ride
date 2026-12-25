-- Rides and recurring schedules (database design §7, technical design §8.1, §10).
-- Columns that nothing uses yet (detour limits, live ETAs, driven geometry, approval-required rides) and
-- ride.ride_location_points come with M3c.

CREATE TABLE ride.recurring_schedules (
  id                       uuid        NOT NULL,
  driver_id                uuid        NOT NULL,
  vehicle_id               uuid        NOT NULL,
  route_version_id         uuid        NOT NULL,             -- the version chosen; generation uses the route's current one
  days_of_week             smallint    NOT NULL,             -- bit 0 = Monday … bit 6 = Sunday
  departure_local_time     time        NOT NULL,
  timezone                 text        NOT NULL DEFAULT 'Africa/Addis_Ababa',
  seats_offered            smallint    NOT NULL,
  cash_allowed             boolean     NOT NULL,
  digital_allowed          boolean     NOT NULL,
  en_route_booking_enabled boolean     NOT NULL DEFAULT true,
  booking_cutoff_minutes   smallint    NOT NULL,
  paired_schedule_id       uuid,                             -- convenience link only; status and inventory stay independent
  valid_from               date        NOT NULL,
  valid_until              date,                             -- last day, inclusive
  last_skip_reason         text,                             -- error code of the first day the latest round could not publish
  status                   text        NOT NULL,
  created_at               timestamptz NOT NULL DEFAULT now(),
  updated_at               timestamptz NOT NULL DEFAULT now(),
  version                  int         NOT NULL DEFAULT 0,
  CONSTRAINT recurring_schedules_pkey PRIMARY KEY (id),
  CONSTRAINT recurring_schedules_driver_fkey FOREIGN KEY (driver_id) REFERENCES driver.driver_profiles (user_id),
  CONSTRAINT recurring_schedules_vehicle_fkey FOREIGN KEY (vehicle_id) REFERENCES fleet.vehicles (id),
  CONSTRAINT recurring_schedules_route_version_fkey FOREIGN KEY (route_version_id) REFERENCES geo.route_versions (id),
  CONSTRAINT recurring_schedules_paired_fkey FOREIGN KEY (paired_schedule_id) REFERENCES ride.recurring_schedules (id),
  CONSTRAINT recurring_schedules_days_check CHECK (days_of_week BETWEEN 1 AND 127),
  CONSTRAINT recurring_schedules_seats_check CHECK (seats_offered > 0),
  CONSTRAINT recurring_schedules_payment_check CHECK (cash_allowed OR digital_allowed),
  CONSTRAINT recurring_schedules_cutoff_check CHECK (booking_cutoff_minutes >= 0),
  CONSTRAINT recurring_schedules_validity_check CHECK (valid_until >= valid_from),
  CONSTRAINT recurring_schedules_paired_check CHECK (paired_schedule_id <> id),
  CONSTRAINT recurring_schedules_status_check CHECK (status IN ('ACTIVE', 'PAUSED', 'ENDED'))
);
CREATE INDEX recurring_schedules_driver_idx ON ride.recurring_schedules (driver_id, created_at);
CREATE INDEX recurring_schedules_active_idx ON ride.recurring_schedules (id) WHERE status = 'ACTIVE';

-- The driver's own choice of locations. No rows: every location of the route, with the route's permissions.
CREATE TABLE ride.recurring_schedule_locations (
  schedule_id           uuid    NOT NULL,
  place_id              uuid    NOT NULL,
  pickup_enabled        boolean NOT NULL DEFAULT false,
  dropoff_enabled       boolean NOT NULL DEFAULT false,
  is_initial_collection boolean NOT NULL DEFAULT false,
  CONSTRAINT recurring_schedule_locations_pkey PRIMARY KEY (schedule_id, place_id),
  CONSTRAINT recurring_schedule_locations_schedule_fkey FOREIGN KEY (schedule_id) REFERENCES ride.recurring_schedules (id),
  CONSTRAINT recurring_schedule_locations_place_fkey FOREIGN KEY (place_id) REFERENCES geo.places (id),
  CONSTRAINT recurring_schedule_locations_use_check CHECK (pickup_enabled OR dropoff_enabled),
  CONSTRAINT recurring_schedule_locations_collection_check CHECK (NOT is_initial_collection OR pickup_enabled)
);

CREATE TABLE ride.rides (
  id                       uuid        NOT NULL,
  driver_id                uuid        NOT NULL,
  vehicle_id               uuid        NOT NULL,
  vehicle_category_code    text        NOT NULL,
  route_version_id         uuid        NOT NULL,             -- ★ route is ALWAYS required; no undecided state
  route_direction_type     text        NOT NULL,
  schedule_id              uuid,
  occurrence_date          date,                             -- the schedule's day in Addis Ababa
  status                   text        NOT NULL,
  departure_at             timestamptz NOT NULL,             -- ★ always required: this is a scheduled platform
  arrival_at               timestamptz NOT NULL,             -- planned, at the last location; used for overlap checks
  booking_cutoff_at        timestamptz NOT NULL,
  seats_total              smallint    NOT NULL,             -- ≤ the vehicle's approved seats, checked when published
  -- Fare per seat over the whole route when published, shown to the driver. Bookings are priced by their own quote.
  full_route_fare_minor    bigint      NOT NULL,
  currency                 char(3)     NOT NULL DEFAULT 'ETB',
  fare_table_id            uuid,                             -- pricing.fare_tables; NULL when the distance rule priced it
  cash_allowed             boolean     NOT NULL,
  digital_allowed          boolean     NOT NULL,
  departure_commitment     text        NOT NULL DEFAULT 'GUARANTEED',
  min_passengers           smallint,
  min_journey_revenue_minor bigint,
  conditional_deadline_at  timestamptz,
  en_route_booking_enabled boolean     NOT NULL DEFAULT true, -- passengers may ask to join while IN_PROGRESS; the driver accepts
  published_at             timestamptz,
  started_at               timestamptz,
  completed_at             timestamptz,
  cancelled_at             timestamptz,
  cancel_reason            text,                             -- the driver's words, or a code when the system cancelled
  created_at               timestamptz NOT NULL DEFAULT now(),
  version                  int         NOT NULL DEFAULT 0,
  CONSTRAINT rides_pkey PRIMARY KEY (id),
  CONSTRAINT rides_driver_fkey FOREIGN KEY (driver_id) REFERENCES driver.driver_profiles (user_id),
  CONSTRAINT rides_vehicle_fkey FOREIGN KEY (vehicle_id) REFERENCES fleet.vehicles (id),
  CONSTRAINT rides_vehicle_category_fkey FOREIGN KEY (vehicle_category_code) REFERENCES fleet.vehicle_categories (code),
  CONSTRAINT rides_route_version_fkey FOREIGN KEY (route_version_id) REFERENCES geo.route_versions (id),
  CONSTRAINT rides_schedule_fkey FOREIGN KEY (schedule_id) REFERENCES ride.recurring_schedules (id),
  -- ★ idempotent generation: one ride per schedule and day, also after it was cancelled
  CONSTRAINT rides_schedule_occurrence_key UNIQUE (schedule_id, occurrence_date),
  CONSTRAINT rides_occurrence_check CHECK ((schedule_id IS NULL) = (occurrence_date IS NULL)),
  CONSTRAINT rides_direction_check CHECK (route_direction_type IN ('OUTBOUND', 'RETURN', 'OTHER')),
  CONSTRAINT rides_status_check CHECK (status IN ('DRAFT', 'PUBLISHED', 'READY_TO_DEPART', 'IN_PROGRESS', 'COMPLETED',
    'CANCELLED', 'NOT_OPERATED')),
  CONSTRAINT rides_times_check CHECK (arrival_at >= departure_at AND booking_cutoff_at <= departure_at),
  CONSTRAINT rides_seats_check CHECK (seats_total > 0),
  CONSTRAINT rides_fare_check CHECK (full_route_fare_minor >= 0),
  CONSTRAINT rides_payment_check CHECK (cash_allowed OR digital_allowed),
  CONSTRAINT rides_commitment_check CHECK (departure_commitment IN ('GUARANTEED', 'CONDITIONAL')),
  -- ★ a condition and its deadline exist exactly when the departure is conditional
  CONSTRAINT rides_condition_check CHECK (CASE departure_commitment
    WHEN 'CONDITIONAL' THEN (min_passengers IS NOT NULL OR min_journey_revenue_minor IS NOT NULL)
      AND conditional_deadline_at IS NOT NULL AND conditional_deadline_at <= departure_at
    ELSE min_passengers IS NULL AND min_journey_revenue_minor IS NULL AND conditional_deadline_at IS NULL END),
  CONSTRAINT rides_condition_values_check CHECK (min_passengers > 0 AND min_journey_revenue_minor > 0),
  CONSTRAINT rides_published_check CHECK (status = 'DRAFT' OR published_at IS NOT NULL),
  CONSTRAINT rides_cancelled_check CHECK (status <> 'CANCELLED' OR (cancelled_at IS NOT NULL AND cancel_reason IS NOT NULL))
);
CREATE INDEX rides_bookable_idx ON ride.rides (departure_at) WHERE status IN ('PUBLISHED', 'READY_TO_DEPART');
CREATE INDEX rides_en_route_idx ON ride.rides (route_version_id) WHERE status = 'IN_PROGRESS' AND en_route_booking_enabled;
CREATE INDEX rides_driver_idx ON ride.rides (driver_id, departure_at, id);
CREATE INDEX rides_route_idx ON ride.rides (route_version_id, status);
CREATE INDEX rides_vehicle_active_idx ON ride.rides (vehicle_id, departure_at)
  WHERE status IN ('PUBLISHED', 'READY_TO_DEPART', 'IN_PROGRESS');

-- Where this ride collects and drops off. Application rule: an initial collection pickup and a drop-off after it.
CREATE TABLE ride.ride_service_locations (
  ride_id               uuid    NOT NULL,
  place_id              uuid    NOT NULL,
  pickup_enabled        boolean NOT NULL DEFAULT false,
  dropoff_enabled       boolean NOT NULL DEFAULT false,
  is_initial_collection boolean NOT NULL DEFAULT false,
  source                text    NOT NULL DEFAULT 'DRIVER',
  CONSTRAINT ride_service_locations_pkey PRIMARY KEY (ride_id, place_id),
  CONSTRAINT ride_service_locations_ride_fkey FOREIGN KEY (ride_id) REFERENCES ride.rides (id),
  CONSTRAINT ride_service_locations_place_fkey FOREIGN KEY (place_id) REFERENCES geo.places (id),
  CONSTRAINT ride_service_locations_source_check CHECK (source IN ('DRIVER', 'ROUTE_DEFAULT', 'OPERATIONS')),
  CONSTRAINT ride_service_locations_use_check CHECK (pickup_enabled OR dropoff_enabled),
  CONSTRAINT ride_service_locations_collection_check CHECK (NOT is_initial_collection OR pickup_enabled)
);
CREATE INDEX ride_service_locations_place_idx ON ride.ride_service_locations (place_id, pickup_enabled);

-- Every location of the route version, in order, with planned times.
CREATE TABLE ride.ride_stops (
  ride_id              uuid        NOT NULL,
  seq                  smallint    NOT NULL,                 -- the route location's seq, from 0
  place_id             uuid        NOT NULL,
  offset_m             int         NOT NULL,
  planned_arrival_at   timestamptz NOT NULL,
  planned_departure_at timestamptz NOT NULL,
  pickup_allowed       boolean     NOT NULL,                 -- what the route allows; the ride's choice is in ride_service_locations
  dropoff_allowed      boolean     NOT NULL,
  arrived_at           timestamptz,
  departed_at          timestamptz,
  CONSTRAINT ride_stops_pkey PRIMARY KEY (ride_id, seq),
  CONSTRAINT ride_stops_ride_fkey FOREIGN KEY (ride_id) REFERENCES ride.rides (id),
  CONSTRAINT ride_stops_place_fkey FOREIGN KEY (place_id) REFERENCES geo.places (id),
  CONSTRAINT ride_stops_place_key UNIQUE (ride_id, place_id),
  CONSTRAINT ride_stops_use_check CHECK (pickup_allowed OR dropoff_allowed),
  CONSTRAINT ride_stops_times_check CHECK (planned_departure_at >= planned_arrival_at)
);
CREATE INDEX ride_stops_search_idx ON ride.ride_stops (place_id, planned_departure_at);

-- ★ The authoritative seat inventory: one row per pair of consecutive stops. There is no journey-level counter.
CREATE TABLE ride.ride_segments (
  ride_id        uuid     NOT NULL,
  seq            smallint NOT NULL,                          -- equals start_seq
  start_seq      smallint NOT NULL,
  end_seq        smallint NOT NULL,
  start_place_id uuid     NOT NULL,
  end_place_id   uuid     NOT NULL,
  start_offset_m int      NOT NULL,
  end_offset_m   int      NOT NULL,
  capacity_seats smallint NOT NULL,
  seats_reserved smallint NOT NULL DEFAULT 0,
  version        int      NOT NULL DEFAULT 0,
  CONSTRAINT ride_segments_pkey PRIMARY KEY (ride_id, seq),
  CONSTRAINT ride_segments_start_fkey FOREIGN KEY (ride_id, start_seq) REFERENCES ride.ride_stops (ride_id, seq),
  CONSTRAINT ride_segments_end_fkey FOREIGN KEY (ride_id, end_seq) REFERENCES ride.ride_stops (ride_id, seq),
  CONSTRAINT ride_segments_seq_check CHECK (seq = start_seq AND end_seq = start_seq + 1),
  -- Two stops a few metres apart can share an offset (geo.route_locations.offset_m never decreases, but may repeat).
  CONSTRAINT ride_segments_offsets_check CHECK (end_offset_m >= start_offset_m),
  CONSTRAINT ride_segments_capacity_check CHECK (capacity_seats > 0),
  CONSTRAINT ride_segments_reserved_check CHECK (seats_reserved BETWEEN 0 AND capacity_seats) -- ★ never overbook a section
);

CREATE TABLE ride.ride_status_history (
  id             uuid        NOT NULL,
  ride_id        uuid        NOT NULL,
  from_status    text,                                       -- NULL when the ride was created
  to_status      text        NOT NULL,
  reason         text,
  actor_type     text        NOT NULL,
  actor_id       uuid,
  correlation_id text,
  at             timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT ride_status_history_pkey PRIMARY KEY (id),
  CONSTRAINT ride_status_history_ride_fkey FOREIGN KEY (ride_id) REFERENCES ride.rides (id),
  CONSTRAINT ride_status_history_actor_type_check CHECK (actor_type IN ('DRIVER', 'PASSENGER', 'STAFF', 'SYSTEM')),
  CONSTRAINT ride_status_history_actor_check CHECK ((actor_type = 'SYSTEM') = (actor_id IS NULL))
);
CREATE INDEX ride_status_history_ride_idx ON ride.ride_status_history (ride_id, at);
