-- Running a ride: lifecycle, live position and location trail (database design §7, technical design §8.1, §15).

ALTER TABLE ride.rides
  ADD COLUMN ready_at          timestamptz,                  -- boarding opened; locations recorded earlier are ignored
  ADD COLUMN operate_anyway_at timestamptz,                  -- CONDITIONAL: the driver operates whatever the minimum says
  ADD COLUMN condition_met_at  timestamptz,                  -- CONDITIONAL: decided at the deadline; later cancellations change nothing
  ADD COLUMN late_warned_at    timestamptz,                  -- the ride-transitions job warns once before and once after the start
  ADD CONSTRAINT rides_condition_decision_check CHECK (departure_commitment = 'CONDITIONAL'
    OR (operate_anyway_at IS NULL AND condition_met_at IS NULL));

CREATE INDEX rides_departure_idx ON ride.rides (departure_at, id);
CREATE INDEX rides_running_idx ON ride.rides (arrival_at) WHERE status = 'IN_PROGRESS';

-- The latest position of a vehicle, one row per running ride; deleted when the ride ends. A table of its own, so that a
-- position never waits for a booking that holds the ride. No foreign key for the same reason: checking it locks the ride.
CREATE TABLE ride.ride_positions (
  ride_id           uuid        NOT NULL,
  recorded_at       timestamptz NOT NULL,
  location          geography(Point, 4326) NOT NULL,
  heading_deg       smallint,
  offset_m          int         NOT NULL,                    -- along the route, never less than before; 0 until the ride starts
  offset_at         timestamptz,                             -- when the vehicle was last seen on the route line
  -- Driving seconds from the position at legs_from to each stop ahead, computed at most every 30 seconds.
  legs_requested_at timestamptz,
  legs_from         timestamptz,
  legs_stop_seqs    int[],
  legs_drive_s      int[],
  legs_approximate  boolean,                                 -- straight lines, not the road network
  CONSTRAINT ride_positions_pkey PRIMARY KEY (ride_id),
  CONSTRAINT ride_positions_offset_check CHECK (offset_m >= 0),
  CONSTRAINT ride_positions_heading_check CHECK (heading_deg BETWEEN 0 AND 360),
  CONSTRAINT ride_positions_legs_check CHECK (cardinality(legs_stop_seqs) = cardinality(legs_drive_s))
);

-- Where the vehicle was, at most one point per 30 seconds, for 90 days. The monthly partitions are created ahead and
-- dropped by the application (location-partitions job), so that the schema does not depend on the day it was migrated.
CREATE TABLE ride.ride_location_points (
  ride_id     uuid        NOT NULL,
  driver_id   uuid        NOT NULL,
  recorded_at timestamptz NOT NULL,
  location    geography(Point, 4326) NOT NULL,
  speed_mps   real,
  accuracy_m  real,
  CONSTRAINT ride_location_points_pkey PRIMARY KEY (ride_id, recorded_at)
) PARTITION BY RANGE (recorded_at);
