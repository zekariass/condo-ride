-- Geography (database design §6) and vehicle categories (database design §5, owned by the fleet module).
-- Communities, places with bilingual names and trigram-searchable aliases, pickup zones, service areas, and
-- registered routes → immutable versions → ordered route locations with offsets along the route geometry.
-- pg_trgm is created in V1.

-- ---------------------------------------------------------------------------------------------------------------
-- fleet: vehicle categories (reference data, seeded here; not dev data)
-- ---------------------------------------------------------------------------------------------------------------

CREATE TABLE fleet.vehicle_categories (
  code              text     NOT NULL,
  name_en           text     NOT NULL,
  name_am           text     NOT NULL,
  default_max_seats smallint NOT NULL,
  active            boolean  NOT NULL DEFAULT true,
  CONSTRAINT vehicle_categories_pkey PRIMARY KEY (code),
  CONSTRAINT vehicle_categories_code_format CHECK (code ~ '^[A-Z][A-Z0-9_]{1,31}$'),
  CONSTRAINT vehicle_categories_default_max_seats_positive CHECK (default_max_seats > 0)
);

-- Initial configuration from product requirements §9.1 (illustrative, D-03). Seat counts are defaults only:
-- the approved capacity of each vehicle is set by verification.
INSERT INTO fleet.vehicle_categories (code, name_en, name_am, default_max_seats) VALUES
  ('CAR',     'Car',     'መኪና',   4),
  ('MINIVAN', 'Minivan', 'ሚኒቫን',  7),
  ('MINIBUS', 'Minibus', 'ሚኒባስ', 12);

-- ---------------------------------------------------------------------------------------------------------------
-- geo: communities and memberships
-- ---------------------------------------------------------------------------------------------------------------

CREATE TABLE geo.communities (
  id              uuid                   NOT NULL,
  slug            text                   NOT NULL,
  name_en         text                   NOT NULL,
  name_am         text                   NOT NULL,
  subcity         text,
  woreda          text,
  centroid        geography(Point, 4326) NOT NULL,
  boundary        geography(Polygon, 4326),
  status          text                   NOT NULL,
  membership_mode text                   NOT NULL DEFAULT 'OPEN',
  CONSTRAINT communities_pkey PRIMARY KEY (id),
  CONSTRAINT communities_slug_key UNIQUE (slug),
  CONSTRAINT communities_slug_format CHECK (slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
  CONSTRAINT communities_status_check CHECK (status IN ('PLANNED', 'PILOT', 'ACTIVE', 'PAUSED')),
  CONSTRAINT communities_membership_mode_check
    CHECK (membership_mode IN ('OPEN', 'INVITE_CODE', 'ADMIN_APPROVAL', 'RESIDENCY_EVIDENCE'))
);

CREATE TABLE geo.community_memberships (
  community_id uuid        NOT NULL,
  user_id      uuid        NOT NULL,
  status       text        NOT NULL,
  joined_at    timestamptz,
  CONSTRAINT community_memberships_pkey PRIMARY KEY (community_id, user_id),
  CONSTRAINT community_memberships_community_fkey FOREIGN KEY (community_id) REFERENCES geo.communities (id),
  CONSTRAINT community_memberships_user_fkey FOREIGN KEY (user_id) REFERENCES identity.users (id),
  CONSTRAINT community_memberships_status_check CHECK (status IN ('PENDING', 'ACTIVE', 'REJECTED', 'LEFT'))
);
CREATE INDEX community_memberships_user_idx ON geo.community_memberships (user_id);

-- ---------------------------------------------------------------------------------------------------------------
-- geo: places (hubs, landmarks, destinations, stops) and aliases
-- ---------------------------------------------------------------------------------------------------------------

CREATE TABLE geo.places (
  id                         uuid                   NOT NULL,
  place_type                 text                   NOT NULL,
  community_id               uuid,
  name_en                    text                   NOT NULL,
  name_am                    text                   NOT NULL,
  instructions_en            text,
  instructions_am            text,
  subcity                    text,
  woreda                     text,
  location                   geography(Point, 4326) NOT NULL,
  pickup_allowed             boolean                NOT NULL DEFAULT false,
  dropoff_allowed            boolean                NOT NULL DEFAULT true,
  stop_compliance_checked_at timestamptz,
  stop_compliance_checked_by uuid,                                             -- NULL when checked by a system seed
  status                     text                   NOT NULL DEFAULT 'ACTIVE',
  CONSTRAINT places_pkey PRIMARY KEY (id),
  CONSTRAINT places_community_fkey FOREIGN KEY (community_id) REFERENCES geo.communities (id),
  CONSTRAINT places_compliance_checked_by_fkey FOREIGN KEY (stop_compliance_checked_by)
    REFERENCES identity.staff_users (id),
  CONSTRAINT places_place_type_check CHECK (place_type IN ('HUB', 'LANDMARK', 'DESTINATION', 'STOP')),
  CONSTRAINT places_status_check CHECK (status IN ('DRAFT', 'ACTIVE', 'SUSPENDED', 'RETIRED')),
  CONSTRAINT places_pickup_or_dropoff CHECK (pickup_allowed OR dropoff_allowed),
  -- ★ REG-04: no pickup at a place that has not passed the stop compliance check
  CONSTRAINT places_pickup_needs_compliance_check CHECK (NOT pickup_allowed OR stop_compliance_checked_at IS NOT NULL)
);
CREATE INDEX places_location_gist ON geo.places USING gist (location);
CREATE INDEX places_community_idx ON geo.places (community_id);
-- Trigram indexes for place search in English, Amharic (Ethiopic script) and aliases.
CREATE INDEX places_name_en_trgm_idx ON geo.places USING gin (name_en gin_trgm_ops);
CREATE INDEX places_name_am_trgm_idx ON geo.places USING gin (name_am gin_trgm_ops);

CREATE TABLE geo.place_aliases (
  place_id uuid NOT NULL,
  alias    text NOT NULL,
  lang     text NOT NULL,                                                       -- am-Latn = Amharic in Latin letters
  CONSTRAINT place_aliases_pkey PRIMARY KEY (place_id, alias),
  CONSTRAINT place_aliases_place_fkey FOREIGN KEY (place_id) REFERENCES geo.places (id) ON DELETE CASCADE,
  CONSTRAINT place_aliases_lang_check CHECK (lang IN ('en', 'am', 'am-Latn')),
  CONSTRAINT place_aliases_alias_length CHECK (char_length(alias) BETWEEN 1 AND 120)
);
CREATE INDEX place_aliases_alias_trgm_idx ON geo.place_aliases USING gin (alias gin_trgm_ops);

-- ---------------------------------------------------------------------------------------------------------------
-- geo: pickup zones (operational grouping only; the exact place stays authoritative) and service areas
-- ---------------------------------------------------------------------------------------------------------------

CREATE TABLE geo.pickup_zones (
  id           uuid                   NOT NULL,
  community_id uuid,
  name_en      text                   NOT NULL,
  name_am      text                   NOT NULL,
  centroid     geography(Point, 4326) NOT NULL,
  status       text                   NOT NULL DEFAULT 'ACTIVE',
  CONSTRAINT pickup_zones_pkey PRIMARY KEY (id),
  CONSTRAINT pickup_zones_community_fkey FOREIGN KEY (community_id) REFERENCES geo.communities (id),
  CONSTRAINT pickup_zones_status_check CHECK (status IN ('DRAFT', 'ACTIVE', 'SUSPENDED', 'RETIRED'))
);
CREATE INDEX pickup_zones_community_idx ON geo.pickup_zones (community_id);

CREATE TABLE geo.pickup_zone_places (
  zone_id  uuid NOT NULL,
  place_id uuid NOT NULL,
  CONSTRAINT pickup_zone_places_pkey PRIMARY KEY (zone_id, place_id),
  CONSTRAINT pickup_zone_places_zone_fkey FOREIGN KEY (zone_id) REFERENCES geo.pickup_zones (id) ON DELETE CASCADE,
  CONSTRAINT pickup_zone_places_place_fkey FOREIGN KEY (place_id) REFERENCES geo.places (id)
);
CREATE INDEX pickup_zone_places_place_idx ON geo.pickup_zone_places (place_id);

CREATE TABLE geo.service_areas (
  id       uuid                        NOT NULL,
  name     text                        NOT NULL,
  boundary geography(MultiPolygon, 4326) NOT NULL,
  status   text                        NOT NULL DEFAULT 'ACTIVE',
  CONSTRAINT service_areas_pkey PRIMARY KEY (id),
  CONSTRAINT service_areas_status_check CHECK (status IN ('DRAFT', 'ACTIVE', 'PAUSED', 'RETIRED'))
);
CREATE INDEX service_areas_boundary_gist ON geo.service_areas USING gist (boundary);

-- ---------------------------------------------------------------------------------------------------------------
-- geo: registered routes → immutable versions → ordered route locations
-- ---------------------------------------------------------------------------------------------------------------

CREATE TABLE geo.routes (                                                       -- platform-defined route template
  id                  uuid        NOT NULL,
  code                text        NOT NULL,
  name_en             text        NOT NULL,
  name_am             text        NOT NULL,
  origin_community_id uuid,
  direction_type      text        NOT NULL DEFAULT 'OTHER',
  reverse_route_id    uuid,
  status              text        NOT NULL,
  created_at          timestamptz NOT NULL DEFAULT now(),
  updated_at          timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT routes_pkey PRIMARY KEY (id),
  CONSTRAINT routes_code_key UNIQUE (code),
  CONSTRAINT routes_code_format CHECK (code ~ '^[A-Z0-9][A-Z0-9-]{1,19}$'),
  CONSTRAINT routes_origin_community_fkey FOREIGN KEY (origin_community_id) REFERENCES geo.communities (id),
  CONSTRAINT routes_reverse_route_fkey FOREIGN KEY (reverse_route_id) REFERENCES geo.routes (id),
  CONSTRAINT routes_direction_type_check CHECK (direction_type IN ('OUTBOUND', 'RETURN', 'OTHER')),
  CONSTRAINT routes_status_check CHECK (status IN ('DRAFT', 'ACTIVE', 'PAUSED', 'RETIRED')),
  CONSTRAINT routes_reverse_not_self CHECK (reverse_route_id IS NULL OR reverse_route_id <> id)
);
-- A route is the reverse of at most one other route; the application sets the link on both routes.
CREATE UNIQUE INDEX routes_one_reverse_link ON geo.routes (reverse_route_id) WHERE reverse_route_id IS NOT NULL;
CREATE INDEX routes_origin_community_idx ON geo.routes (origin_community_id, status);

CREATE TABLE geo.route_versions (
  id                 uuid                       NOT NULL,
  route_id           uuid                       NOT NULL,
  version            int                        NOT NULL,
  geometry           geometry(LineString, 4326) NOT NULL,
  distance_m         int                        NOT NULL,
  typical_duration_s int                        NOT NULL,
  routing_source     text                       NOT NULL,                       -- STRAIGHT_LINE = labelled fallback
  effective_from     timestamptz                NOT NULL,
  approved_by        uuid,
  created_at         timestamptz                NOT NULL DEFAULT now(),
  CONSTRAINT route_versions_pkey PRIMARY KEY (id),
  CONSTRAINT route_versions_route_version_key UNIQUE (route_id, version),
  CONSTRAINT route_versions_route_fkey FOREIGN KEY (route_id) REFERENCES geo.routes (id),
  CONSTRAINT route_versions_approved_by_fkey FOREIGN KEY (approved_by) REFERENCES identity.staff_users (id),
  CONSTRAINT route_versions_version_positive CHECK (version > 0),
  CONSTRAINT route_versions_measures_check CHECK (distance_m >= 0 AND typical_duration_s >= 0),
  CONSTRAINT route_versions_routing_source_check CHECK (routing_source IN ('OSRM', 'STRAIGHT_LINE'))
);
CREATE INDEX route_versions_geometry_gist ON geo.route_versions USING gist (geometry);
CREATE INDEX route_versions_current_idx ON geo.route_versions (route_id, effective_from DESC, version DESC);

CREATE TABLE geo.route_locations (                                              -- ordered route locations, not bookings
  route_version_id uuid     NOT NULL,
  seq              smallint NOT NULL,
  place_id         uuid     NOT NULL,
  offset_m         int      NOT NULL,
  typical_offset_s int      NOT NULL,
  pickup_allowed   boolean  NOT NULL,                                           -- route-level capability
  dropoff_allowed  boolean  NOT NULL,
  CONSTRAINT route_locations_pkey PRIMARY KEY (route_version_id, seq),
  CONSTRAINT route_locations_place_once UNIQUE (route_version_id, place_id),     -- no repeated place in a version
  CONSTRAINT route_locations_version_fkey FOREIGN KEY (route_version_id) REFERENCES geo.route_versions (id),
  CONSTRAINT route_locations_place_fkey FOREIGN KEY (place_id) REFERENCES geo.places (id),
  CONSTRAINT route_locations_seq_check CHECK (seq >= 0),
  -- ★ a route location must have at least one capability
  CONSTRAINT route_locations_pickup_or_dropoff CHECK (pickup_allowed OR dropoff_allowed),
  CONSTRAINT route_locations_offsets_check CHECK (offset_m >= 0 AND typical_offset_s >= 0)
);
CREATE INDEX route_locations_place_idx ON geo.route_locations (place_id, route_version_id);
-- Application rules: route-location permissions may not widen the geo.places permissions; offsets never decrease
-- along the route; the first location allows pickup and the last allows drop-off.

-- Weekly service hours of a route, in Africa/Addis_Ababa wall-clock time (ISO weekday, Monday = 1).
CREATE TABLE geo.route_service_windows (
  route_id  uuid     NOT NULL,
  weekday   smallint NOT NULL,
  starts_at time     NOT NULL,
  ends_at   time     NOT NULL,
  CONSTRAINT route_service_windows_pkey PRIMARY KEY (route_id, weekday, starts_at),
  CONSTRAINT route_service_windows_route_fkey FOREIGN KEY (route_id) REFERENCES geo.routes (id) ON DELETE CASCADE,
  CONSTRAINT route_service_windows_weekday_check CHECK (weekday BETWEEN 1 AND 7),
  CONSTRAINT route_service_windows_order_check CHECK (ends_at > starts_at)
);
