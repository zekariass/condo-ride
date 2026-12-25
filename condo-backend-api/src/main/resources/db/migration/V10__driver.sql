-- Driver onboarding and verification (database design §5, technical design §8.6).
-- Vehicles live in the fleet schema (V11). There is deliberately no foreign key to them: the driver module checks
-- vehicle ids through fleet's application service.

CREATE TABLE driver.driver_profiles (
  user_id              uuid        NOT NULL,
  operator_type        text        NOT NULL,                 -- a key of condoride.driver.operator-types
  verification_status  text        NOT NULL DEFAULT 'APPLICANT',
  first_name           text,                                 -- as on the licence; starts as a copy of the account name
  last_name            text,
  licence_grade        text,
  -- Keyed hashes (HMAC-SHA256) of the numbers last submitted. The numbers themselves are only on the documents.
  licence_number_hash  text,
  national_id_hash     text,
  review_note          text,                                 -- what to change, or why the application was rejected
  suspension_reason    text,
  submitted_at         timestamptz,                          -- latest submission
  approved_at          timestamptz,                          -- first approval
  created_at           timestamptz NOT NULL DEFAULT now(),
  updated_at           timestamptz NOT NULL DEFAULT now(),
  version              int         NOT NULL DEFAULT 0,
  CONSTRAINT driver_profiles_pkey PRIMARY KEY (user_id),
  CONSTRAINT driver_profiles_user_fkey FOREIGN KEY (user_id) REFERENCES identity.users (id),
  -- ★ one licence and one national ID per driver
  CONSTRAINT driver_profiles_licence_number_hash_key UNIQUE (licence_number_hash),
  CONSTRAINT driver_profiles_national_id_hash_key UNIQUE (national_id_hash),
  CONSTRAINT driver_profiles_status_check CHECK (verification_status IN ('APPLICANT', 'SUBMITTED', 'UNDER_REVIEW',
    'CHANGES_REQUESTED', 'APPROVED', 'REJECTED', 'SUSPENDED', 'DEACTIVATED')),
  CONSTRAINT driver_profiles_names_check CHECK (char_length(first_name) BETWEEN 1 AND 60
    AND char_length(last_name) BETWEEN 1 AND 60),
  CONSTRAINT driver_profiles_suspension_check CHECK (verification_status <> 'SUSPENDED' OR suspension_reason IS NOT NULL),
  CONSTRAINT driver_profiles_approved_check CHECK (verification_status <> 'APPROVED' OR approved_at IS NOT NULL)
);
-- Review queue: oldest submission first.
CREATE INDEX driver_profiles_queue_idx ON driver.driver_profiles (verification_status, submitted_at, user_id);

CREATE TABLE driver.verification_documents (
  id                   uuid        NOT NULL,
  owner_type           text        NOT NULL,
  owner_id             uuid        NOT NULL,                 -- driver user_id, or fleet vehicle id
  uploaded_by          uuid        NOT NULL,                 -- the driver who uploaded it (equals owner_id for DRIVER)
  document_type        text        NOT NULL,
  -- The client writes to upload_key with a presigned URL. Submitting copies the object to storage_key, which no
  -- client can write, so a reviewed file cannot be swapped. The daily job deletes upload objects after 24 hours.
  upload_key           text,
  storage_key          text,
  content_type         text        NOT NULL,
  size_bytes           bigint      NOT NULL,
  document_number_enc  bytea,                                -- AES-256-GCM (FieldCipher)
  document_number_hash text,                                 -- keyed hash, NATIONAL_ID and DRIVING_LICENCE only
  issued_on            date,
  expires_on           date,                                 -- last valid day, Africa/Addis_Ababa
  status               text        NOT NULL DEFAULT 'AWAITING_UPLOAD',
  submitted_at         timestamptz,
  reviewed_by          uuid,
  reviewed_at          timestamptz,
  rejection_reason     text,
  created_at           timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT verification_documents_pkey PRIMARY KEY (id),
  CONSTRAINT verification_documents_uploaded_by_fkey FOREIGN KEY (uploaded_by) REFERENCES driver.driver_profiles (user_id),
  CONSTRAINT verification_documents_reviewed_by_fkey FOREIGN KEY (reviewed_by) REFERENCES identity.staff_users (id),
  CONSTRAINT verification_documents_storage_key_key UNIQUE (storage_key),
  CONSTRAINT verification_documents_owner_type_check CHECK (owner_type IN ('DRIVER', 'VEHICLE')),
  CONSTRAINT verification_documents_driver_owner_check CHECK (owner_type <> 'DRIVER' OR owner_id = uploaded_by),
  CONSTRAINT verification_documents_type_check CHECK (
    (owner_type = 'DRIVER' AND document_type IN ('PHOTO', 'NATIONAL_ID', 'DRIVING_LICENCE', 'OPERATING_LICENCE'))
    OR (owner_type = 'VEHICLE' AND document_type IN ('LIBRE', 'BOLO_INSPECTION', 'THIRD_PARTY_INSURANCE',
      'VEHICLE_PHOTO', 'OWNER_AUTHORISATION'))),
  CONSTRAINT verification_documents_content_type_check CHECK (content_type IN ('image/jpeg', 'image/png', 'application/pdf')),
  CONSTRAINT verification_documents_size_check CHECK (size_bytes BETWEEN 1 AND 10485760),
  CONSTRAINT verification_documents_status_check CHECK (status IN ('AWAITING_UPLOAD', 'PENDING', 'APPROVED', 'REJECTED',
    'EXPIRED', 'SUPERSEDED')),
  CONSTRAINT verification_documents_dates_check CHECK (issued_on <= expires_on),
  -- ★ anything past AWAITING_UPLOAD has a verified file (an abandoned upload may be superseded without one)
  CONSTRAINT verification_documents_submitted_check CHECK (status IN ('AWAITING_UPLOAD', 'SUPERSEDED')
    OR (storage_key IS NOT NULL AND submitted_at IS NOT NULL)),
  CONSTRAINT verification_documents_reviewed_check CHECK (status NOT IN ('APPROVED', 'REJECTED', 'EXPIRED')
    OR (reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL)),
  CONSTRAINT verification_documents_rejection_check CHECK (status <> 'REJECTED' OR rejection_reason IS NOT NULL)
);
CREATE INDEX verification_documents_owner_idx
  ON driver.verification_documents (owner_type, owner_id, document_type, status);
CREATE INDEX verification_documents_expiry_idx ON driver.verification_documents (expires_on) WHERE status = 'APPROVED';
CREATE INDEX verification_documents_number_idx ON driver.verification_documents (document_type, document_number_hash)
  WHERE document_number_hash IS NOT NULL;
CREATE INDEX verification_documents_upload_purge_idx ON driver.verification_documents (created_at)
  WHERE upload_key IS NOT NULL;
-- ★ one approved and one waiting document per type and owner. An owner's authorisation is given to one driver, so each
-- driver of a vehicle has their own.
CREATE UNIQUE INDEX verification_documents_one_approved_uq
  ON driver.verification_documents (owner_type, owner_id, document_type,
    (CASE WHEN document_type = 'OWNER_AUTHORISATION' THEN uploaded_by END)) NULLS NOT DISTINCT
  WHERE status = 'APPROVED';
CREATE UNIQUE INDEX verification_documents_one_pending_uq
  ON driver.verification_documents (owner_type, owner_id, document_type,
    (CASE WHEN document_type = 'OWNER_AUTHORISATION' THEN uploaded_by END)) NULLS NOT DISTINCT
  WHERE status = 'PENDING';

-- Expiry reminders already recorded (30, 14 and 3 days ahead), so each goes out once.
CREATE TABLE driver.document_reminders (
  document_id uuid        NOT NULL,
  days_before smallint    NOT NULL,
  recorded_at timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT document_reminders_pkey PRIMARY KEY (document_id, days_before),
  CONSTRAINT document_reminders_document_fkey FOREIGN KEY (document_id) REFERENCES driver.verification_documents (id)
);

CREATE TABLE driver.driver_status_history (
  id          uuid        NOT NULL,
  driver_id   uuid        NOT NULL,
  from_status text,                                          -- NULL for the application itself
  to_status   text        NOT NULL,
  reason      text,
  actor_type  text        NOT NULL,
  actor_id    uuid,
  at          timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT driver_status_history_pkey PRIMARY KEY (id),
  CONSTRAINT driver_status_history_driver_fkey FOREIGN KEY (driver_id) REFERENCES driver.driver_profiles (user_id),
  CONSTRAINT driver_status_history_actor_type_check CHECK (actor_type IN ('STAFF', 'USER', 'SYSTEM')),
  CONSTRAINT driver_status_history_actor_check CHECK ((actor_type = 'SYSTEM') = (actor_id IS NULL))
);
CREATE INDEX driver_status_history_driver_idx ON driver.driver_status_history (driver_id, at);
