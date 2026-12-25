-- Vehicles with their drivers (database design §5) and what staff management needs (database design §3).
-- V10 (driver module) is independent of this file: fleet never references the driver schema, so driver ids point at
-- identity.users.

-- ---------------------------------------------------------------------------------------------------------------
-- fleet: vehicles
-- ---------------------------------------------------------------------------------------------------------------

CREATE TABLE fleet.vehicles (
  id                       uuid        NOT NULL,
  category_code            text        NOT NULL,
  -- Normalised by the application (PlateNumbers): upper case, no spaces or separators, Latin digits.
  plate_code               text        NOT NULL,
  plate_region             text        NOT NULL,
  plate_number             text        NOT NULL,
  make                     text        NOT NULL,
  model                    text        NOT NULL,
  colour_en                text        NOT NULL,
  colour_am                text,
  model_year               smallint    NOT NULL,
  approved_passenger_seats smallint,                                            -- ★ set only by verification
  status                   text        NOT NULL DEFAULT 'PENDING',
  review_note              text,                                                -- why it was rejected; the driver sees it
  suspension_reason        text,                                                -- why it is suspended; the driver sees it
  registered_by            uuid        NOT NULL,                                -- the only driver who may change it
  created_at               timestamptz NOT NULL DEFAULT now(),
  updated_at               timestamptz NOT NULL DEFAULT now(),
  details_changed_at       timestamptz NOT NULL DEFAULT now(),                  -- ★ documents reviewed before this no longer count
  CONSTRAINT vehicles_pkey PRIMARY KEY (id),
  CONSTRAINT vehicles_category_fkey FOREIGN KEY (category_code) REFERENCES fleet.vehicle_categories (code),
  CONSTRAINT vehicles_registered_by_fkey FOREIGN KEY (registered_by) REFERENCES identity.users (id),
  CONSTRAINT vehicles_plate_normalised CHECK (
    plate_code ~ '^[A-Z0-9ሀ-ፚ]{1,3}$' AND plate_region ~ '^[A-Zሀ-ፚ]{1,4}$' AND plate_number ~ '^[A-Z0-9ሀ-ፚ]{3,8}$'),
  CONSTRAINT vehicles_model_year_check CHECK (model_year BETWEEN 1980 AND 2100),
  CONSTRAINT vehicles_seats_check CHECK (approved_passenger_seats BETWEEN 1 AND 60),
  CONSTRAINT vehicles_status_check CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'SUSPENDED', 'RETIRED')),
  -- ★ no approved vehicle without a verified capacity
  CONSTRAINT vehicles_approved_has_seats CHECK (status NOT IN ('APPROVED', 'SUSPENDED') OR approved_passenger_seats IS NOT NULL),
  CONSTRAINT vehicles_rejected_has_note CHECK (status <> 'REJECTED' OR review_note IS NOT NULL),
  CONSTRAINT vehicles_suspended_has_reason CHECK ((status = 'SUSPENDED') = (suspension_reason IS NOT NULL))
);
-- One live vehicle per plate. A rejected or retired one does not hold the plate, so whoever registers somebody
-- else's plate first cannot block the real driver once an officer has rejected that registration.
CREATE UNIQUE INDEX vehicles_live_plate_uq ON fleet.vehicles (plate_code, plate_region, plate_number)
  WHERE status NOT IN ('REJECTED', 'RETIRED');
CREATE INDEX vehicles_created_idx ON fleet.vehicles (created_at, id);
CREATE INDEX vehicles_status_created_idx ON fleet.vehicles (status, created_at, id);

-- Who may drive the vehicle. The driver who registers it gets the first row; others are added by staff only.
CREATE TABLE fleet.driver_vehicle_authorisations (
  driver_id   uuid NOT NULL,
  vehicle_id  uuid NOT NULL,
  relation    text NOT NULL,
  valid_from  date NOT NULL,
  valid_until date,
  status      text NOT NULL DEFAULT 'ACTIVE',
  CONSTRAINT driver_vehicle_authorisations_pkey PRIMARY KEY (driver_id, vehicle_id, valid_from),
  CONSTRAINT driver_vehicle_authorisations_driver_fkey FOREIGN KEY (driver_id) REFERENCES identity.users (id),
  CONSTRAINT driver_vehicle_authorisations_vehicle_fkey FOREIGN KEY (vehicle_id) REFERENCES fleet.vehicles (id),
  CONSTRAINT driver_vehicle_authorisations_relation_check CHECK (relation IN ('OWNER', 'AUTHORISED_DRIVER')),
  CONSTRAINT driver_vehicle_authorisations_status_check CHECK (status IN ('ACTIVE', 'REVOKED')),
  CONSTRAINT driver_vehicle_authorisations_dates_check CHECK (valid_until IS NULL OR valid_until >= valid_from)
);
CREATE UNIQUE INDEX driver_vehicle_authorisations_one_active ON fleet.driver_vehicle_authorisations (driver_id, vehicle_id)
  WHERE status = 'ACTIVE';
CREATE INDEX driver_vehicle_authorisations_vehicle_idx ON fleet.driver_vehicle_authorisations (vehicle_id);

-- ---------------------------------------------------------------------------------------------------------------
-- identity: temporary staff passwords
-- ---------------------------------------------------------------------------------------------------------------

-- True while the password is a temporary one given out by an administrator. Until the person changes it, /admin/v1
-- answers 403 to everything except their profile, sign-out and the password change.
ALTER TABLE identity.staff_users ADD COLUMN must_change_password boolean NOT NULL DEFAULT false;
