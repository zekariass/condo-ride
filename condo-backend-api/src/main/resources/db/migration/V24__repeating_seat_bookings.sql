-- Repeating seat bookings (database design §8, technical design §10.4).

-- A seat repeated on a driver's schedule. Every change takes the passenger's lock first, so no lock on this row is needed.
CREATE TABLE booking.recurring_seat_bookings (
  id                    uuid        NOT NULL,
  passenger_user_id     uuid        NOT NULL,
  schedule_id           uuid        NOT NULL,
  days_of_week          smallint    NOT NULL,                -- bit 0 = Monday … bit 6 = Sunday
  seats                 smallint    NOT NULL,
  pickup_place_id       uuid        NOT NULL,                -- places, not sequences: a new route version may renumber
  dropoff_place_id      uuid        NOT NULL,
  payment_method        text        NOT NULL,
  agreed_departure_time time        NOT NULL,                -- the ride's, in Addis Ababa
  agreed_payable_minor  bigint      NOT NULL,                -- the highest price of one day, all seats
  currency              char(3)     NOT NULL,
  status                text        NOT NULL,
  pause_reason          text,
  end_reason            text,
  consecutive_no_shows  smallint    NOT NULL DEFAULT 0,
  valid_from            date        NOT NULL,
  valid_until           date,                                -- last day, inclusive
  created_at            timestamptz NOT NULL DEFAULT now(),
  updated_at            timestamptz NOT NULL DEFAULT now(),
  version               int         NOT NULL DEFAULT 0,
  CONSTRAINT recurring_seat_bookings_pkey PRIMARY KEY (id),
  CONSTRAINT recurring_seat_bookings_passenger_fkey FOREIGN KEY (passenger_user_id) REFERENCES identity.users (id),
  CONSTRAINT recurring_seat_bookings_schedule_fkey FOREIGN KEY (schedule_id) REFERENCES ride.recurring_schedules (id),
  CONSTRAINT recurring_seat_bookings_pickup_fkey FOREIGN KEY (pickup_place_id) REFERENCES geo.places (id),
  CONSTRAINT recurring_seat_bookings_dropoff_fkey FOREIGN KEY (dropoff_place_id) REFERENCES geo.places (id),
  CONSTRAINT recurring_seat_bookings_days_check CHECK (days_of_week BETWEEN 1 AND 127),
  CONSTRAINT recurring_seat_bookings_seats_check CHECK (seats > 0),
  CONSTRAINT recurring_seat_bookings_ends_check CHECK (pickup_place_id <> dropoff_place_id),
  CONSTRAINT recurring_seat_bookings_payment_method_check CHECK (payment_method IN ('CASH', 'GATEWAY', 'WALLET')),
  CONSTRAINT recurring_seat_bookings_payable_check CHECK (agreed_payable_minor >= 0),
  CONSTRAINT recurring_seat_bookings_status_check CHECK (status IN ('ACTIVE', 'PAUSED', 'ENDED')),
  CONSTRAINT recurring_seat_bookings_pause_reason_check CHECK (pause_reason IN ('PASSENGER', 'NO_SHOWS', 'TIME_CHANGED',
    'FARE_CHANGED')),
  CONSTRAINT recurring_seat_bookings_end_reason_check CHECK (end_reason IN ('PASSENGER', 'DRIVER', 'EXPIRED')),
  CONSTRAINT recurring_seat_bookings_paused_check CHECK ((status = 'PAUSED') = (pause_reason IS NOT NULL)),
  CONSTRAINT recurring_seat_bookings_ended_check CHECK ((status = 'ENDED') = (end_reason IS NOT NULL)),
  CONSTRAINT recurring_seat_bookings_no_shows_check CHECK (consecutive_no_shows >= 0),
  CONSTRAINT recurring_seat_bookings_validity_check CHECK (valid_until >= valid_from)
);
-- ★ once per passenger and schedule
CREATE UNIQUE INDEX recurring_seat_bookings_one_per_schedule ON booking.recurring_seat_bookings (passenger_user_id, schedule_id)
  WHERE status <> 'ENDED';
CREATE INDEX recurring_seat_bookings_schedule_idx ON booking.recurring_seat_bookings (schedule_id) WHERE status <> 'ENDED';

-- Days without a booking, and why. A booked day has no row here.
CREATE TABLE booking.recurring_seat_booking_days (
  recurring_seat_booking_id uuid        NOT NULL,
  occurrence_date           date        NOT NULL,            -- the ride's day in Addis Ababa
  status                    text        NOT NULL,            -- SKIPPED: by the passenger. MISSED: tried again until the cutoff
  reason                    text,                            -- MISSED: why
  notified_at               timestamptz,                     -- MISSED: when the passenger was told (once)
  created_at                timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT recurring_seat_booking_days_pkey PRIMARY KEY (recurring_seat_booking_id, occurrence_date),
  CONSTRAINT recurring_seat_booking_days_booking_fkey FOREIGN KEY (recurring_seat_booking_id)
    REFERENCES booking.recurring_seat_bookings (id),
  CONSTRAINT recurring_seat_booking_days_status_check CHECK (status IN ('SKIPPED', 'MISSED')),
  CONSTRAINT recurring_seat_booking_days_reason_check CHECK (reason IN ('FULL', 'OVERLAPPING_BOOKING', 'CASH_NOT_AVAILABLE',
    'OTHER_TIME', 'NOT_AVAILABLE')),
  CONSTRAINT recurring_seat_booking_days_missed_check CHECK ((status = 'MISSED') = (reason IS NOT NULL))
);

-- One booking per day: bookings_one_active_per_ride.
ALTER TABLE booking.bookings ADD COLUMN recurring_seat_booking_id uuid,
  ADD CONSTRAINT bookings_recurring_fkey FOREIGN KEY (recurring_seat_booking_id) REFERENCES booking.recurring_seat_bookings (id);
CREATE INDEX bookings_recurring_idx ON booking.bookings (recurring_seat_booking_id, ride_id)
  WHERE recurring_seat_booking_id IS NOT NULL;
