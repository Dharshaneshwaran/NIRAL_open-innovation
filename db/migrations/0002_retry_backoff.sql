-- 0002_retry_backoff.sql
-- Retry backoff for failed jobs (docs/05-ingestion.md section 7: 3 attempts, backoff 30 s, 2 min).
-- The worker only claims a queued item when next_attempt_at is NULL or in the past.
ALTER TABLE items ADD COLUMN next_attempt_at timestamptz;
