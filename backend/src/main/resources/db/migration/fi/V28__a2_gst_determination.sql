-- Wave A2 GST determination (approval A-1303, Chairman 2026-12-09). ADDITIVE ONLY. Ships NO statutory data: no rate, no state code, no HSN/SAC, no rule. All GST master data and rule tables are
-- reference records (fi.record kinds ref.GST_*), loaded by the customer or the tax adviser. The engine is off by default (tax.gst.enabled) and refuses until tax.rules_signed is set.
--
-- 1. One optional posting template line: the reverse-charge liability of a vendor invoice (component RCM_TAX, account key RCM_LIABILITY, credit). It is OPTIONAL, so every posting that does not
--    use it (all of today's) is unchanged. A vendor invoice on reverse charge posts: debit tax (INPUT_TAX or the not-creditable key) and credit RCM_LIABILITY for the same amount; the vendor is
--    paid the net only.
-- 2. Shape checks for the new reference kinds (defence in depth; the application validates first).
--
-- Rollback (only while no GST rule is loaded and no vendor invoice used the line):
--   DELETE FROM fi.posting_event_line WHERE event_code = 'INVOICE_RECEIPT' AND account_key = 'RCM_LIABILITY';
--   ALTER TABLE fi.record DROP CONSTRAINT gst_ref_shape;

INSERT INTO fi.posting_event_line (event_code, line_no, side, account_key, component, subledger, optional) VALUES
 ('INVOICE_RECEIPT',6,'C','RCM_LIABILITY','RCM_TAX',NULL,true);

ALTER TABLE fi.record ADD CONSTRAINT gst_ref_shape CHECK (
  kind NOT LIKE 'ref.GST\_%' OR (
    CASE kind
      WHEN 'ref.GST_REGISTRATION' THEN COALESCE(length(data ->> 'gstin') = 15, false) AND (data ->> 'companyCode') IS NOT NULL AND (data ->> 'stateCode') IS NOT NULL
        AND (data ->> 'validFrom') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$' AND ((data ->> 'validTo') IS NULL OR (data ->> 'validTo') >= (data ->> 'validFrom'))
      WHEN 'ref.GST_PARTY' THEN (data ->> 'stateCode') IS NOT NULL AND (data ->> 'registrationType') IS NOT NULL AND ((data ->> 'gstin') IS NULL OR length(data ->> 'gstin') = 15)
      WHEN 'ref.GST_HSN_TAX' THEN (data ->> 'hsn') IS NOT NULL AND (data ->> 'taxCode') IS NOT NULL AND (data ->> 'validFrom') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$'
        AND ((data ->> 'validTo') IS NULL OR (data ->> 'validTo') >= (data ->> 'validFrom'))
      WHEN 'ref.GST_POS_RULE' THEN (data ->> 'priority') ~ '^[0-9]{1,6}$' AND (data ->> 'direction') IN ('OUTPUT', 'INPUT', 'BOTH')
        AND (data ->> 'placeBasis') IN ('SUPPLIER_STATE', 'RECIPIENT_STATE', 'SHIP_TO_STATE', 'FIXED', 'TYPED') AND (data ->> 'validFrom') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$'
        AND ((data ->> 'validTo') IS NULL OR (data ->> 'validTo') >= (data ->> 'validFrom'))
      WHEN 'ref.GST_RCM_RULE' THEN (data ->> 'reason') IS NOT NULL AND (data ->> 'validFrom') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$' AND ((data ->> 'validTo') IS NULL OR (data ->> 'validTo') >= (data ->> 'validFrom'))
      WHEN 'ref.GST_ITC_RULE' THEN (data ->> 'priority') ~ '^[0-9]{1,6}$' AND (data ->> 'status') IN ('ELIGIBLE', 'INELIGIBLE', 'BLOCKED') AND (data ->> 'validFrom') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$'
        AND ((data ->> 'validTo') IS NULL OR (data ->> 'validTo') >= (data ->> 'validFrom'))
      ELSE true
    END
  )
);
