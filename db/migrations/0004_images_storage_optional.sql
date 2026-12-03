-- 0004_images_storage_optional.sql
-- Video frames get OCR text and an image vector before object storage exists (open item V4).
-- Such rows have no stored file yet, so storage_key may be NULL. Rows with a file keep a key.
ALTER TABLE images ALTER COLUMN storage_key DROP NOT NULL;
