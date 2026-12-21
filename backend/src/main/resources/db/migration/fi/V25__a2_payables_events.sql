-- Wave A2 payables (A-1302). ADDITIVE ONLY: new posting events for the non-PO vendor invoice, vendor credit memo, vendor advance, expense claim booking and reimbursement. Nothing existing changes;
-- every feature that uses them is behind a configuration key that defaults to off. Rollback: delete the rows below (no posting uses them while the keys are off).
INSERT INTO fi.posting_event (code, description) VALUES
 ('AP_NONPO_INVOICE',      'Vendor invoice without purchase order (expense and input tax vs vendor payable)'),
 ('AP_NONPO_CREDIT',       'Vendor credit memo without purchase order (vendor payable vs expense and input tax)'),
 ('VENDOR_ADVANCE',        'Advance or down payment to a vendor (vendor debit item vs bank)'),
 ('EXPENSE_CLAIM_BOOK',    'Employee expense claim booked (expense vs employee payable)'),
 ('EXPENSE_REIMBURSEMENT', 'Employee expense reimbursement paid (employee payable vs bank)');
INSERT INTO fi.posting_event_line (event_code, line_no, side, account_key, component, subledger, optional) VALUES
 ('AP_NONPO_INVOICE',1,'D','EXPENSE','NET',NULL,false), ('AP_NONPO_INVOICE',2,'D','INPUT_TAX','TAX',NULL,true), ('AP_NONPO_INVOICE',3,'C','AP_RECON','GROSS','AP',false),
 ('AP_NONPO_CREDIT',1,'D','AP_RECON','GROSS','AP',false), ('AP_NONPO_CREDIT',2,'C','EXPENSE','NET',NULL,false), ('AP_NONPO_CREDIT',3,'C','INPUT_TAX','TAX',NULL,true),
 ('VENDOR_ADVANCE',1,'D','AP_RECON','AMOUNT','AP',false), ('VENDOR_ADVANCE',2,'C','BANK','AMOUNT',NULL,false),
 ('EXPENSE_CLAIM_BOOK',1,'D','EXPENSE','NET',NULL,false), ('EXPENSE_CLAIM_BOOK',2,'C','EMPLOYEE_PAYABLE','GROSS',NULL,false),
 ('EXPENSE_REIMBURSEMENT',1,'D','EMPLOYEE_PAYABLE','AMOUNT',NULL,false), ('EXPENSE_REIMBURSEMENT',2,'C','BANK','AMOUNT',NULL,false);
