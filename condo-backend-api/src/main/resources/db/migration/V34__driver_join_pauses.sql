-- The switch on the driver's home (Figma D02, technical design §8.3): offline, nobody new can ask to join a ride that
-- is on its way. Published rides stay bookable, and what was booked or asked before stays as it is.
-- A row means offline, so a driver who never touched the switch is online.
CREATE TABLE ride.driver_join_pauses (
  driver_id  uuid        NOT NULL,
  paused_at  timestamptz NOT NULL,
  CONSTRAINT driver_join_pauses_pkey PRIMARY KEY (driver_id),
  CONSTRAINT driver_join_pauses_driver_fkey FOREIGN KEY (driver_id) REFERENCES driver.driver_profiles (user_id)
);
