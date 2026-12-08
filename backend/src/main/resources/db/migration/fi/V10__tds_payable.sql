-- TDS payable on vendor payments (Wave 8, WP-03). ADDITIVE ONLY: two new posting events and a CHECK constraint and a unique index for the new record kind TDSCHALLAN. Nothing is dropped, renamed or rewritten
-- and no data (rate, threshold, section reference, nature code, bank code) ships. TDSCHALLAN is a generic record in fi.record like the other TDS kinds (see V9 and docs/DECISIONS.md). The
-- threshold counter fi.tds_position of V9 already carries the direction, so the payable side needs no new counter table.
-- Rollback: set fi.tds.payable_enabled=false (default). The additive objects can stay.

INSERT INTO fi.posting_event (code, description) VALUES
 ('VENDOR_PAYMENT_TDS', 'Payment to a vendor with tax withheld (vendor payable gross vs bank net and TDS payable)'),
 ('TDS_CHALLAN_DEPOSIT', 'Deposit of withheld tax with the government (TDS payable vs bank)');
INSERT INTO fi.posting_event_line (event_code, line_no, side, account_key, component, subledger, optional) VALUES
 ('VENDOR_PAYMENT_TDS',1,'D','AP_RECON','GROSS','AP',false), ('VENDOR_PAYMENT_TDS',2,'C','BANK','NET',NULL,false), ('VENDOR_PAYMENT_TDS',3,'C','TDS_PAYABLE','TDS',NULL,false),
 ('TDS_CHALLAN_DEPOSIT',1,'D','TDS_PAYABLE','AMOUNT',NULL,false), ('TDS_CHALLAN_DEPOSIT',2,'C','BANK','AMOUNT',NULL,false);

-- A challan: the code it is for, a tax year and quarter, the bank's serial and BSR code, a deposit date and a positive whole amount.
ALTER TABLE fi.record ADD CONSTRAINT tdschallan_shape CHECK (
  kind <> 'TDSCHALLAN' OR (
    (data ->> 'tdsCode') IS NOT NULL AND (data ->> 'tdsCode') <> ''
    AND (data ->> 'taxYear') IS NOT NULL AND (data ->> 'taxYear') <> ''
    AND (data ->> 'quarter') IN ('Q1', 'Q2', 'Q3', 'Q4')
    AND (data ->> 'challanNo') IS NOT NULL AND (data ->> 'challanNo') <> ''
    AND (data ->> 'bsrCode') IS NOT NULL AND (data ->> 'bsrCode') <> ''
    AND (data ->> 'depositDate') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$'
    AND (data ->> 'amountMinor') ~ '^[1-9][0-9]{0,17}$'
    AND status IN ('DRAFT', 'DEPOSITED', 'CANCELLED')
  )
);

-- One bank deposit is recorded once: the same serial, BSR code and date cannot be entered twice (a cancelled challan does not count).
CREATE UNIQUE INDEX record_tdschallan_bank_ref ON fi.record ((data ->> 'challanNo'), (data ->> 'bsrCode'), (data ->> 'depositDate')) WHERE kind = 'TDSCHALLAN' AND status <> 'CANCELLED';
