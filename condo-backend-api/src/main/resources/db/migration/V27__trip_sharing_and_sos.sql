-- Trusted contacts, links to follow a trip, and calls for help (database design §4, §15).

-- People a user wants to be told when they call for help. Never shown to anybody else; the safety desk on request.
CREATE TABLE passenger.trusted_contacts (
  id         uuid        NOT NULL,
  user_id    uuid        NOT NULL,
  name       text        NOT NULL,
  phone_e164 text        NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT trusted_contacts_pkey PRIMARY KEY (id),
  CONSTRAINT trusted_contacts_user_phone_key UNIQUE (user_id, phone_e164),
  CONSTRAINT trusted_contacts_user_fkey FOREIGN KEY (user_id) REFERENCES identity.users (id),
  CONSTRAINT trusted_contacts_name_check CHECK (char_length(name) BETWEEN 1 AND 60),
  CONSTRAINT trusted_contacts_phone_check CHECK (phone_e164 ~ '^\+251[79][0-9]{8}$')
);

-- What somebody needs help with. Kinds other than SOS come from support cases (M7b).
CREATE TABLE safety.incidents (
  id                  uuid        NOT NULL,
  kind                text        NOT NULL,
  reporter_user_id    uuid        NOT NULL,
  reporter_role       text        NOT NULL,
  ride_id             uuid        NOT NULL,
  booking_id          uuid,                              -- the reporter's; NULL for the driver
  status              text        NOT NULL DEFAULT 'OPEN',
  location            geography(Point, 4326),            -- of the reporter's phone, the latest
  location_accuracy_m real,
  location_at         timestamptz,
  safe_at             timestamptz,                       -- the reporter said so; staff still closes it
  handled_by          uuid,
  taken_at            timestamptz,
  outcome             text,
  closed_by           uuid,
  closed_at           timestamptz,
  created_at          timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT incidents_pkey PRIMARY KEY (id),
  CONSTRAINT incidents_reporter_fkey FOREIGN KEY (reporter_user_id) REFERENCES identity.users (id),
  CONSTRAINT incidents_ride_fkey FOREIGN KEY (ride_id) REFERENCES ride.rides (id),
  CONSTRAINT incidents_booking_fkey FOREIGN KEY (booking_id) REFERENCES booking.bookings (id),
  CONSTRAINT incidents_handled_by_fkey FOREIGN KEY (handled_by) REFERENCES identity.staff_users (id),
  CONSTRAINT incidents_closed_by_fkey FOREIGN KEY (closed_by) REFERENCES identity.staff_users (id),
  CONSTRAINT incidents_kind_check CHECK (kind IN ('SOS', 'ACCIDENT', 'HARASSMENT', 'UNSAFE_DRIVING', 'OTHER')),
  CONSTRAINT incidents_role_check CHECK (reporter_role IN ('PASSENGER', 'DRIVER')),
  CONSTRAINT incidents_booking_check CHECK ((reporter_role = 'PASSENGER') = (booking_id IS NOT NULL)),
  CONSTRAINT incidents_status_check CHECK (status IN ('OPEN', 'IN_PROGRESS', 'CLOSED')),
  CONSTRAINT incidents_location_check CHECK ((location IS NULL) = (location_at IS NULL)),
  CONSTRAINT incidents_taken_check CHECK ((handled_by IS NULL) = (taken_at IS NULL)),
  CONSTRAINT incidents_progress_check CHECK ((status = 'OPEN') = (taken_at IS NULL)),
  CONSTRAINT incidents_outcome_check CHECK (outcome IN ('HELPED', 'AUTHORITIES', 'FALSE_ALARM', 'OTHER')),
  -- ★ nothing is closed without somebody who answers for it
  CONSTRAINT incidents_closed_check CHECK ((status = 'CLOSED') = (closed_at IS NOT NULL)
    AND (status = 'CLOSED') = (closed_by IS NOT NULL) AND (status = 'CLOSED') = (outcome IS NOT NULL))
);
-- ★ calling again on the same ride is the same call for help
CREATE UNIQUE INDEX incidents_one_open_sos_idx ON safety.incidents (reporter_user_id, ride_id)
  WHERE kind = 'SOS' AND status <> 'CLOSED';
CREATE INDEX incidents_created_idx ON safety.incidents (created_at DESC, id DESC);
CREATE INDEX incidents_not_closed_idx ON safety.incidents (created_at) WHERE status <> 'CLOSED';
CREATE INDEX incidents_ride_idx ON safety.incidents (ride_id);

-- What happened, in order. Append only.
CREATE TABLE safety.incident_entries (
  id          uuid        NOT NULL,
  incident_id uuid        NOT NULL,
  type        text        NOT NULL,
  actor_type  text        NOT NULL,
  actor_id    uuid        NOT NULL,
  note        text,
  at          timestamptz NOT NULL,
  CONSTRAINT incident_entries_pkey PRIMARY KEY (id),
  CONSTRAINT incident_entries_incident_fkey FOREIGN KEY (incident_id) REFERENCES safety.incidents (id),
  CONSTRAINT incident_entries_type_check CHECK (type IN ('RAISED', 'CALLED_AGAIN', 'SAFE', 'TAKEN', 'NOTE', 'CLOSED')),
  CONSTRAINT incident_entries_actor_check CHECK (actor_type IN ('USER', 'STAFF')),
  CONSTRAINT incident_entries_note_check CHECK (char_length(note) BETWEEN 1 AND 1000)
);
CREATE INDEX incident_entries_incident_idx ON safety.incident_entries (incident_id, at, id);

-- Text messages to the trusted contacts and the safety desk. Each contact gets a link of their own, made when the
-- message is sent, because only its hash is stored.
CREATE TABLE safety.incident_texts (
  id              uuid        NOT NULL,
  incident_id     uuid        NOT NULL,
  type            text        NOT NULL,
  contact_name    text,                                  -- NULL for the safety desk
  phone_e164      text        NOT NULL,
  language        text        NOT NULL,
  status          text        NOT NULL DEFAULT 'PENDING',
  attempts        smallint    NOT NULL DEFAULT 0,
  next_attempt_at timestamptz,
  error_code      text,
  sent_at         timestamptz,
  created_at      timestamptz NOT NULL,
  CONSTRAINT incident_texts_pkey PRIMARY KEY (id),
  CONSTRAINT incident_texts_incident_fkey FOREIGN KEY (incident_id) REFERENCES safety.incidents (id),
  -- ★ each person hears each thing once
  CONSTRAINT incident_texts_once_key UNIQUE (incident_id, type, phone_e164),
  CONSTRAINT incident_texts_type_check CHECK (type IN ('CONTACT_SOS', 'CONTACT_SAFE', 'DESK_SOS')),
  CONSTRAINT incident_texts_name_check CHECK ((type = 'DESK_SOS') = (contact_name IS NULL)),
  CONSTRAINT incident_texts_language_check CHECK (language IN ('am', 'en')),
  CONSTRAINT incident_texts_status_check CHECK (status IN ('PENDING', 'SENT', 'FAILED')),
  CONSTRAINT incident_texts_due_check CHECK ((status = 'PENDING') = (next_attempt_at IS NOT NULL)),
  CONSTRAINT incident_texts_sent_check CHECK ((status = 'SENT') = (sent_at IS NOT NULL))
);
CREATE INDEX incident_texts_due_idx ON safety.incident_texts (next_attempt_at) WHERE status = 'PENDING';

-- Links to follow a trip without the app. The link itself is a secret: only its SHA-256 is stored.
CREATE TABLE safety.trip_share_links (
  id           uuid        NOT NULL,
  token_hash   text        NOT NULL,
  ride_id      uuid        NOT NULL,
  booking_id   uuid,                                     -- NULL: the whole ride, for a driver who called for help
  incident_id  uuid,                                     -- a link that a trusted contact got with a call for help
  created_by   uuid        NOT NULL,
  created_at   timestamptz NOT NULL,
  expires_at   timestamptz NOT NULL,
  revoked_at   timestamptz,
  CONSTRAINT trip_share_links_pkey PRIMARY KEY (id),
  CONSTRAINT trip_share_links_token_key UNIQUE (token_hash),
  CONSTRAINT trip_share_links_ride_fkey FOREIGN KEY (ride_id) REFERENCES ride.rides (id),
  CONSTRAINT trip_share_links_booking_fkey FOREIGN KEY (booking_id) REFERENCES booking.bookings (id),
  CONSTRAINT trip_share_links_incident_fkey FOREIGN KEY (incident_id) REFERENCES safety.incidents (id),
  CONSTRAINT trip_share_links_created_by_fkey FOREIGN KEY (created_by) REFERENCES identity.users (id),
  CONSTRAINT trip_share_links_subject_check CHECK (booking_id IS NOT NULL OR incident_id IS NOT NULL),
  CONSTRAINT trip_share_links_expiry_check CHECK (expires_at > created_at)
);
CREATE INDEX trip_share_links_booking_idx ON safety.trip_share_links (booking_id) WHERE revoked_at IS NULL;
CREATE INDEX trip_share_links_incident_idx ON safety.trip_share_links (incident_id) WHERE incident_id IS NOT NULL;
CREATE INDEX trip_share_links_expiry_idx ON safety.trip_share_links (expires_at);
