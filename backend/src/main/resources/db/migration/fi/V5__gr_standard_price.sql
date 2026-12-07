-- Goods receipt of a material under standard price control: stock at standard, GR/IR at the order price, the difference to price variance.
INSERT INTO fi.posting_event (code, description) VALUES
 ('GR_FOR_PO_STD',              'Goods receipt against a purchase order for a standard-price material (stock at standard, GR/IR at order price, price variance)');
INSERT INTO fi.posting_event_line (event_code, line_no, side, account_key, component, subledger, optional) VALUES
 ('GR_FOR_PO_STD',1,'D','INVENTORY','STD_VALUE',NULL,true), ('GR_FOR_PO_STD',2,'C','GR_IR_CLEARING','PO_VALUE',NULL,true),
 ('GR_FOR_PO_STD',3,'D','PRICE_VARIANCE','VAR_DR',NULL,true), ('GR_FOR_PO_STD',4,'C','PRICE_VARIANCE','VAR_CR',NULL,true);
