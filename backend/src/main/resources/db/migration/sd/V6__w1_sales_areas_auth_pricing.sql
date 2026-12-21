-- Wave W1 Sales: shape checks and unique keys for sales areas, customer sales data, sales document types, incompletion rules, sales authorisations, customer-material and material sales data, the new pricing-condition fields and inquiries.
-- ADDITIVE except that the reason-code check is widened by one value (REJECTION). Every check is null-safe (COALESCE) so a NULL result cannot pass.
-- Rollback: ALTER TABLE sd.record DROP CONSTRAINT salesarea_shape, customersales_shape, salesdoctype_shape, sdincompletion_shape, sdauth_shape, custmat_shape, matsales_shape, condition_w1_shape, inquiry_shape; DROP INDEX salesarea_uq, custmat_uq;
--           ALTER TABLE sd.record DROP CONSTRAINT sdreason_shape; (then re-add the V5 definition)
ALTER TABLE sd.record DROP CONSTRAINT sdreason_shape;
ALTER TABLE sd.record ADD CONSTRAINT sdreason_shape CHECK (
  kind <> 'ref.SD_REASON' OR (COALESCE(btrim(data ->> 'name') <> '', false) AND (data ->> 'reasonKind') IN ('CANCELLATION', 'BILLING_BLOCK', 'DELIVERY_BLOCK', 'REJECTION'))
);
ALTER TABLE sd.record ADD CONSTRAINT salesarea_shape CHECK (
  kind <> 'ref.SALES_AREA' OR COALESCE(btrim(data ->> 'salesOrg') <> '' AND btrim(data ->> 'channel') <> '' AND btrim(data ->> 'division') <> '', false)
);
CREATE UNIQUE INDEX salesarea_uq ON sd.record ((data ->> 'salesOrg'), (data ->> 'channel'), (data ->> 'division'), COALESCE(data ->> 'office', '')) WHERE kind = 'ref.SALES_AREA' AND status = 'ACTIVE';
ALTER TABLE sd.record ADD CONSTRAINT customersales_shape CHECK (
  kind <> 'ref.CUSTOMER_SALES' OR COALESCE((data ->> 'parentCustomer') IS NULL OR (data ->> 'parentCustomer') <> number, false)
);
ALTER TABLE sd.record ADD CONSTRAINT salesdoctype_shape CHECK (
  kind <> 'ref.SALES_DOC_TYPE' OR COALESCE((data ->> 'docKind') IN ('QUOTATION', 'ORDER') AND ((data ->> 'validDays') IS NULL OR (data ->> 'validDays') ~ '^[0-9]+$'), false)
);
ALTER TABLE sd.record ADD CONSTRAINT sdincompletion_shape CHECK (
  kind <> 'ref.SD_INCOMPLETION' OR COALESCE((data ->> 'docKind') IN ('QUOTATION', 'ORDER') AND (data ->> 'stage') IN ('SAVE', 'SEND_OR_CONFIRM') AND btrim(data ->> 'field') <> '', false)
);
ALTER TABLE sd.record ADD CONSTRAINT sdauth_shape CHECK (
  kind <> 'ref.SD_AUTH' OR COALESCE(btrim(data ->> 'user') <> '' AND btrim(data ->> 'salesAreas') <> '' AND btrim(data ->> 'docTypes') <> '' AND btrim(data ->> 'activities') <> '', false)
);
ALTER TABLE sd.record ADD CONSTRAINT custmat_shape CHECK (
  kind <> 'ref.CUSTMAT' OR COALESCE(btrim(data ->> 'customer') <> '' AND btrim(data ->> 'material') <> '' AND btrim(data ->> 'customerMaterial') <> '', false)
);
CREATE UNIQUE INDEX custmat_uq ON sd.record ((data ->> 'customer'), (data ->> 'material')) WHERE kind = 'ref.CUSTMAT' AND status = 'ACTIVE';
ALTER TABLE sd.record ADD CONSTRAINT matsales_shape CHECK (
  kind <> 'ref.MATSALES' OR COALESCE((data ->> 'minOrderQty') IS NULL OR (data ->> 'minOrderQty') ~ '^[0-9]+(\.[0-9]+)?$', false)
);
ALTER TABLE sd.record ADD CONSTRAINT condition_w1_shape CHECK (
  kind <> 'CONDITION' OR (
    COALESCE((data ->> 'priceUnit') IS NULL OR (data ->> 'priceUnit') ~ '^[1-9][0-9]*$', false)
    AND COALESCE((data ->> 'scaleType') IS NULL OR (data ->> 'scaleType') IN ('FROM', 'GRADUATED'), false))
);
ALTER TABLE sd.record ADD CONSTRAINT inquiry_shape CHECK (
  kind <> 'INQUIRY' OR COALESCE(btrim(data ->> 'customer') <> '' AND btrim(data ->> 'subject') <> '', false)
);
