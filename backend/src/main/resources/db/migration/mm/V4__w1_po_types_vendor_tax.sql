-- Wave W1 Materials: shape checks for order types, vendor tax data, material types, alternative units, and for the validity and value limit of a LIMIT or BLANKET order. ADDITIVE ONLY; every check is null-safe (COALESCE).
-- Rollback: ALTER TABLE mm.record DROP CONSTRAINT potype_shape, vendortax_shape, materialtype_shape, uomalt_shape, po_w1_shape; DROP INDEX uomalt_uq;
ALTER TABLE mm.record ADD CONSTRAINT potype_shape CHECK (
  kind <> 'ref.PO_TYPE' OR COALESCE(btrim(data ->> 'name') <> '' AND (data ->> 'orderKind') IN ('STANDARD', 'LIMIT', 'BLANKET') AND ((data ->> 'maxValidityDays') IS NULL OR (data ->> 'maxValidityDays') ~ '^[0-9]+$'), false)
);
ALTER TABLE mm.record ADD CONSTRAINT vendortax_shape CHECK (
  kind <> 'ref.VENDOR_TAX' OR COALESCE(btrim(number) <> '', false)
);
ALTER TABLE mm.record ADD CONSTRAINT materialtype_shape CHECK (
  kind <> 'ref.MATERIAL_TYPE' OR COALESCE(btrim(data ->> 'name') <> '', false)
);
ALTER TABLE mm.record ADD CONSTRAINT uomalt_shape CHECK (
  kind <> 'ref.UOM_ALT' OR COALESCE(btrim(data ->> 'material') <> '' AND btrim(data ->> 'altUom') <> '' AND (data ->> 'numerator') ~ '^[1-9][0-9]*$' AND (data ->> 'denominator') ~ '^[1-9][0-9]*$', false)
);
CREATE UNIQUE INDEX uomalt_uq ON mm.record ((data ->> 'material'), (data ->> 'altUom')) WHERE kind = 'ref.UOM_ALT' AND status = 'ACTIVE';
ALTER TABLE mm.record ADD CONSTRAINT po_w1_shape CHECK (
  kind <> 'PO' OR COALESCE(((data ->> 'valueLimit') IS NULL OR (data ->> 'valueLimit') ~ '^[0-9]+$') AND ((data ->> 'validTo') IS NULL OR (data ->> 'validFrom') IS NULL OR (data ->> 'validTo') >= (data ->> 'validFrom')), false)
);
