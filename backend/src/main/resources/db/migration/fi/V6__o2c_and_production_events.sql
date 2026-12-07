-- Order-to-cash and plan-to-produce business events (posting templates). Account mapping is configuration (determination rules).
INSERT INTO fi.posting_event (code, description) VALUES
 ('SALES_CREDIT_MEMO',          'Customer credit memo (revenue and output tax reversed against the customer receivable)'),
 ('GI_RETURN_DELIVERY',         'Customer return back into stock (inventory vs cost of goods sold)'),
 ('GI_PRODUCTION',              'Component issue to a production order (work in progress vs inventory)'),
 ('PRODUCTION_ACTIVITY',        'Activity cost confirmed on a production order (work in progress vs activity absorption)'),
 ('GR_PRODUCTION',              'Finished goods receipt from a production order (inventory vs work in progress)'),
 ('PRODUCTION_VARIANCE',        'Production order settlement (variance against work in progress)');
INSERT INTO fi.posting_event_line (event_code, line_no, side, account_key, component, subledger, optional) VALUES
 ('SALES_CREDIT_MEMO',1,'D','REVENUE','NET',NULL,false), ('SALES_CREDIT_MEMO',2,'D','OUTPUT_TAX','TAX',NULL,true),
 ('SALES_CREDIT_MEMO',3,'C','AR_RECON','GROSS','AR',false),
 ('GI_RETURN_DELIVERY',1,'D','INVENTORY','VALUE',NULL,false), ('GI_RETURN_DELIVERY',2,'C','COGS','VALUE',NULL,false),
 ('GI_PRODUCTION',1,'D','WIP','VALUE',NULL,false), ('GI_PRODUCTION',2,'C','INVENTORY','VALUE',NULL,false),
 ('PRODUCTION_ACTIVITY',1,'D','WIP','VALUE',NULL,false), ('PRODUCTION_ACTIVITY',2,'C','ACTIVITY_ABSORPTION','VALUE',NULL,false),
 ('GR_PRODUCTION',1,'D','INVENTORY','VALUE',NULL,false), ('GR_PRODUCTION',2,'C','WIP','VALUE',NULL,false),
 ('PRODUCTION_VARIANCE',1,'D','PRODUCTION_VARIANCE','VAR_DR',NULL,true), ('PRODUCTION_VARIANCE',2,'C','WIP','VAR_DR',NULL,true),
 ('PRODUCTION_VARIANCE',3,'D','WIP','VAR_CR',NULL,true), ('PRODUCTION_VARIANCE',4,'C','PRODUCTION_VARIANCE','VAR_CR',NULL,true);
