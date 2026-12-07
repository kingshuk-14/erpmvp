-- Module src, phase 2: indexes and guarantees for the Ariba-equivalent depth (questionnaires, onboarding, auctions, contracts, portal).
-- Lookups by jsonb field (the services read "all documents of a kind where data.<field> = ..."), and hard guarantees the code also checks.

-- the field lookups of the services
CREATE INDEX record_rfq        ON src.record (kind, (data ->> 'rfq'))        WHERE kind IN ('BID', 'RFXRESP', 'AUCTION');
CREATE INDEX record_vendor     ON src.record (kind, (data ->> 'vendor'))     WHERE kind IN ('SUPPROFILE', 'SUPDOC', 'SCORECARD', 'RISKSNAP', 'POACK', 'ASN', 'PORTALINV', 'SUPQUERY', 'PORTALACCT', 'AUCBID', 'SRCALERT');
CREATE INDEX record_po         ON src.record (kind, (data ->> 'po'))         WHERE kind IN ('POACK', 'ASN', 'PORTALINV');
CREATE INDEX record_auction    ON src.record (kind, (data ->> 'auction'))    WHERE kind = 'AUCBID';
CREATE INDEX record_contract   ON src.record (kind, (data ->> 'contract'))   WHERE kind = 'OBLIGATION';
CREATE INDEX record_registr    ON src.record (kind, (data ->> 'registration')) WHERE kind IN ('SUPDOC', 'PORTALACCT');

-- one portal login name is used by exactly one portal account
CREATE UNIQUE INDEX portalacct_username ON src.record ((data ->> 'username')) WHERE kind = 'PORTALACCT';

-- one profile per vendor
CREATE UNIQUE INDEX supprofile_vendor ON src.record ((data ->> 'vendor')) WHERE kind = 'SUPPROFILE';

-- one live scorecard and one live risk snapshot per vendor (older ones are SUPERSEDED)
CREATE UNIQUE INDEX scorecard_current ON src.record ((data ->> 'vendor')) WHERE kind = 'SCORECARD' AND status = 'CURRENT';
CREATE UNIQUE INDEX risksnap_current  ON src.record ((data ->> 'vendor')) WHERE kind = 'RISKSNAP' AND status = 'CURRENT';

-- a supplier invoice number is submitted once per vendor (a rejected one may be sent again)
CREATE UNIQUE INDEX portalinv_number ON src.record ((data ->> 'vendor'), (data ->> 'invoiceNumber')) WHERE kind = 'PORTALINV' AND status <> 'REJECTED';

-- the bids of an auction are its audit trail: they are never changed or deleted
CREATE OR REPLACE FUNCTION src.no_auction_bid_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF OLD.kind = 'AUCBID' THEN
    RAISE EXCEPTION 'Auction bids are never changed or deleted (bid %)', OLD.number USING ERRCODE = 'check_violation';
  END IF;
  RETURN COALESCE(NEW, OLD);
END $$;
CREATE TRIGGER aucbid_immutable_update BEFORE UPDATE ON src.record FOR EACH ROW WHEN (OLD.kind = 'AUCBID') EXECUTE FUNCTION src.no_auction_bid_change();
CREATE TRIGGER aucbid_immutable_delete BEFORE DELETE ON src.record FOR EACH ROW WHEN (OLD.kind = 'AUCBID') EXECUTE FUNCTION src.no_auction_bid_change();
