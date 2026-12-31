-- Pickup from the passenger's block, beside the stop (technical design §8.7). The driver offers it per ride or schedule;
-- the passenger pays an amount on top of the fare, once per booking. It is never part of the fare: no commission is
-- taken from it, and the driver keeps all of it.

ALTER TABLE ride.rides
  ADD COLUMN block_pickup_enabled boolean NOT NULL DEFAULT false;
ALTER TABLE ride.recurring_schedules
  ADD COLUMN block_pickup_enabled boolean NOT NULL DEFAULT false;

ALTER TABLE pricing.fare_quotes
  ADD COLUMN pickup_surcharge_minor bigint NOT NULL DEFAULT 0,
  DROP CONSTRAINT fare_quotes_payable_check,
  ADD CONSTRAINT fare_quotes_payable_check CHECK (platform_discount_minor BETWEEN 0 AND fare_total_minor
    AND tax_minor >= 0 AND pickup_surcharge_minor >= 0
    AND passenger_payable_minor = fare_total_minor - platform_discount_minor + tax_minor + pickup_surcharge_minor);

-- pickup_at is the time at the block then, a few minutes before the stop; pickup_seq and pickup_place_id stay the stop.
ALTER TABLE booking.bookings
  ADD COLUMN pickup_surcharge_minor bigint NOT NULL DEFAULT 0,
  ADD COLUMN block_label    text,                            -- as the passenger wrote it, e.g. "Site 2, Blk 14"
  ADD COLUMN block_location geography(Point, 4326),          -- both gone once the passenger's account is erased
  DROP CONSTRAINT bookings_payable_check,
  ADD CONSTRAINT bookings_payable_check CHECK (platform_discount_minor BETWEEN 0 AND fare_total_minor
    AND tax_minor >= 0 AND pickup_surcharge_minor >= 0
    AND passenger_payable_minor = fare_total_minor - platform_discount_minor + tax_minor + pickup_surcharge_minor),
  ADD CONSTRAINT bookings_block_check CHECK ((block_label IS NULL) = (block_location IS NULL)
    AND (block_label IS NULL OR (pickup_surcharge_minor > 0 AND participation_type = 'ADVANCE'))),
  ADD CONSTRAINT bookings_block_label_check CHECK (length(block_label) BETWEEN 1 AND 40);

-- It is the rule 'block_pickup' now. Nothing ever read this flag.
DELETE FROM admin.feature_flags WHERE key = 'doorstep_pickup';

-- What the driver was paid on top of the fares, for collecting passengers at their block.
ALTER TABLE settlement.ride_earnings
  ADD COLUMN pickup_surcharges_minor bigint NOT NULL DEFAULT 0 CHECK (pickup_surcharges_minor >= 0);
