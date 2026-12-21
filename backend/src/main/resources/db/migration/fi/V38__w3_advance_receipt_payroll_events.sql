-- Gap wave 3 (FI-089, FI-159, FI-117 exemption, FI-102 netting): posting events for customer advances (special G/L with a separate receivable reconciliation account and optional tax on advance) and payroll posting by component.
-- ADDITIVE: new posting events and their lines only; no table or constraint change, no data, NO account mapping (a new event refuses to post until the finance owner maps its keys in account determination).
-- Used only behind switches that ship off (fi.ar.advance.enabled, fi.payroll.posting.enabled).
INSERT INTO fi.posting_event (code, description) VALUES
 ('CUSTOMER_ADVANCE',            'Advance received from a customer (bank vs advance reconciliation account of the receivable sub-ledger; optional tax on the advance vs tax clearing)'),
 ('CUSTOMER_ADVANCE_TAX_ADJUST', 'Tax on a customer advance adjusted against the invoice (advance tax payable vs advance tax clearing)'),
 ('CUSTOMER_ADVANCE_REFUND',     'Refund of an unapplied customer advance (advance reconciliation account vs bank; the tax on it reversed)'),
 ('PAYROLL_JOURNAL',             'Payroll journal by component (salary expense, employer contributions, statutory payables, net pay payable)'),
 ('PARTNER_NETTING',             'Netting of a partner that is both customer and vendor (vendor debit item vs customer credit item; each side then cleared against its invoices)'),
 ('LEASE_EXEMPT_PAYMENT',        'Payment of a lease that is exempt from recognition (short term or low value): lease expense vs settlement account');
INSERT INTO fi.posting_event_line (event_code, line_no, side, account_key, component, subledger, optional) VALUES
 ('CUSTOMER_ADVANCE',1,'D','BANK','GROSS',NULL,false), ('CUSTOMER_ADVANCE',2,'C','ADVANCE_RECON','GROSS','AR',false),
 ('CUSTOMER_ADVANCE',3,'D','ADVANCE_TAX_CLEARING','TAX',NULL,true), ('CUSTOMER_ADVANCE',4,'C','ADVANCE_TAX_PAYABLE','TAX',NULL,true),
 ('CUSTOMER_ADVANCE_TAX_ADJUST',1,'D','ADVANCE_TAX_PAYABLE','TAX',NULL,false), ('CUSTOMER_ADVANCE_TAX_ADJUST',2,'C','ADVANCE_TAX_CLEARING','TAX',NULL,false),
 ('CUSTOMER_ADVANCE_REFUND',1,'D','ADVANCE_RECON','GROSS','AR',false), ('CUSTOMER_ADVANCE_REFUND',2,'C','BANK','GROSS',NULL,false),
 ('CUSTOMER_ADVANCE_REFUND',3,'D','ADVANCE_TAX_PAYABLE','TAX',NULL,true), ('CUSTOMER_ADVANCE_REFUND',4,'C','ADVANCE_TAX_CLEARING','TAX',NULL,true),
 ('PAYROLL_JOURNAL',1,'D','PAYROLL_EXPENSE','EXPENSE',NULL,false), ('PAYROLL_JOURNAL',2,'D','PAYROLL_EMPLOYER_COST','EMPLOYER_COST',NULL,true),
 ('PAYROLL_JOURNAL',3,'C','PAYROLL_NET_PAYABLE','NET_PAY',NULL,false), ('PAYROLL_JOURNAL',4,'C','PAYROLL_STATUTORY_PAYABLE','STATUTORY',NULL,true),
 ('PAYROLL_JOURNAL',5,'C','PAYROLL_EMPLOYER_PAYABLE','EMPLOYER_PAYABLE',NULL,true), ('PAYROLL_JOURNAL',6,'C','PAYROLL_OTHER_PAYABLE','OTHER_DEDUCTIONS',NULL,true),
 ('LEASE_EXEMPT_PAYMENT',1,'D','LEASE_EXEMPT_EXPENSE','AMOUNT',NULL,false), ('LEASE_EXEMPT_PAYMENT',2,'C','LEASE_SETTLEMENT','AMOUNT',NULL,false),
 ('PARTNER_NETTING',1,'D','AP_RECON','AMOUNT','AP',false), ('PARTNER_NETTING',2,'C','AR_RECON','AMOUNT','AR',false);
