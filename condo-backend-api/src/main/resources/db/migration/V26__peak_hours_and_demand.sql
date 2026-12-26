-- Peak hours of a route and demand per route (database design §4, §9).

-- Without own_peak_hours the usual ones count (condoride.peak-hours.usual), and the table below has no rows for the route.
-- With it and without rows, the route has no peak hours.
ALTER TABLE geo.routes ADD COLUMN own_peak_hours boolean NOT NULL DEFAULT false;

-- Weekly peak hours, in Africa/Addis_Ababa wall-clock time (ISO weekday, Monday = 1).
CREATE TABLE geo.route_peak_windows (
  route_id  uuid     NOT NULL,
  weekday   smallint NOT NULL,
  starts_at time     NOT NULL,
  ends_at   time     NOT NULL,
  CONSTRAINT route_peak_windows_pkey PRIMARY KEY (route_id, weekday, starts_at),
  CONSTRAINT route_peak_windows_route_fkey FOREIGN KEY (route_id) REFERENCES geo.routes (id) ON DELETE CASCADE,
  CONSTRAINT route_peak_windows_weekday_check CHECK (weekday BETWEEN 1 AND 7),
  CONSTRAINT route_peak_windows_order_check CHECK (ends_at > starts_at)
);

-- How many ACTIVE routes went the way of a search when it was made; NULL for searches before this migration.
ALTER TABLE demand.match_searches ADD COLUMN route_count smallint;
CREATE INDEX match_searches_no_route_idx ON demand.match_searches (created_at) WHERE route_count = 0;

-- The routes that went the way of a search, whether or not there was a ride. Purged with it.
CREATE TABLE demand.search_routes (
  search_id         uuid        NOT NULL,
  route_id          uuid        NOT NULL,
  passenger_user_id uuid        NOT NULL,
  seats             smallint    NOT NULL,
  wanted_from       timestamptz NOT NULL,                    -- the window of the search
  wanted_to         timestamptz NOT NULL,
  CONSTRAINT search_routes_pkey PRIMARY KEY (search_id, route_id),
  CONSTRAINT search_routes_search_fkey FOREIGN KEY (search_id) REFERENCES demand.match_searches (id) ON DELETE CASCADE,
  CONSTRAINT search_routes_route_fkey FOREIGN KEY (route_id) REFERENCES geo.routes (id),
  CONSTRAINT search_routes_passenger_fkey FOREIGN KEY (passenger_user_id) REFERENCES identity.users (id),
  CONSTRAINT search_routes_seats_check CHECK (seats > 0),
  CONSTRAINT search_routes_window_check CHECK (wanted_to > wanted_from)
);
CREATE INDEX search_routes_wanted_idx ON demand.search_routes (wanted_to, route_id);
