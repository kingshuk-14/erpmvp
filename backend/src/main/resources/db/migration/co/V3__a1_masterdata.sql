-- Wave A1 Controlling master data (CO-005, CO-008, CO-010, CO-029, CO-014). ADDITIVE ONLY: CHECK constraints and unique indexes on the reference kinds of co.record, nothing dropped, renamed or rewritten,
-- no data ships. Rollback: drop the named constraints and indexes; the previous application version never writes these kinds.

-- CO-008 cost element master
ALTER TABLE co.record ADD CONSTRAINT costelement_shape CHECK (
  kind <> 'ref.COST_ELEMENT' OR (
    COALESCE(btrim(data ->> 'name') <> '', false)
    AND COALESCE((data ->> 'category') IN ('PRIMARY', 'SECONDARY_ALLOCATION', 'SECONDARY_ACTIVITY', 'SECONDARY_SETTLEMENT'), false)
    AND ((data ->> 'glAccount') IS NULL OR ((data ->> 'glAccount') ~ '^[1-5][0-9]{5}$' AND (data ->> 'category') = 'PRIMARY'))
    AND COALESCE((data ->> 'validFrom') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$', false)
    AND ((data ->> 'validTo') IS NULL OR ((data ->> 'validTo') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$' AND (data ->> 'validTo') >= (data ->> 'validFrom')))
  )
);

-- CO-010 cost centre master fields on the cost-centre assignment (all optional)
ALTER TABLE co.record ADD CONSTRAINT ccassignment_master_shape CHECK (
  kind <> 'ref.CC_ASSIGNMENT' OR (
    ((data ->> 'validFrom') IS NULL OR (data ->> 'validFrom') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$')
    AND ((data ->> 'validTo') IS NULL OR ((data ->> 'validTo') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$' AND ((data ->> 'validFrom') IS NULL OR (data ->> 'validTo') >= (data ->> 'validFrom'))))
    AND ((data ->> 'lockActual') IS NULL OR (data ->> 'lockActual') IN ('YES', 'NO'))
    AND ((data ->> 'lockPlan') IS NULL OR (data ->> 'lockPlan') IN ('YES', 'NO'))
  )
);
ALTER TABLE co.record ADD CONSTRAINT cccategory_shape CHECK (kind <> 'ref.CC_CATEGORY' OR COALESCE(btrim(data ->> 'name') <> '', false));

-- CO-029 profit centre master, segments and assignment rules
ALTER TABLE co.record ADD CONSTRAINT pcsegment_shape CHECK (kind <> 'ref.PC_SEGMENT' OR COALESCE(btrim(data ->> 'name') <> '', false));
ALTER TABLE co.record ADD CONSTRAINT pcattr_shape CHECK (
  kind <> 'ref.PC_ATTR' OR (
    COALESCE(btrim(data ->> 'name') <> '', false)
    AND COALESCE((data ->> 'validFrom') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$', false)
    AND ((data ->> 'validTo') IS NULL OR ((data ->> 'validTo') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$' AND (data ->> 'validTo') >= (data ->> 'validFrom')))
  )
);
ALTER TABLE co.record ADD CONSTRAINT pcassignment_shape CHECK (
  kind <> 'ref.PC_ASSIGNMENT' OR (
    COALESCE((data ->> 'objectType') IN ('COST_CENTRE', 'ORDER', 'PROJECT', 'MATERIAL', 'CUSTOMER'), false)
    AND COALESCE(btrim(data ->> 'objectId') <> '', false)
    AND COALESCE(btrim(data ->> 'profitCentre') <> '', false)
    AND COALESCE((data ->> 'validFrom') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$', false)
    AND ((data ->> 'validTo') IS NULL OR ((data ->> 'validTo') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$' AND (data ->> 'validTo') >= (data ->> 'validFrom')))
  )
);

-- CO-014 statistical key figure master
ALTER TABLE co.record ADD CONSTRAINT statkey_shape CHECK (kind <> 'ref.STAT_KEY' OR (COALESCE(btrim(data ->> 'name') <> '', false) AND COALESCE(btrim(data ->> 'unit') <> '', false)));

-- CO-005 period lock: one active lock per company, period and version
ALTER TABLE co.record ADD CONSTRAINT periodlock_shape CHECK (
  kind <> 'ref.PERIOD_LOCK' OR (
    COALESCE((data ->> 'period') ~ '^[0-9]{4}-(0[1-9]|1[0-2])$', false)
    AND COALESCE((data ->> 'version') IN ('ACTUAL', 'PLAN'), false)
    AND COALESCE(btrim(data ->> 'companyCode') <> '', false)
  )
);
CREATE UNIQUE INDEX record_periodlock_active ON co.record ((data ->> 'companyCode'), (data ->> 'period'), (data ->> 'version')) WHERE kind = 'ref.PERIOD_LOCK' AND status = 'ACTIVE';
