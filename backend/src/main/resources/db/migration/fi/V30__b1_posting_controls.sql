-- Wave B1 posting controls (FI-005 posting window per account type, FI-006 field status, FI-014 reconciliation accounts, FI-145 posting limits).
-- ADDITIVE ONLY: four CHECK constraints for four new reference kinds of fi.record. No table, column or row of the ledger changes; every control is off by default.
-- Rollback: ALTER TABLE fi.record DROP CONSTRAINT postingperiodrule_shape, DROP CONSTRAINT reconaccount_shape, DROP CONSTRAINT postinglimit_shape, DROP CONSTRAINT fieldstatus_shape;

ALTER TABLE fi.record ADD CONSTRAINT postingperiodrule_shape CHECK (
  kind <> 'ref.POSTING_PERIOD_RULE' OR (
    COALESCE(number IN ('ASSET', 'LIABILITY', 'EQUITY', 'INCOME', 'EXPENSE', 'AR', 'AP'), false)
    AND ((data ->> 'openFrom') IS NULL OR (data ->> 'openFrom') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$')
    AND ((data ->> 'openTo')   IS NULL OR (data ->> 'openTo')   ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$')
  )
);

ALTER TABLE fi.record ADD CONSTRAINT reconaccount_shape CHECK (
  kind <> 'ref.RECON_ACCOUNT' OR (
    COALESCE(number ~ '^[1-5][0-9]{5}$', false)
    AND COALESCE((data ->> 'reconType') IN ('ASSET', 'INVENTORY', 'OTHER'), false)
  )
);

ALTER TABLE fi.record ADD CONSTRAINT postinglimit_shape CHECK (
  kind <> 'ref.POSTING_LIMIT' OR (
    COALESCE((data ->> 'maxAmount') ~ '^[0-9]{1,15}$', false) AND (data ->> 'maxAmount')::bigint > 0
    AND ((data ->> 'accountFrom') IS NULL OR (data ->> 'accountFrom') = '' OR (data ->> 'accountFrom') ~ '^[1-5][0-9]{5}$')
    AND ((data ->> 'accountTo')   IS NULL OR (data ->> 'accountTo')   = '' OR (data ->> 'accountTo')   ~ '^[1-5][0-9]{5}$')
  )
);

ALTER TABLE fi.record ADD CONSTRAINT fieldstatus_shape CHECK (
  kind <> 'ref.FIELD_STATUS' OR (
    COALESCE(number ~ '^[1-5][0-9]{5}$', false)
    AND ((data ->> 'memo')      IS NULL OR (data ->> 'memo')      IN ('REQUIRED', 'OPTIONAL', 'FORBIDDEN'))
    AND ((data ->> 'partner')   IS NULL OR (data ->> 'partner')   IN ('REQUIRED', 'OPTIONAL', 'FORBIDDEN'))
    AND ((data ->> 'reference') IS NULL OR (data ->> 'reference') IN ('REQUIRED', 'OPTIONAL', 'FORBIDDEN'))
  )
);
