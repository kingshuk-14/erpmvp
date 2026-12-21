-- Gap wave 2 (FI-081): payment differences on a customer receipt. ADDITIVE: two new posting events, no table or constraint changes, no data.
-- Used only when fi.ar.payment_differences is on (default off) and a tolerance is set (default 0 = refused): the part of an invoice that the customer did not pay is written off
-- (small difference) or booked as bank charge deducted by the payer, and cleared with the receipt and the invoice. The accounts come from the determination keys below.
INSERT INTO fi.posting_event (code, description) VALUES
 ('PAYMENT_DIFFERENCE_WRITEOFF', 'Small difference on a customer receipt written off (difference expense vs customer receivable)'),
 ('BANK_CHARGE_DEDUCTION',       'Bank charge deducted by the payer from a customer receipt (bank charge expense vs customer receivable)');
INSERT INTO fi.posting_event_line (event_code, line_no, side, account_key, component, subledger, optional) VALUES
 ('PAYMENT_DIFFERENCE_WRITEOFF',1,'D','PAYMENT_DIFFERENCE_EXPENSE','AMOUNT',NULL,false), ('PAYMENT_DIFFERENCE_WRITEOFF',2,'C','AR_RECON','AMOUNT','AR',false),
 ('BANK_CHARGE_DEDUCTION',1,'D','BANK_CHARGE_EXPENSE','AMOUNT',NULL,false), ('BANK_CHARGE_DEDUCTION',2,'C','AR_RECON','AMOUNT','AR',false);
