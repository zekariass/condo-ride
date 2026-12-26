-- Help requests and reports, as a conversation between a user and staff (database design §15).

CREATE TABLE safety.support_cases (
  id               uuid        NOT NULL,
  code             text        NOT NULL,                 -- to say on the phone
  user_id          uuid        NOT NULL,
  user_role        text        NOT NULL,                 -- in which role the user asks
  topic            text        NOT NULL,                 -- decides which desk sees it
  ride_id          uuid,                                 -- what it is about; NULL: nothing in particular
  booking_id       uuid,                                 -- the user's, when a passenger asks about a trip
  status           text        NOT NULL,
  waiting_since    timestamptz,                          -- the user waits for an answer since then
  last_message_at  timestamptz NOT NULL,
  assigned_to      uuid,
  outcome          text,
  closed_by        uuid,
  closed_at        timestamptz,
  created_at       timestamptz NOT NULL,
  CONSTRAINT support_cases_pkey PRIMARY KEY (id),
  CONSTRAINT support_cases_code_key UNIQUE (code),
  CONSTRAINT support_cases_user_fkey FOREIGN KEY (user_id) REFERENCES identity.users (id),
  CONSTRAINT support_cases_ride_fkey FOREIGN KEY (ride_id) REFERENCES ride.rides (id),
  CONSTRAINT support_cases_booking_fkey FOREIGN KEY (booking_id) REFERENCES booking.bookings (id),
  CONSTRAINT support_cases_assigned_fkey FOREIGN KEY (assigned_to) REFERENCES identity.staff_users (id),
  CONSTRAINT support_cases_closed_by_fkey FOREIGN KEY (closed_by) REFERENCES identity.staff_users (id),
  CONSTRAINT support_cases_role_check CHECK (user_role IN ('PASSENGER', 'DRIVER')),
  CONSTRAINT support_cases_topic_check CHECK (topic IN ('LOST_ITEM', 'PAYMENT', 'TRIP', 'ACCOUNT', 'OTHER',
    'ACCIDENT', 'HARASSMENT', 'UNSAFE_DRIVING')),
  -- A passenger asks about a booking, a driver about a ride of theirs.
  CONSTRAINT support_cases_trip_check CHECK (CASE user_role
    WHEN 'PASSENGER' THEN (ride_id IS NULL) = (booking_id IS NULL) ELSE booking_id IS NULL END),
  CONSTRAINT support_cases_status_check CHECK (status IN ('OPEN', 'ANSWERED', 'CLOSED')),
  CONSTRAINT support_cases_waiting_check CHECK ((status = 'OPEN') = (waiting_since IS NOT NULL)),
  CONSTRAINT support_cases_outcome_check CHECK (outcome IN ('SOLVED', 'NOT_SOLVED', 'DUPLICATE')),
  CONSTRAINT support_cases_closed_check CHECK ((status = 'CLOSED') = (closed_at IS NOT NULL)
    AND (status = 'CLOSED') = (closed_by IS NOT NULL) AND (status = 'CLOSED') = (outcome IS NOT NULL))
);
CREATE INDEX support_cases_user_idx ON safety.support_cases (user_id, last_message_at DESC);
CREATE INDEX support_cases_waiting_idx ON safety.support_cases (waiting_since, id) WHERE status = 'OPEN';
CREATE INDEX support_cases_recent_idx ON safety.support_cases (status, last_message_at DESC, id DESC);

-- What was said and done, in order. Append only.
CREATE TABLE safety.support_entries (
  id         uuid        NOT NULL,
  case_id    uuid        NOT NULL,
  type       text        NOT NULL,
  actor_type text        NOT NULL,
  actor_id   uuid        NOT NULL,
  text       text,                                       -- of a MESSAGE, a NOTE and CLOSED; the new topic for MOVED
  at         timestamptz NOT NULL,
  CONSTRAINT support_entries_pkey PRIMARY KEY (id),
  CONSTRAINT support_entries_case_fkey FOREIGN KEY (case_id) REFERENCES safety.support_cases (id),
  CONSTRAINT support_entries_type_check CHECK (type IN ('MESSAGE', 'NOTE', 'TAKEN', 'MOVED', 'CLOSED')),
  CONSTRAINT support_entries_actor_check CHECK (actor_type IN ('USER', 'STAFF')),
  -- ★ users only write messages; everything else is the staff's, and never shown to users
  CONSTRAINT support_entries_user_check CHECK (actor_type = 'STAFF' OR type = 'MESSAGE'),
  CONSTRAINT support_entries_text_check CHECK (char_length(text) BETWEEN 1 AND 2000),
  CONSTRAINT support_entries_has_text_check CHECK ((type = 'TAKEN') = (text IS NULL))
);
CREATE INDEX support_entries_case_idx ON safety.support_entries (case_id, at, id);
