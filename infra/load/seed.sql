-- A city at the size of the pilot, times what is worth testing (technical design §23): 600 drivers, 10,000 passengers,
-- 120 routes, 2,000 rides a day for a month back and a week ahead, 500 of them on the road right now.
-- Runs on an empty database that the API has migrated (run.sh). Ids are made from names, so every run is the same city.
\set ON_ERROR_STOP on
SET synchronous_commit = off;
-- Foreign keys are not checked row by row: that would take minutes. The rows are right by construction.
SET session_replication_role = replica;
SET work_mem = '256MB';
SELECT setseed(0.42) \g /dev/null

CREATE FUNCTION pg_temp.uid(name text) RETURNS uuid LANGUAGE sql IMMUTABLE AS $$ SELECT md5(name)::uuid $$;

-- ------------------------------------------------------------------------------------------------ people and cars
INSERT INTO identity.users (id, phone_e164, first_name, last_name, preferred_language)
SELECT pg_temp.uid('p' || n), '+25191' || lpad(n::text, 7, '0'), 'Passenger', 'No ' || n, 'en' FROM generate_series(1, 10000) n
UNION ALL
SELECT pg_temp.uid('d' || n), '+25192' || lpad(n::text, 7, '0'), 'Driver', 'No ' || n, 'en' FROM generate_series(1, 600) n;

INSERT INTO driver.driver_profiles (user_id, operator_type, verification_status, first_name, last_name, licence_grade,
  submitted_at, approved_at)
SELECT pg_temp.uid('d' || n), 'LICENSED_RIDE_HAILING_CAR', 'APPROVED', 'Driver', 'No ' || n, '3', now(), now()
FROM generate_series(1, 600) n;

INSERT INTO fleet.vehicles (id, category_code, plate_code, plate_region, plate_number, make, model, colour_en, model_year,
  approved_passenger_seats, status, registered_by, created_at, details_changed_at)
SELECT pg_temp.uid('v' || n), 'CAR', '3', 'AA', 'L' || lpad(n::text, 5, '0'), 'Toyota', 'Corolla', 'White', 2018, 4, 'APPROVED',
  pg_temp.uid('d' || n), now() - interval '40 days', now() - interval '40 days'
FROM generate_series(1, 600) n;

INSERT INTO fleet.driver_vehicle_authorisations (driver_id, vehicle_id, relation, valid_from)
SELECT pg_temp.uid('d' || n), pg_temp.uid('v' || n), 'OWNER', '2020-01-01' FROM generate_series(1, 600) n;

INSERT INTO driver.verification_documents (id, owner_type, owner_id, uploaded_by, document_type, storage_key, content_type,
  size_bytes, expires_on, status, submitted_at, reviewed_at, reviewed_by)
SELECT pg_temp.uid('doc' || n || type), kind, pg_temp.uid(owner || n), pg_temp.uid('d' || n), type, 'documents/load/' || n || type,
  'image/jpeg', 2048, '2099-01-01', 'APPROVED', now(), now(), (SELECT id FROM identity.staff_users ORDER BY email LIMIT 1)
FROM generate_series(1, 600) n, (VALUES ('DRIVER', 'd', 'PHOTO'), ('DRIVER', 'd', 'NATIONAL_ID'), ('DRIVER', 'd', 'DRIVING_LICENCE'),
  ('DRIVER', 'd', 'OPERATING_LICENCE'), ('VEHICLE', 'v', 'LIBRE'), ('VEHICLE', 'v', 'BOLO_INSPECTION'),
  ('VEHICLE', 'v', 'THIRD_PARTY_INSURANCE'), ('VEHICLE', 'v', 'VEHICLE_PHOTO')) t (kind, owner, type);

-- ------------------------------------------------------------------------------------------------ places and routes
INSERT INTO geo.places (id, place_type, name_en, name_am, location, pickup_allowed, dropoff_allowed, stop_compliance_checked_at)
SELECT pg_temp.uid('place' || n), 'STOP', 'Load stop ' || n, 'ፌርማታ ' || n,
  ST_SetSRID(ST_MakePoint(38.68 + ((n - 1) % 20) * 0.011 + random() * 0.004, 8.92 + ((n - 1) / 20) * 0.008 + random() * 0.003),
    4326)::geography, true, true, now()
FROM generate_series(1, 400) n;

-- 60 lines between two far places, each over the places nearest to 10 points on the way, and each in both directions.
CREATE TEMP TABLE line AS
WITH ends AS (
  SELECT n, a.location::geometry AS a, b.location::geometry AS b
  FROM generate_series(1, 60) n
  CROSS JOIN LATERAL (SELECT location FROM geo.places WHERE name_en LIKE 'Load stop%' ORDER BY md5('a' || n || id) LIMIT 1) a
  CROSS JOIN LATERAL (SELECT location FROM geo.places p WHERE name_en LIKE 'Load stop%'
    AND ST_Distance(p.location, a.location) BETWEEN 9000 AND 20000 ORDER BY md5('b' || n || id) LIMIT 1) b
), near AS (
  SELECT DISTINCT ON (n, p.id) n, i, p.id, p.location
  FROM ends, generate_series(0, 9) i, LATERAL (SELECT id, location FROM geo.places WHERE name_en LIKE 'Load stop%'
    ORDER BY location <-> ST_LineInterpolatePoint(ST_MakeLine(a, b), i / 9.0)::geography LIMIT 1) p
  ORDER BY n, p.id, i
), directed AS (
  SELECT n * 2 - 1 AS route, i, id, location FROM near UNION ALL SELECT n * 2, -i, id, location FROM near
), stepped AS (
  SELECT *, (row_number() OVER w - 1)::int AS seq,
    coalesce(ST_Distance(location, lag(location) OVER w), 0) AS step FROM directed WINDOW w AS (PARTITION BY route ORDER BY i)
)
SELECT route, seq, id AS place_id, location::geometry AS point,
  round(sum(step) OVER (PARTITION BY route ORDER BY seq))::int AS offset_m FROM stepped;

INSERT INTO geo.routes (id, code, name_en, name_am, direction_type, status)
SELECT pg_temp.uid('route' || n), 'LOAD-' || n, 'Load route ' || n, 'መስመር ' || n,
  CASE WHEN n % 2 = 1 THEN 'OUTBOUND' ELSE 'RETURN' END, 'ACTIVE' FROM generate_series(1, 120) n;

INSERT INTO geo.route_versions (id, route_id, version, geometry, distance_m, typical_duration_s, routing_source, effective_from)
SELECT pg_temp.uid('version' || route), pg_temp.uid('route' || route), 1, ST_MakeLine(point ORDER BY seq), max(offset_m),
  max(offset_m) / 6, 'STRAIGHT_LINE', now() - interval '60 days' FROM line GROUP BY route;

INSERT INTO geo.route_locations (route_version_id, seq, place_id, offset_m, typical_offset_s, pickup_allowed, dropoff_allowed)
SELECT pg_temp.uid('version' || route), seq, place_id, offset_m, offset_m / 6, seq < max(seq) OVER (PARTITION BY route), seq > 0
FROM line;

-- ------------------------------------------------------------------------------------------------ rides
-- kind: 'road' left up to 25 minutes ago, 'today' leaves within 12 hours and most of them soon, then the week and the past.
CREATE TEMP TABLE plan AS
SELECT *, 1 + (hashtext(name) & 2147483647) % 120 AS route FROM (
  SELECT 'road' || n AS name, 'road' AS kind, n AS driver, now() - (1 + random() * 24) * interval '1 minute' AS departs
  FROM generate_series(1, 500) n
  UNION ALL
  SELECT 'today' || n, 'today', 1 + n % 600, now() + interval '20 minutes' + power(random(), 2) * interval '12 hours'
  FROM generate_series(1, 1500) n
  UNION ALL
  SELECT 'week' || day || '-' || n, 'week', 1 + n % 600, date_trunc('day', now()) + day * interval '1 day'
    + interval '3 hours' + random() * interval '14 hours'
  FROM generate_series(1, 6) day, generate_series(1, 2000) n
  UNION ALL
  SELECT 'past' || day || '-' || n, 'past', 1 + n % 600, date_trunc('day', now()) - day * interval '1 day'
    + interval '3 hours' + random() * interval '14 hours'
  FROM generate_series(1, 30) day, generate_series(1, 2000) n) r;

INSERT INTO ride.rides (id, driver_id, vehicle_id, vehicle_category_code, route_version_id, route_direction_type, status,
  departure_at, arrival_at, booking_cutoff_at, seats_total, full_route_fare_minor, cash_allowed, digital_allowed, published_at,
  ready_at, started_at, completed_at)
SELECT pg_temp.uid(name), pg_temp.uid('d' || driver), pg_temp.uid('v' || driver), 'CAR', v.id,
  CASE WHEN route % 2 = 1 THEN 'OUTBOUND' ELSE 'RETURN' END,
  CASE kind WHEN 'road' THEN 'IN_PROGRESS' WHEN 'past' THEN 'COMPLETED' ELSE 'PUBLISHED' END,
  departs, departs + v.typical_duration_s * interval '1 second', departs - interval '10 minutes', 4, 10000, true, false,
  departs - interval '2 days', CASE WHEN kind IN ('road', 'past') THEN departs - interval '10 minutes' END,
  CASE WHEN kind IN ('road', 'past') THEN departs END,
  CASE WHEN kind = 'past' THEN departs + v.typical_duration_s * interval '1 second' END
FROM plan JOIN geo.route_versions v ON v.id = pg_temp.uid('version' || route);

INSERT INTO ride.ride_stops (ride_id, seq, place_id, offset_m, planned_arrival_at, planned_departure_at, pickup_allowed,
  dropoff_allowed, arrived_at, departed_at)
SELECT r.id, l.seq, l.place_id, l.offset_m, t.at, t.at, l.pickup_allowed, l.dropoff_allowed,
  CASE WHEN r.started_at IS NOT NULL AND t.at <= now() THEN t.at END, CASE WHEN r.started_at IS NOT NULL AND t.at <= now() THEN t.at END
FROM ride.rides r JOIN geo.route_locations l ON l.route_version_id = r.route_version_id
CROSS JOIN LATERAL (SELECT r.departure_at + l.typical_offset_s * interval '1 second' AS at) t;

INSERT INTO ride.ride_service_locations (ride_id, place_id, pickup_enabled, dropoff_enabled, is_initial_collection, source)
SELECT ride_id, place_id, pickup_allowed, dropoff_allowed, seq = 0, 'ROUTE_DEFAULT' FROM ride.ride_stops;

INSERT INTO ride.ride_segments (ride_id, seq, start_seq, end_seq, start_place_id, end_place_id, start_offset_m, end_offset_m,
  capacity_seats)
SELECT a.ride_id, a.seq, a.seq, b.seq, a.place_id, b.place_id, a.offset_m, b.offset_m, 4
FROM ride.ride_stops a JOIN ride.ride_stops b ON b.ride_id = a.ride_id AND b.seq = a.seq + 1;

INSERT INTO ride.ride_positions (ride_id, recorded_at, location, offset_m, offset_at)
SELECT r.id, now(), ST_LineInterpolatePoint(v.geometry, share)::geography, (share * v.distance_m)::int, now()
FROM ride.rides r JOIN geo.route_versions v ON v.id = r.route_version_id
CROSS JOIN LATERAL (SELECT least(1, extract(epoch FROM now() - r.departure_at) / v.typical_duration_s) AS share) s
WHERE r.status = 'IN_PROGRESS';

-- ------------------------------------------------------------------------------------------------ bookings
-- Two on every ride of the road and of the past, one on two of three that are to come; passengers 1 to 5,000.
ANALYZE plan, ride.rides, ride.ride_stops, ride.ride_segments;
CREATE TEMP TABLE booked AS
SELECT pg_temp.uid('b' || name || n) AS id, pg_temp.uid(name) AS ride_id, kind, name, n,
  pg_temp.uid('p' || 1 + (hashtext(name || n) & 2147483647) % 5000) AS passenger, r.departure_at, last.seq AS last,
  last.offset_m, last.planned_arrival_at AS arrives, first.place_id AS from_place, last.place_id AS to_place, v.route_id
FROM plan CROSS JOIN generate_series(1, 2) n JOIN ride.rides r ON r.id = pg_temp.uid(name)
JOIN geo.route_versions v ON v.id = r.route_version_id
JOIN ride.ride_stops first ON first.ride_id = r.id AND first.seq = 0
JOIN LATERAL (SELECT * FROM ride.ride_stops s WHERE s.ride_id = r.id ORDER BY seq DESC LIMIT 1) last ON true
WHERE kind IN ('road', 'past') OR n = 1 AND hashtext(name) % 3 <> 0;
ANALYZE booked;
DELETE FROM booked a USING booked b WHERE a.ride_id = b.ride_id AND a.passenger = b.passenger AND a.n > b.n;

INSERT INTO pricing.fare_quotes (id, context, ride_id, passenger_user_id, route_id, direction_type, vehicle_category_code,
  from_place_id, to_place_id, distance_m, duration_s, pickup_at, seats, fare_per_seat_minor, fare_total_minor,
  passenger_payable_minor, lines, fare_rule_ref, commission_rule_id, commission_rate_bps, commission_minor, expires_at, created_at)
SELECT pg_temp.uid('q' || b.id), 'RIDE', ride_id, passenger, route_id, 'OUTBOUND', 'CAR', from_place, to_place, offset_m,
  offset_m / 6, departure_at, 1, 10000, 10000, 10000, '[]', '{}', c.id, 1000, 1000, now(), now() - interval '10 minutes'
FROM booked b, (SELECT id FROM pricing.commission_rules WHERE scope_type = 'GLOBAL' AND status = 'ACTIVE' LIMIT 1) c;

INSERT INTO booking.bookings (id, code, ride_id, booker_user_id, status, participation_type, seats, pickup_seq, dropoff_seq,
  pickup_place_id, dropoff_place_id, pickup_route_offset_m, dropoff_route_offset_m, pickup_at, dropoff_at, source, fare_quote_id,
  fare_per_seat_minor, fare_total_minor, passenger_payable_minor, commission_rule_id, commission_rate_bps, commission_minor,
  payment_method, payment_status, cash_collection_status, boarding_pin_enc, policy_versions, confirmed_at, boarded_at,
  boarding_method, dropped_off_at)
SELECT b.id, 'L' || upper(substr(md5(b.id::text), 1, 11)), b.ride_id, b.passenger,
  CASE kind WHEN 'road' THEN 'BOARDED' WHEN 'past' THEN 'COMPLETED' ELSE 'CONFIRMED' END, 'ADVANCE', 1, 0, last, from_place,
  to_place, 0, offset_m, departure_at, arrives, 'BROWSE', pg_temp.uid('q' || b.id), 10000, 10000, 10000, q.commission_rule_id, 1000,
  1000, 'CASH', 'NOT_REQUIRED', CASE WHEN kind = 'past' THEN 'COLLECTED' ELSE 'PENDING' END, '\x00',
  '{"cancellation": {"version": 1, "feePercent": 50, "freeUntilMinutes": 60}}', departure_at - interval '1 day',
  CASE WHEN kind IN ('road', 'past') THEN departure_at END, CASE WHEN kind IN ('road', 'past') THEN 'PIN' END,
  CASE WHEN kind = 'past' THEN arrives END
FROM booked b JOIN pricing.fare_quotes q ON q.id = pg_temp.uid('q' || b.id);

INSERT INTO booking.booking_segment_allocations (booking_id, ride_id, segment_seq, seats)
SELECT b.id, b.ride_id, s.seq, 1 FROM booked b JOIN ride.ride_segments s ON s.ride_id = b.ride_id;

UPDATE ride.ride_segments s SET seats_reserved = b.seats
FROM (SELECT ride_id, count(*) AS seats FROM booked GROUP BY ride_id) b WHERE b.ride_id = s.ride_id;

ANALYZE;
