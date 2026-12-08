-- Service receipt against a purchase order (WP-05, A-400): expense on the receipt, GR/IR accrual until the vendor invoice clears it with the existing INVOICE_RECEIPT event.
INSERT INTO fi.posting_event (code, description) VALUES
 ('GR_SERVICE', 'Service receipt against a purchase order (expense by service type vs GR/IR accrual)');
INSERT INTO fi.posting_event_line (event_code, line_no, side, account_key, component, subledger, optional) VALUES
 ('GR_SERVICE',1,'D','EXPENSE','VALUE',NULL,false), ('GR_SERVICE',2,'C','GR_IR_CLEARING','VALUE',NULL,false);
