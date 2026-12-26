-- "Leave now" reminders (technical design §16).

-- NULL: no reminder. Bookings made before this version get what a first booking gets, or every passenger who has
-- already booked would start with the reminder turned off.
ALTER TABLE booking.bookings
  ADD COLUMN walk_minutes      smallint DEFAULT 10,
  ADD COLUMN leave_reminded_at timestamptz,                 -- decided: sent, or too late to be of use
  ADD CONSTRAINT bookings_walk_check CHECK (walk_minutes BETWEEN 0 AND 60);
ALTER TABLE booking.bookings ALTER COLUMN walk_minutes DROP DEFAULT;

-- Who boards when: for the reminders of the next hours and of the next day
CREATE INDEX bookings_boarding_idx ON booking.bookings (pickup_at, id) WHERE status = 'CONFIRMED';
