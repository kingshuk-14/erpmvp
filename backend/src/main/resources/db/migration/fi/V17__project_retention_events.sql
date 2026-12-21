-- Project billing with retention held as a separate receivable (A-32, wave 9). ADDITIVE: two new posting events; nothing existing changes.
-- Used only when ps.billing.retention_receivable is on (default off): the stage invoice books the withheld retention to the RETENTION_RECEIVABLE key (revenue is recognised for the whole work done,
-- retention is never netted against it); the release invoice moves it to the customer receivable (with the invoice's own due date) and carries the tax then.
INSERT INTO fi.posting_event (code, description) VALUES
 ('PROJECT_STAGE_BILLING',      'Project stage invoice with retention held (customer receivable and retention receivable vs revenue and output tax)'),
 ('PROJECT_RETENTION_RELEASE',  'Release of project retention (customer receivable vs retention receivable and output tax)');
INSERT INTO fi.posting_event_line (event_code, line_no, side, account_key, component, subledger, optional) VALUES
 ('PROJECT_STAGE_BILLING',1,'D','AR_RECON','GROSS','AR',false), ('PROJECT_STAGE_BILLING',2,'D','RETENTION_RECEIVABLE','RETENTION',NULL,false),
 ('PROJECT_STAGE_BILLING',3,'C','REVENUE','WORK',NULL,false), ('PROJECT_STAGE_BILLING',4,'C','OUTPUT_TAX','TAX',NULL,true),
 ('PROJECT_RETENTION_RELEASE',1,'D','AR_RECON','GROSS','AR',false), ('PROJECT_RETENTION_RELEASE',2,'C','RETENTION_RECEIVABLE','NET',NULL,false),
 ('PROJECT_RETENTION_RELEASE',3,'C','OUTPUT_TAX','TAX',NULL,true);
