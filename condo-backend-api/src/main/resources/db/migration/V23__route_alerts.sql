-- Saved routes and route alerts (database design §4, §9).

-- A way between two places with days and a time of day; with alerts_enabled it is a route alert.
CREATE TABLE passenger.saved_routes (
  id                   uuid        NOT NULL,
  user_id              uuid        NOT NULL,
  origin_place_id      uuid        NOT NULL,                 -- places, not a route: several routes can serve one way, or none yet
  destination_place_id uuid        NOT NULL,
  days_of_week         smallint    NOT NULL,                 -- bit 0 = Monday … bit 6 = Sunday
  window_start         time        NOT NULL,                 -- the clock in Addis Ababa, both ends included
  window_end           time        NOT NULL,
  seats                smallint    NOT NULL DEFAULT 1,
  max_walk_m           smallint    NOT NULL,
  alerts_enabled       boolean     NOT NULL DEFAULT true,
  created_at           timestamptz NOT NULL DEFAULT now(),
  updated_at           timestamptz NOT NULL DEFAULT now(),
  version              int         NOT NULL DEFAULT 0,
  CONSTRAINT saved_routes_pkey PRIMARY KEY (id),
  CONSTRAINT saved_routes_user_fkey FOREIGN KEY (user_id) REFERENCES identity.users (id),
  CONSTRAINT saved_routes_origin_fkey FOREIGN KEY (origin_place_id) REFERENCES geo.places (id),
  CONSTRAINT saved_routes_destination_fkey FOREIGN KEY (destination_place_id) REFERENCES geo.places (id),
  -- ★ no duplicate alerts
  CONSTRAINT saved_routes_way_key UNIQUE (user_id, origin_place_id, destination_place_id, days_of_week, window_start,
    window_end),
  CONSTRAINT saved_routes_ends_check CHECK (origin_place_id <> destination_place_id),
  CONSTRAINT saved_routes_days_check CHECK (days_of_week BETWEEN 1 AND 127),
  CONSTRAINT saved_routes_window_check CHECK (window_end > window_start),
  CONSTRAINT saved_routes_seats_check CHECK (seats BETWEEN 1 AND 60),
  CONSTRAINT saved_routes_walk_check CHECK (max_walk_m BETWEEN 0 AND 2000)
);
CREATE INDEX saved_routes_alerts_idx ON passenger.saved_routes (origin_place_id, destination_place_id) WHERE alerts_enabled;

-- A ride found for a route alert, whether or not a message was due.
CREATE TABLE demand.route_alert_matches (
  id                uuid        NOT NULL,
  saved_route_id    uuid        NOT NULL,
  ride_id           uuid        NOT NULL,
  schedule_id       uuid,                                    -- the ride's recurring schedule: one message per alert and schedule
  passenger_user_id uuid        NOT NULL,
  departure_at      timestamptz NOT NULL,                    -- at the passenger's pickup; the estimate for a ride on its way
  pickup_place_id   uuid        NOT NULL,
  dropoff_place_id  uuid        NOT NULL,
  matched_at        timestamptz NOT NULL,
  -- SKIPPED: no message, because the schedule was announced before, or the ride did not suit the alert any more.
  -- When seats of such a ride become free it is PENDING again.
  status            text        NOT NULL,
  notified_at       timestamptz,
  CONSTRAINT route_alert_matches_pkey PRIMARY KEY (id),
  CONSTRAINT route_alert_matches_saved_route_fkey FOREIGN KEY (saved_route_id) REFERENCES passenger.saved_routes (id)
    ON DELETE CASCADE,
  CONSTRAINT route_alert_matches_ride_fkey FOREIGN KEY (ride_id) REFERENCES ride.rides (id),
  -- ★ no second message about the same ride
  CONSTRAINT route_alert_matches_ride_key UNIQUE (saved_route_id, ride_id),
  CONSTRAINT route_alert_matches_status_check CHECK (status IN ('PENDING', 'NOTIFIED', 'SKIPPED')),
  CONSTRAINT route_alert_matches_notified_check CHECK ((status = 'NOTIFIED') = (notified_at IS NOT NULL))
);
CREATE INDEX route_alert_matches_pending_idx ON demand.route_alert_matches (matched_at) WHERE status = 'PENDING';
CREATE INDEX route_alert_matches_schedule_idx ON demand.route_alert_matches (saved_route_id, schedule_id);
CREATE INDEX route_alert_matches_ride_idx ON demand.route_alert_matches (ride_id);
