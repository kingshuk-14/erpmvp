-- Wave W4 Materials: one live evaluated-receipt-settlement draft or invoice per goods receipt (MM-081). ADDITIVE ONLY (an index; the field lives in the jsonb of mm.record).
-- Rollback: DROP INDEX iv_ers_source_ux;
CREATE UNIQUE INDEX iv_ers_source_ux ON mm.record ((data ->> 'ersSource')) WHERE kind = 'IV' AND data ->> 'ersSource' IS NOT NULL AND status NOT IN ('CANCELLED', 'REJECTED');
