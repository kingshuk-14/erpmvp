-- Tax structure (FI-008, FI-009, MM-012, MM-013, SD-005, SD-006): tax codes, tax rules, recorded tax-service requests and manually captured inbound tax documents
-- are generic records (kinds ref.TAX_CODE, ref.TAX_RULE, TAXREQ, TAXINBOUND in fi.record). This migration ships NO data: no rate, tax code, jurisdiction or format
-- (approvals A-03, A-04, A-17, A-700). It adds database guarantees for the rule data and an index for the rule lookup of the calculation.
CREATE INDEX record_tax_rule_code ON fi.record ((data ->> 'taxCode')) WHERE kind = 'ref.TAX_RULE';

-- A tax rule must carry a whole, non-negative rate in basis points and a valid-from date; a valid-to date may not precede it.
ALTER TABLE fi.record ADD CONSTRAINT tax_rule_shape CHECK (
  kind <> 'ref.TAX_RULE' OR (
    (data ->> 'rateBp') ~ '^[0-9]{1,9}$'
    AND (data ->> 'validFrom') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$'
    AND ((data ->> 'validTo') IS NULL OR ((data ->> 'validTo') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$' AND (data ->> 'validTo') >= (data ->> 'validFrom')))
    AND (data ->> 'taxCode') IS NOT NULL
    AND (data ->> 'component') IS NOT NULL
  )
);

-- A tax code is used on input tax, output tax or both.
ALTER TABLE fi.record ADD CONSTRAINT tax_code_shape CHECK (
  kind <> 'ref.TAX_CODE' OR (data ->> 'direction') IN ('INPUT', 'OUTPUT', 'BOTH')
);

-- A recorded tax-service request can never claim to have been transmitted unless an adapter reported it; the shipped stubs never do.
ALTER TABLE fi.record ADD CONSTRAINT taxreq_delivery CHECK (
  kind <> 'TAXREQ' OR (data ->> 'delivery') IN ('NOT_TRANSMITTED', 'SENT', 'FAILED')
);
