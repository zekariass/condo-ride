-- Searches (database design §9). Route alerts come with M5.

-- One row per search, for analysis and for its further pages. Purged after 90 days (search-purge job).
CREATE TABLE demand.match_searches (
  id                uuid        NOT NULL,
  passenger_user_id uuid        NOT NULL,
  path              text        NOT NULL,
  criteria          jsonb       NOT NULL,                 -- with the tab and the window used; exact points rounded to 3 decimals
  weights_version   int,
  result_count      int         NOT NULL,
  top_results       jsonb,                                -- ride ids, best first: the order every page of this search follows
  created_at        timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT match_searches_pkey PRIMARY KEY (id),
  CONSTRAINT match_searches_passenger_fkey FOREIGN KEY (passenger_user_id) REFERENCES identity.users (id),
  CONSTRAINT match_searches_path_check CHECK (path IN ('BROWSE', 'SMART_SEARCH')),
  CONSTRAINT match_searches_result_count_check CHECK (result_count >= 0)
);
CREATE INDEX match_searches_created_idx ON demand.match_searches (created_at);
CREATE INDEX match_searches_passenger_idx ON demand.match_searches (passenger_user_id);
