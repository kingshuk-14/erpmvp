-- Business events used by MM (inventory) and SD (cost of sales); variance lines for vendor invoices with a price difference.
INSERT INTO fi.posting_event (code, description) VALUES
 ('GI_DELIVERY',                'Goods issue for a customer delivery (cost of goods sold vs inventory)'),
 ('GI_COST_OBJECT',             'Goods issue to a cost object (material consumption vs inventory)'),
 ('INVENTORY_ADJUSTMENT',       'Inventory count difference (inventory vs inventory differences)');
INSERT INTO fi.posting_event_line (event_code, line_no, side, account_key, component, subledger, optional) VALUES
 ('GI_DELIVERY',1,'D','COGS','VALUE',NULL,false), ('GI_DELIVERY',2,'C','INVENTORY','VALUE',NULL,false),
 ('GI_COST_OBJECT',1,'D','CONSUMPTION','VALUE',NULL,false), ('GI_COST_OBJECT',2,'C','INVENTORY','VALUE',NULL,false),
 ('INVENTORY_ADJUSTMENT',1,'D','INVENTORY','GAIN',NULL,true), ('INVENTORY_ADJUSTMENT',2,'C','INVENTORY_DIFFERENCE','GAIN',NULL,true),
 ('INVENTORY_ADJUSTMENT',3,'D','INVENTORY_DIFFERENCE','LOSS',NULL,true), ('INVENTORY_ADJUSTMENT',4,'C','INVENTORY','LOSS',NULL,true),
 ('INVOICE_RECEIPT',4,'D','PRICE_VARIANCE','VAR_DR',NULL,true), ('INVOICE_RECEIPT',5,'C','PRICE_VARIANCE','VAR_CR',NULL,true);
