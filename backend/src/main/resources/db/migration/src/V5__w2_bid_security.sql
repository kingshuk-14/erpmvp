-- Wave W2 Sourcing: shape check and indexes for bid security records (SRC-052). ADDITIVE ONLY (the fields live in the jsonb of src.record). The check is null-safe for every other kind.
-- Rollback: ALTER TABLE src.record DROP CONSTRAINT bidsecurity_shape; DROP INDEX bidsecurity_open_ix;
ALTER TABLE src.record ADD CONSTRAINT bidsecurity_shape CHECK (
  kind <> 'BID_SECURITY' OR COALESCE((data ->> 'securityKind') IN ('EMD', 'PERFORMANCE_GUARANTEE', 'TENDER_FEE') AND (data ->> 'instrument') IN ('BANK_GUARANTEE', 'DEMAND_DRAFT', 'TRANSFER', 'OTHER')
                                     AND (data ->> 'amount') ~ '^[0-9]+$' AND (data ->> 'amount')::bigint > 0 AND btrim(data ->> 'reference') <> ''
                                     AND (status NOT IN ('RELEASED', 'FORFEITED') OR btrim(COALESCE(data ->> 'closedBy', '')) <> ''), false)
);
CREATE INDEX bidsecurity_open_ix ON src.record ((data ->> 'validUntil')) WHERE kind = 'BID_SECURITY' AND status = 'RECEIVED';
