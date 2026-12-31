-- The driver's photo as passengers see it (technical design §8.6): a small square picture, made from the photo that an
-- officer approved. The approved file itself stays in the object storage and is never shown to passengers.
CREATE TABLE driver.driver_photos (
  driver_id    uuid        NOT NULL,
  document_id  uuid        NOT NULL,
  photo_id     uuid        NOT NULL,   -- random, the only id passengers get; a new one with every photo
  image        bytea,                  -- JPEG without the metadata of the original; NULL: no picture could be made of the file
  made_at      timestamptz NOT NULL,
  CONSTRAINT driver_photos_pkey PRIMARY KEY (driver_id),
  CONSTRAINT driver_photos_photo_key UNIQUE (photo_id),
  CONSTRAINT driver_photos_driver_fkey FOREIGN KEY (driver_id) REFERENCES driver.driver_profiles (user_id),
  CONSTRAINT driver_photos_document_fkey FOREIGN KEY (document_id) REFERENCES driver.verification_documents (id),
  CONSTRAINT driver_photos_image_check CHECK (length(image) BETWEEN 1 AND 100000)
);
CREATE INDEX driver_photos_document_idx ON driver.driver_photos (document_id);
