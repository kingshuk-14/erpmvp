-- Transactional e-mail channel (WP-08): the delivery log. One row per message; a retry updates the row (attempts, status, reason).
-- The body and any attachment are kept only for mail.body_retention_days (the retention job and every send clear older ones); the metadata stays.
-- Nothing here is ever used to mark another module's document as sent: callers act on the MailResult, not on this table.
CREATE SCHEMA IF NOT EXISTS mail;

CREATE TABLE mail.delivery (
  id                  BIGSERIAL PRIMARY KEY,
  doc_type            TEXT        NOT NULL CHECK (doc_type ~ '^[A-Z][A-Z_]{1,39}$'),
  recipients          TEXT        NOT NULL,
  subject             TEXT        NOT NULL DEFAULT '',
  status              TEXT        NOT NULL CHECK (status IN ('SENT','FAILED','SUPPRESSED')),
  reason              TEXT        NOT NULL DEFAULT '',
  retryable           BOOLEAN     NOT NULL DEFAULT FALSE,
  provider            TEXT        NOT NULL DEFAULT '',
  provider_message_id TEXT        NOT NULL DEFAULT '',
  sender              TEXT        NOT NULL DEFAULT '',
  reply_to            TEXT        NOT NULL DEFAULT '',
  origin              TEXT        NOT NULL CHECK (origin IN ('PERSON','INTERNAL_JOB')),
  related_kind        TEXT        NOT NULL DEFAULT '',
  related_number      TEXT        NOT NULL DEFAULT '',
  idempotency_key     TEXT        NOT NULL DEFAULT '',
  requested_by        TEXT        NOT NULL DEFAULT '',
  created_at          TIMESTAMPTZ NOT NULL,
  last_attempt_at     TIMESTAMPTZ NOT NULL,
  attempts            INTEGER     NOT NULL DEFAULT 1 CHECK (attempts >= 1),
  body                TEXT,
  attachment_name     TEXT        NOT NULL DEFAULT '',
  attachment_type     TEXT        NOT NULL DEFAULT '',
  attachment          TEXT,   -- base64 of the file (kept like the body, for retry; no binary type so no driver-specific handling)
  body_purged_at      TIMESTAMPTZ
);
CREATE INDEX delivery_status_idx ON mail.delivery (status, id DESC);
CREATE INDEX delivery_sent_day_idx ON mail.delivery (last_attempt_at) WHERE status = 'SENT';
CREATE INDEX delivery_key_idx ON mail.delivery (idempotency_key) WHERE idempotency_key <> '' AND status = 'SENT';
CREATE INDEX delivery_retention_idx ON mail.delivery (created_at) WHERE body IS NOT NULL OR attachment IS NOT NULL;
