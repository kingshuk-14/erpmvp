-- Wave A2 payables (A-1302). ADDITIVE ONLY: CHECK constraints and unique indexes on fi.record for the new kinds. Rollback: drop the named constraints and indexes.
-- Vendor bank: account number and IFSC-free shape (the IFSC pattern is configuration), one active record per vendor and account number.
ALTER TABLE fi.record ADD CONSTRAINT vendorbank_shape CHECK (
  kind <> 'ref.VENDOR_BANK' OR (
    COALESCE(btrim(data ->> 'vendor') <> '', false)
    AND COALESCE((data ->> 'accountNumber') ~ '^[A-Za-z0-9-]{4,34}$', false)
    AND COALESCE(btrim(data ->> 'accountName') <> '', false)
  )
);
CREATE UNIQUE INDEX record_vendorbank_account ON fi.record ((data ->> 'vendor'), (data ->> 'accountNumber')) WHERE kind = 'ref.VENDOR_BANK' AND status = 'ACTIVE';
-- Non-PO vendor invoice: a vendor's own invoice number is used once per company while the document is live (duplicate invoice guard).
CREATE UNIQUE INDEX record_nonpo_invoiceno ON fi.record (company_code, partner_id, (data ->> 'vendorInvoiceNo')) WHERE kind = 'NONPO_INVOICE' AND status NOT IN ('CANCELLED', 'REJECTED', 'REVERSED');
ALTER TABLE fi.record ADD CONSTRAINT record_status_nonpo CHECK (kind <> 'NONPO_INVOICE' OR status IN ('DRAFT', 'POSTED', 'REJECTED', 'REVERSED', 'CANCELLED'));
ALTER TABLE fi.record ADD CONSTRAINT record_status_vendormemo CHECK (kind <> 'VENDOR_MEMO' OR status IN ('DRAFT', 'POSTED', 'REVERSED', 'CANCELLED'));
ALTER TABLE fi.record ADD CONSTRAINT record_status_vendorbankchange CHECK (kind <> 'VENDOR_BANK_CHANGE' OR status IN ('DRAFT', 'APPLIED', 'REJECTED'));
ALTER TABLE fi.record ADD CONSTRAINT record_status_vendorpay CHECK (kind <> 'VENDOR_PAY' OR status IN ('DRAFT', 'POSTED', 'REVERSED', 'CANCELLED'));
ALTER TABLE fi.record ADD CONSTRAINT record_status_expenseclaim CHECK (kind <> 'EXPENSE_CLAIM' OR status IN ('DRAFT', 'SUBMITTED', 'APPROVED', 'POSTED', 'PAID', 'REJECTED', 'CANCELLED'));
