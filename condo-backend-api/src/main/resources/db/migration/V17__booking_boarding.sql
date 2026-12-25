-- Boarding, no-show, cash and drop-off as the driver records them, and joining a ride on its way (database design §8,
-- technical design §8.2, §8.3).

ALTER TABLE booking.bookings
  ADD COLUMN boarded_at       timestamptz,                   -- by the driver's phone
  ADD COLUMN boarding_method  text,
  ADD COLUMN boarding_offline boolean,                       -- recorded without a connection and sent later
  ADD COLUMN dropped_off_at   timestamptz,                   -- by the driver's phone, or when the ride was completed
  ADD COLUMN cash_recorded_at timestamptz,                   -- when the driver last said whether the cash was paid
  ADD CONSTRAINT bookings_boarding_method_check CHECK (boarding_method IN ('PIN', 'QR', 'MANUAL')),
  ADD CONSTRAINT bookings_boarded_check CHECK ((boarded_at IS NULL) = (boarding_method IS NULL)
    AND (status NOT IN ('BOARDED', 'COMPLETED') OR boarded_at IS NOT NULL)),
  ADD CONSTRAINT bookings_completed_check CHECK ((status = 'COMPLETED') = (dropped_off_at IS NOT NULL)),
  -- ★ commission is settled on what the driver recorded: nobody's trip ends with the cash question open
  ADD CONSTRAINT bookings_completed_cash_check CHECK (status <> 'COMPLETED' OR cash_collection_status <> 'PENDING');

COMMENT ON COLUMN booking.bookings.pickup_at IS 'Planned; for EN_ROUTE the estimate when the passenger asked. dropoff_at likewise';

-- ★ one request to join per passenger and ride, whatever became of it
CREATE UNIQUE INDEX bookings_one_en_route_per_ride ON booking.bookings (ride_id, booker_user_id)
  WHERE participation_type = 'EN_ROUTE';
-- The manifest and the driver's requests
CREATE INDEX bookings_ride_idx ON booking.bookings (ride_id, status);

-- What the driver's phone reported, online or replayed later. The id comes from the phone and is the idempotency key:
-- an event is decided once, and a repetition gets the same answer.
CREATE TABLE booking.driver_ride_events (
  event_id           uuid        NOT NULL,
  ride_id            uuid        NOT NULL,
  driver_id          uuid        NOT NULL,
  booking_id         uuid,                                   -- NULL for stops, and when the ride has no such booking
  type               text        NOT NULL,
  -- Keyed hash (FieldCipher) of what was reported, WITHOUT the PIN or QR code, to notice an id used for something else.
  content_hash       text        NOT NULL,
  device_recorded_at timestamptz,                            -- NULL when it was implausible
  offline            boolean     NOT NULL,
  result             text        NOT NULL,
  code               text,                                   -- why it was rejected
  flag               text,                                   -- applied, but somebody should look at it
  received_at        timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT driver_ride_events_pkey PRIMARY KEY (event_id),
  CONSTRAINT driver_ride_events_ride_fkey FOREIGN KEY (ride_id) REFERENCES ride.rides (id),
  CONSTRAINT driver_ride_events_driver_fkey FOREIGN KEY (driver_id) REFERENCES identity.users (id),
  CONSTRAINT driver_ride_events_booking_fkey FOREIGN KEY (booking_id, ride_id) REFERENCES booking.bookings (id, ride_id),
  CONSTRAINT driver_ride_events_type_check CHECK (type IN ('ARRIVED_AT_STOP', 'DEPARTED_STOP', 'BOARDED', 'NO_SHOW',
    'CASH_COLLECTED', 'CASH_NOT_COLLECTED', 'DROPPED_OFF')),
  CONSTRAINT driver_ride_events_result_check CHECK (result IN ('APPLIED', 'REJECTED')),
  CONSTRAINT driver_ride_events_code_check CHECK ((result = 'REJECTED') = (code IS NOT NULL)),
  CONSTRAINT driver_ride_events_flag_check CHECK (flag IN ('FAR_FROM_STOP', 'NO_LOCATION', 'ARRIVAL_NOT_RECORDED'))
);
CREATE INDEX driver_ride_events_ride_idx ON booking.driver_ride_events (ride_id, received_at);
-- Counts wrong codes per booking
CREATE INDEX driver_ride_events_booking_idx ON booking.driver_ride_events (booking_id, code);
