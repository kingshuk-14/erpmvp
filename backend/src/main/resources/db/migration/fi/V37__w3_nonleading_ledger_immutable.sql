-- Non-leading ledger entries (FI-039, gap wave 3). ADDITIVE ONLY: the entries are generic records of kind NLE in fi.record, appended by the service with their own hash chain
-- (data ->> 'prevHash' / 'hash'). This trigger makes them immutable like the leading ledger's journal: no UPDATE and no DELETE of a row of kind NLE. Nothing else is touched.
CREATE FUNCTION fi.nle_immutable() RETURNS trigger AS $$
BEGIN
  RAISE EXCEPTION 'Non-leading ledger entry % cannot be changed or deleted; post an adjustment instead', OLD.number USING ERRCODE = '23514';
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER nle_immutable BEFORE UPDATE OR DELETE ON fi.record
  FOR EACH ROW WHEN (OLD.kind = 'NLE') EXECUTE FUNCTION fi.nle_immutable();
-- one entry per ledger, company and source (idempotent posting)
CREATE UNIQUE INDEX record_nle_source ON fi.record (company_code, (data ->> 'ledger'), (data ->> 'sourceKey')) WHERE kind = 'NLE';
