-- Four-eyes change requests for business partners (PLATFORM-138). Additive; unused while masterdata.change_approval.enabled is off.
CREATE TABLE masterdata.partner_change (
  id             BIGSERIAL PRIMARY KEY,
  partner_number TEXT NOT NULL,
  requested_by   TEXT NOT NULL,
  requested_at   TIMESTAMPTZ NOT NULL,
  payload        JSONB NOT NULL,
  status         TEXT NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
  decided_by     TEXT,
  decided_at     TIMESTAMPTZ,
  comment        TEXT,
  CONSTRAINT partner_change_four_eyes CHECK (decided_by IS NULL OR decided_by <> requested_by)
);
CREATE INDEX partner_change_status ON masterdata.partner_change (status, id DESC);
