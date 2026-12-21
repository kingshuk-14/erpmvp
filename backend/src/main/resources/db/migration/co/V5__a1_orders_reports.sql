-- Wave A1 Controlling (CO-012 report variants, CO-023 order types and technical completion). ADDITIVE ONLY: CHECK constraints on co.record. Rollback: drop the named constraints.

-- CO-023: the internal order gains the status TECO (technically complete) and optional type, parent and validity fields.
ALTER TABLE co.record ADD CONSTRAINT record_status_intorder CHECK (kind <> 'INTORDER' OR status IN ('PLANNED', 'RELEASED', 'TECO', 'CLOSED'));
ALTER TABLE co.record ADD CONSTRAINT intorder_a1_shape CHECK (
  kind <> 'INTORDER' OR (
    ((data ->> 'validTo') IS NULL OR ((data ->> 'validTo') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$' AND ((data ->> 'validFrom') IS NULL OR (data ->> 'validTo') >= (data ->> 'validFrom'))))
    AND ((data ->> 'parentOrder') IS NULL OR (data ->> 'parentOrder') <> number)
  )
);
ALTER TABLE co.record ADD CONSTRAINT ordertype_shape CHECK (kind <> 'ref.ORDER_TYPE' OR (COALESCE(btrim(data ->> 'name') <> '', false) AND COALESCE((data ->> 'baseType') IN ('CAPEX', 'RD', 'CAMPAIGN'), false)));

-- CO-012: a saved report variant names its report.
ALTER TABLE co.record ADD CONSTRAINT reportvariant_shape CHECK (
  kind <> 'ref.REPORT_VARIANT' OR (
    COALESCE(btrim(data ->> 'name') <> '', false)
    AND COALESCE((data ->> 'report') IN ('LINE_ITEMS', 'PERIOD_REPORT'), false)
    AND ((data ->> 'elementFrom') IS NULL OR (data ->> 'elementTo') IS NULL OR (data ->> 'elementFrom') <= (data ->> 'elementTo'))
  )
);
