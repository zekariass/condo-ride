-- Passengers rate their driver after the trip (database design §15). Drivers rating passengers comes later.

-- Nobody but operations reads who rated or the comment: search shows the average of the stars, from 5 ratings on.
CREATE TABLE safety.ratings (
  id                uuid        NOT NULL,
  booking_id        uuid        NOT NULL,
  rater_user_id     uuid        NOT NULL,
  ratee_user_id     uuid        NOT NULL,
  stars             smallint    NOT NULL,
  tags              text[]      NOT NULL DEFAULT '{}',
  comment           text,
  moderation_status text        NOT NULL DEFAULT 'VISIBLE',  -- HIDDEN: does not count
  created_at        timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT ratings_pkey PRIMARY KEY (id),
  -- ★ one rating per trip and person; it cannot be changed
  CONSTRAINT ratings_booking_rater_key UNIQUE (booking_id, rater_user_id),
  CONSTRAINT ratings_booking_fkey FOREIGN KEY (booking_id) REFERENCES booking.bookings (id),
  CONSTRAINT ratings_rater_fkey FOREIGN KEY (rater_user_id) REFERENCES identity.users (id),
  CONSTRAINT ratings_ratee_fkey FOREIGN KEY (ratee_user_id) REFERENCES identity.users (id),
  CONSTRAINT ratings_people_check CHECK (rater_user_id <> ratee_user_id),
  CONSTRAINT ratings_stars_check CHECK (stars BETWEEN 1 AND 5),
  CONSTRAINT ratings_tags_check CHECK (cardinality(tags) <= 4 AND tags <@ ARRAY['ON_TIME', 'SAFE_DRIVING', 'CLEAN_CAR',
    'FRIENDLY', 'LATE', 'UNSAFE_DRIVING', 'DIRTY_CAR', 'RUDE']),
  CONSTRAINT ratings_comment_check CHECK (char_length(comment) BETWEEN 1 AND 500),
  CONSTRAINT ratings_moderation_check CHECK (moderation_status IN ('VISIBLE', 'HIDDEN'))
);
-- The average of a driver without reading the table
CREATE INDEX ratings_ratee_idx ON safety.ratings (ratee_user_id) INCLUDE (stars) WHERE moderation_status = 'VISIBLE';
CREATE INDEX ratings_rater_idx ON safety.ratings (rater_user_id);
