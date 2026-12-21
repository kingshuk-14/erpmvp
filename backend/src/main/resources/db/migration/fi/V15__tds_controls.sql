-- TDS payable controls of the wave 9 answers (A-725, A-726). ADDITIVE ONLY: a CHECK and a unique index for the new record kind TDSCREDITLINK and one trigger. Nothing is dropped, renamed or
-- rewritten, no data ships. Rollback: the objects can stay (a link is only read by the payment run when fi.tds.payable_enabled is on).

-- A vendor credit note linked to the invoice it cancels (A-725): both accounting documents named, different from each other.
ALTER TABLE fi.record ADD CONSTRAINT tdscreditlink_shape CHECK (
  kind <> 'TDSCREDITLINK' OR (
    (data ->> 'creditEntry') IS NOT NULL AND (data ->> 'creditEntry') <> ''
    AND (data ->> 'invoiceEntry') IS NOT NULL AND (data ->> 'invoiceEntry') <> ''
    AND (data ->> 'creditEntry') <> (data ->> 'invoiceEntry')
    AND (data ->> 'party') IS NOT NULL AND (data ->> 'party') <> ''
    AND status IN ('ACTIVE', 'CANCELLED')
  )
);

-- A credit note reduces the base of ONE invoice: at most one active link per credit note and company code.
CREATE UNIQUE INDEX record_tdscreditlink_credit ON fi.record (company_code, (data ->> 'creditEntry')) WHERE kind = 'TDSCREDITLINK' AND status = 'ACTIVE';

-- A-726: a TDS entry belongs to at most ONE challan. The entry carries the number of the challan that deposited it; once set it can neither be changed to another challan nor cleared
-- (a deposit is never undone: a deposited challan cannot be cancelled and a run whose entry was deposited cannot be reversed). The Java code locks and re-reads the entry, this is the database's own refusal.
CREATE FUNCTION fi.tdsentry_one_challan() RETURNS trigger AS $$
BEGIN
  IF COALESCE(OLD.data ->> 'challan', '') <> '' AND (NEW.data ->> 'challan') IS DISTINCT FROM (OLD.data ->> 'challan') THEN
    RAISE EXCEPTION 'TDS entry % already belongs to challan %; an entry belongs to at most one challan', OLD.number, OLD.data ->> 'challan' USING ERRCODE = '23514';
  END IF;
  RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER tdsentry_one_challan BEFORE UPDATE ON fi.record
  FOR EACH ROW WHEN (OLD.kind = 'TDSENTRY') EXECUTE FUNCTION fi.tdsentry_one_challan();
