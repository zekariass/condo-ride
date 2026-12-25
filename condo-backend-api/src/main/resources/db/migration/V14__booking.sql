-- Bookings and the seats they hold (database design §8, technical design §8.2, §10).
-- Columns that nothing uses yet come with the milestone that does: boarding and drop-off (M3c), live ETAs and driver
-- approval details (M3c), exact pins with relocation consent, recurring seat bookings.

CREATE TABLE booking.bookings (
  id                         uuid        NOT NULL,
  code                       text        NOT NULL,           -- short human reference, e.g. CR-7KQ2M
  ride_id                    uuid        NOT NULL,
  booker_user_id             uuid        NOT NULL,
  status                     text        NOT NULL,
  participation_type         text        NOT NULL,
  seats                      smallint    NOT NULL,
  pickup_seq                 smallint    NOT NULL,           -- ride.ride_stops.seq
  dropoff_seq                smallint    NOT NULL,
  pickup_place_id            uuid        NOT NULL,
  dropoff_place_id           uuid        NOT NULL,
  pickup_route_offset_m      int         NOT NULL,
  dropoff_route_offset_m     int         NOT NULL,
  pickup_at                  timestamptz NOT NULL,           -- planned; a published ride keeps its times
  dropoff_at                 timestamptz NOT NULL,           -- with pickup_at: the passenger's time, for the overlap check
  source                     text        NOT NULL,
  search_id                  uuid,                           -- demand.match_searches; no key, searches are purged after 90 days
  -- The quote's amounts are copied: this is what the passenger agreed to, whatever happens to the rules later.
  fare_quote_id              uuid        NOT NULL,
  fare_per_seat_minor        bigint      NOT NULL,
  fare_total_minor           bigint      NOT NULL,           -- the driver's fare and the commission base
  platform_discount_minor    bigint      NOT NULL DEFAULT 0,
  tax_minor                  bigint      NOT NULL DEFAULT 0,
  passenger_payable_minor    bigint      NOT NULL,
  currency                   char(3)     NOT NULL DEFAULT 'ETB',
  commission_rule_id         uuid        NOT NULL,
  commission_rate_bps        int         NOT NULL,
  commission_minor           bigint      NOT NULL,
  payment_method             text        NOT NULL,
  payment_status             text        NOT NULL,
  cash_collection_status     text        NOT NULL DEFAULT 'NOT_APPLICABLE',
  hold_expires_at            timestamptz,
  driver_response_expires_at timestamptz,
  boarding_pin_enc           bytea       NOT NULL,           -- AES-256-GCM (FieldCipher), bound to the booking id
  policy_versions            jsonb       NOT NULL,           -- the policies the passenger booked under, with their values
  cancelled_at               timestamptz,
  cancelled_by_type          text,
  cancel_reason              text,                           -- the passenger's words, or a code when the ride was cancelled
  created_at                 timestamptz NOT NULL DEFAULT now(),
  confirmed_at               timestamptz,
  version                    int         NOT NULL DEFAULT 0,
  CONSTRAINT bookings_pkey PRIMARY KEY (id),
  CONSTRAINT bookings_code_key UNIQUE (code),
  CONSTRAINT bookings_fare_quote_key UNIQUE (fare_quote_id), -- ★ a quote is used once
  CONSTRAINT bookings_id_ride_key UNIQUE (id, ride_id),      -- target of the allocations' key
  CONSTRAINT bookings_ride_fkey FOREIGN KEY (ride_id) REFERENCES ride.rides (id),
  CONSTRAINT bookings_booker_fkey FOREIGN KEY (booker_user_id) REFERENCES identity.users (id),
  CONSTRAINT bookings_pickup_stop_fkey FOREIGN KEY (ride_id, pickup_seq) REFERENCES ride.ride_stops (ride_id, seq),
  CONSTRAINT bookings_dropoff_stop_fkey FOREIGN KEY (ride_id, dropoff_seq) REFERENCES ride.ride_stops (ride_id, seq),
  CONSTRAINT bookings_pickup_place_fkey FOREIGN KEY (pickup_place_id) REFERENCES geo.places (id),
  CONSTRAINT bookings_dropoff_place_fkey FOREIGN KEY (dropoff_place_id) REFERENCES geo.places (id),
  CONSTRAINT bookings_fare_quote_fkey FOREIGN KEY (fare_quote_id) REFERENCES pricing.fare_quotes (id),
  CONSTRAINT bookings_status_check CHECK (status IN ('HELD', 'PENDING_DRIVER_APPROVAL', 'CONFIRMED', 'BOARDED', 'COMPLETED',
    'NO_SHOW', 'CANCELLED', 'EXPIRED', 'REJECTED')),
  CONSTRAINT bookings_participation_check CHECK (participation_type IN ('ADVANCE', 'EN_ROUTE')),
  CONSTRAINT bookings_seats_check CHECK (seats > 0),
  CONSTRAINT bookings_direction_check CHECK (pickup_seq < dropoff_seq), -- ★ forward only
  -- Equal when two stops share an offset (see ride.ride_segments).
  CONSTRAINT bookings_offsets_check CHECK (pickup_route_offset_m <= dropoff_route_offset_m),
  CONSTRAINT bookings_times_check CHECK (pickup_at <= dropoff_at),
  CONSTRAINT bookings_source_check CHECK (source IN ('BROWSE', 'SMART_SEARCH', 'ROUTE_ALERT', 'RECURRING', 'WAITLIST', 'ADMIN')),
  CONSTRAINT bookings_fare_check CHECK (fare_per_seat_minor >= 0 AND fare_total_minor = fare_per_seat_minor * seats),
  CONSTRAINT bookings_payable_check CHECK (platform_discount_minor BETWEEN 0 AND fare_total_minor AND tax_minor >= 0
    AND passenger_payable_minor = fare_total_minor - platform_discount_minor + tax_minor),
  CONSTRAINT bookings_commission_check CHECK (commission_minor BETWEEN 0 AND fare_total_minor),
  CONSTRAINT bookings_payment_method_check CHECK (payment_method IN ('CASH', 'GATEWAY', 'WALLET')),
  CONSTRAINT bookings_payment_status_check CHECK (payment_status IN ('NOT_REQUIRED', 'PENDING', 'PAID', 'PARTIALLY_REFUNDED',
    'REFUNDED', 'FAILED')),
  CONSTRAINT bookings_cash_status_check CHECK (cash_collection_status IN ('NOT_APPLICABLE', 'PENDING', 'COLLECTED',
    'NOT_COLLECTED', 'DISPUTED')),
  CONSTRAINT bookings_cash_check CHECK ((payment_method = 'CASH') = (cash_collection_status <> 'NOT_APPLICABLE')),
  CONSTRAINT bookings_held_check CHECK (status <> 'HELD' OR hold_expires_at IS NOT NULL),
  CONSTRAINT bookings_pending_check CHECK (status <> 'PENDING_DRIVER_APPROVAL' OR driver_response_expires_at IS NOT NULL),
  CONSTRAINT bookings_confirmed_check CHECK (status NOT IN ('CONFIRMED', 'BOARDED', 'COMPLETED', 'NO_SHOW') OR confirmed_at IS NOT NULL),
  CONSTRAINT bookings_cancelled_by_check CHECK (cancelled_by_type IN ('PASSENGER', 'DRIVER', 'SYSTEM', 'STAFF')),
  CONSTRAINT bookings_cancelled_check CHECK ((status = 'CANCELLED') = (cancelled_at IS NOT NULL)
    AND (cancelled_at IS NULL) = (cancelled_by_type IS NULL))
);
-- ★ one active booking per passenger and ride
CREATE UNIQUE INDEX bookings_one_active_per_ride ON booking.bookings (ride_id, booker_user_id)
  WHERE status IN ('HELD', 'PENDING_DRIVER_APPROVAL', 'CONFIRMED', 'BOARDED');
CREATE INDEX bookings_booker_idx ON booking.bookings (booker_user_id, pickup_at, id);
CREATE INDEX bookings_hold_idx ON booking.bookings (hold_expires_at) WHERE status = 'HELD';
CREATE INDEX bookings_driver_response_idx ON booking.bookings (driver_response_expires_at) WHERE status = 'PENDING_DRIVER_APPROVAL';

-- Which seats on which sections a booking holds. The ACTIVE rows of a ride always add up to ride_segments.seats_reserved.
CREATE TABLE booking.booking_segment_allocations (
  booking_id  uuid        NOT NULL,
  ride_id     uuid        NOT NULL,
  segment_seq smallint    NOT NULL,
  seats       smallint    NOT NULL,
  status      text        NOT NULL DEFAULT 'ACTIVE',
  created_at  timestamptz NOT NULL DEFAULT now(),
  released_at timestamptz,
  CONSTRAINT booking_segment_allocations_pkey PRIMARY KEY (booking_id, segment_seq),
  -- ★ the same ride as the booking's
  CONSTRAINT booking_segment_allocations_booking_fkey FOREIGN KEY (booking_id, ride_id) REFERENCES booking.bookings (id, ride_id),
  CONSTRAINT booking_segment_allocations_segment_fkey FOREIGN KEY (ride_id, segment_seq) REFERENCES ride.ride_segments (ride_id, seq),
  CONSTRAINT booking_segment_allocations_seats_check CHECK (seats > 0),
  CONSTRAINT booking_segment_allocations_status_check CHECK (status IN ('ACTIVE', 'RELEASED')),
  CONSTRAINT booking_segment_allocations_released_check CHECK ((status = 'RELEASED') = (released_at IS NOT NULL))
);
CREATE INDEX booking_segment_allocations_active_idx ON booking.booking_segment_allocations (ride_id, segment_seq)
  WHERE status = 'ACTIVE';

-- Names of the travellers of a group booking: optional, nothing writes them yet.
CREATE TABLE booking.booking_travellers (
  booking_id uuid     NOT NULL,
  seq        smallint NOT NULL,
  name       text,
  phone_e164 text,
  is_booker  boolean  NOT NULL,
  CONSTRAINT booking_travellers_pkey PRIMARY KEY (booking_id, seq),
  CONSTRAINT booking_travellers_booking_fkey FOREIGN KEY (booking_id) REFERENCES booking.bookings (id)
);

CREATE TABLE booking.booking_status_history (
  id                 uuid        NOT NULL,
  booking_id         uuid        NOT NULL,
  from_status        text,                                   -- NULL when the booking was created
  to_status          text        NOT NULL,
  reason             text,
  actor_type         text        NOT NULL,
  actor_id           uuid,
  device_recorded_at timestamptz,                            -- offline boarding (M3c)
  correlation_id     text,
  at                 timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT booking_status_history_pkey PRIMARY KEY (id),
  CONSTRAINT booking_status_history_booking_fkey FOREIGN KEY (booking_id) REFERENCES booking.bookings (id),
  CONSTRAINT booking_status_history_actor_type_check CHECK (actor_type IN ('PASSENGER', 'DRIVER', 'STAFF', 'SYSTEM')),
  CONSTRAINT booking_status_history_actor_check CHECK ((actor_type = 'SYSTEM') = (actor_id IS NULL))
);
CREATE INDEX booking_status_history_booking_idx ON booking.booking_status_history (booking_id, at);
