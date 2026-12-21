-- Wave W2 Sales: shape checks and unique keys for credit review cases, commission plans and statements, rebate agreements, export realisation and delivery schedules. ADDITIVE ONLY (checks and indexes; the fields live in the jsonb of sd.record).
-- Every check is null-safe (COALESCE) so a NULL result cannot pass.
-- Rollback: ALTER TABLE sd.record DROP CONSTRAINT creditcase_shape, commissionplan_shape, commissionstmt_shape, rebate_shape, realisation_shape, schedule_shape; DROP INDEX schedule_order_uq, creditcase_customer_ix, svcinv_salesperson_ix;
ALTER TABLE sd.record ADD CONSTRAINT creditcase_shape CHECK (
  kind <> 'CREDIT_CASE' OR COALESCE((data ->> 'requestedLimit') ~ '^[0-9]+$' AND btrim(data ->> 'customer') <> '' AND (status NOT IN ('APPROVED', 'REJECTED') OR btrim(COALESCE(data ->> 'decidedBy', '')) <> ''), false)
);
CREATE INDEX creditcase_customer_ix ON sd.record ((data ->> 'customer')) WHERE kind = 'CREDIT_CASE';
ALTER TABLE sd.record ADD CONSTRAINT commissionplan_shape CHECK (
  kind <> 'ref.COMMISSION_PLAN' OR COALESCE(btrim(data ->> 'salesperson') <> '' AND (data ->> 'rateBp') ~ '^[0-9]+$' AND (data ->> 'rateBp')::bigint <= 10000, false)
);
ALTER TABLE sd.record ADD CONSTRAINT commissionstmt_shape CHECK (
  kind <> 'COMMISSION_STMT' OR COALESCE(btrim(data ->> 'salesperson') <> '' AND (data ->> 'fromDate') <= (data ->> 'toDate') AND (data ->> 'commissionTotal') ~ '^-?[0-9]+$' AND (status <> 'PAID' OR btrim(COALESCE(data ->> 'paymentRef', '')) <> ''), false)
);
ALTER TABLE sd.record ADD CONSTRAINT rebate_shape CHECK (
  kind <> 'REBATE_AGREEMENT' OR COALESCE((data ->> 'validFrom') <= (data ->> 'validTo') AND btrim(data ->> 'customer') <> '' AND (status <> 'SETTLED' OR (data ->> 'settledAmount') ~ '^[0-9]+$'), false)
);
ALTER TABLE sd.record ADD CONSTRAINT realisation_shape CHECK (
  kind <> 'EXPORT_REALISATION' OR COALESCE((data ->> 'amount') ~ '^[0-9]+$' AND (data ->> 'amount')::bigint > 0 AND COALESCE(data ->> 'realised', '0') ~ '^[0-9]+$' AND COALESCE(data ->> 'realised', '0')::bigint <= (data ->> 'amount')::bigint
                                          AND (status <> 'REALISED' OR COALESCE(data ->> 'realised', '0')::bigint = (data ->> 'amount')::bigint), false)
);
ALTER TABLE sd.record ADD CONSTRAINT schedule_shape CHECK (kind <> 'ORDER_SCHEDULE' OR COALESCE(btrim(data ->> 'salesOrder') <> '', false));
CREATE UNIQUE INDEX schedule_order_uq ON sd.record ((data ->> 'salesOrder')) WHERE kind = 'ORDER_SCHEDULE' AND status <> 'CANCELLED';
CREATE INDEX svcinv_salesperson_ix ON sd.record ((data ->> 'salesperson')) WHERE kind = 'SVCINV';
