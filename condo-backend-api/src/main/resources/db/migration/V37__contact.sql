-- What a passenger and their driver write to each other (technical design §15.3). One conversation per booking.
-- V36 belongs to the driver photos.

CREATE SCHEMA IF NOT EXISTS contact;

CREATE TABLE contact.messages (
  id           uuid        NOT NULL,
  booking_id   uuid        NOT NULL,
  ride_id      uuid        NOT NULL,
  passenger_id uuid        NOT NULL,
  driver_id    uuid        NOT NULL,
  by_driver    boolean     NOT NULL,                      -- otherwise by the passenger
  text         text        NOT NULL,
  sent_at      timestamptz NOT NULL,
  CONSTRAINT messages_pkey PRIMARY KEY (id),
  CONSTRAINT messages_booking_fkey FOREIGN KEY (booking_id) REFERENCES booking.bookings (id),
  CONSTRAINT messages_ride_fkey FOREIGN KEY (ride_id) REFERENCES ride.rides (id),
  CONSTRAINT messages_passenger_fkey FOREIGN KEY (passenger_id) REFERENCES identity.users (id),
  CONSTRAINT messages_driver_fkey FOREIGN KEY (driver_id) REFERENCES identity.users (id),
  CONSTRAINT messages_text_check CHECK (char_length(text) BETWEEN 1 AND 500)
);
CREATE INDEX messages_booking_idx ON contact.messages (booking_id, sent_at, id);
CREATE INDEX messages_ride_idx ON contact.messages (ride_id);
CREATE INDEX messages_passenger_idx ON contact.messages (passenger_id);
CREATE INDEX messages_driver_idx ON contact.messages (driver_id);
CREATE INDEX messages_sent_idx ON contact.messages (sent_at);     -- the daily purge

-- Up to when each of the two has read the other's messages.
CREATE TABLE contact.reads (
  booking_id   uuid        NOT NULL,
  by_driver    boolean     NOT NULL,
  read_at     timestamptz NOT NULL,
  CONSTRAINT reads_pkey PRIMARY KEY (booking_id, by_driver),
  CONSTRAINT reads_booking_fkey FOREIGN KEY (booking_id) REFERENCES booking.bookings (id)
);
