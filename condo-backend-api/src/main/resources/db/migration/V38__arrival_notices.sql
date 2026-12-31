-- "Your driver is arriving" (technical design §16): told once per booking, or decided that it is of no use.
-- The index bookings_boarding_idx (V25) already finds who boards in the next minutes.
ALTER TABLE booking.bookings
  ADD COLUMN arrival_told_at timestamptz;
