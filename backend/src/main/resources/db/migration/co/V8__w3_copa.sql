-- Wave W3 Controlling (CO-051 configurable CO-PA): shape checks for the operating-concern reference kinds and the profitability line, plus an idempotency index for transfers. ADDITIVE ONLY.
-- Rollback: ALTER TABLE co.record DROP CONSTRAINT pa_concern_shape, DROP CONSTRAINT pa_value_field_shape, DROP CONSTRAINT copa_line_shape; DROP INDEX copa_line_source_key_idx; DROP INDEX copa_line_source_idx;
ALTER TABLE co.record ADD CONSTRAINT pa_concern_shape CHECK (
  kind <> 'ref.PA_CONCERN' OR (COALESCE(btrim(data ->> 'currency') <> '', false) AND COALESCE(data ->> 'basis', '') IN ('COSTING', 'ACCOUNT'))
);
ALTER TABLE co.record ADD CONSTRAINT pa_value_field_shape CHECK (
  kind <> 'ref.PA_VALUE_FIELD' OR (COALESCE(btrim(data ->> 'concern') <> '', false) AND COALESCE(data ->> 'sign', '') IN ('PLUS', 'MINUS', 'NONE'))
);
ALTER TABLE co.record ADD CONSTRAINT copa_line_shape CHECK (
  kind <> 'COPA_LINE' OR (COALESCE(btrim(data ->> 'concern') <> '', false) AND COALESCE(btrim(data ->> 'source') <> '', false))
);
CREATE UNIQUE INDEX copa_line_source_key_idx ON co.record ((data ->> 'sourceKey')) WHERE kind = 'COPA_LINE' AND status = 'POSTED' AND data ->> 'sourceKey' IS NOT NULL;
CREATE INDEX copa_line_source_idx ON co.record ((data ->> 'source')) WHERE kind = 'COPA_LINE';
