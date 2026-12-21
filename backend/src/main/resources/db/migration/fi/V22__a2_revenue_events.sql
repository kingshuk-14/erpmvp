-- Wave A2 revenue and billing (A-1301, A-1330..A-1349). ADDITIVE ONLY: five posting event templates. No account is mapped here: the owner maps the keys in account determination,
-- and until a key is mapped a posting of the event is refused (fail closed). Nothing posts unless a flag that defaults to OFF is turned on (sd.memo_request.enabled for the debit memo,
-- fi.revenue.recognition.enabled, which needs the signed method, for the RA_* events). Existing events and ledger rows are untouched.
-- Rollback: DELETE FROM fi.posting_event_line WHERE event_code IN (...); DELETE FROM fi.posting_event WHERE code IN (...) (only while no determination rule or entry refers to them).
INSERT INTO fi.posting_event (code, description) VALUES
 ('SALES_DEBIT_MEMO',     'Customer debit memo (customer receivable vs revenue and output tax); mirror of SALES_CREDIT_MEMO, behind sd.memo_request.enabled'),
 ('RA_CONTRACT_ASSET',    'Revenue recognised ahead of billing (contract asset vs revenue), results analysis run, reversed in the next period'),
 ('RA_CONTRACT_LIABILITY','Billing ahead of performance (revenue vs contract liability), results analysis run, reversed in the next period'),
 ('RA_DEFERRED_REVENUE',  'Billing in advance of a ratable obligation (revenue vs deferred revenue), results analysis run, reversed in the next period'),
 ('RA_WIP',               'Contract-fulfilment cost held until revenue is recognised (contract WIP vs cost deferral), reversed in the next period');
INSERT INTO fi.posting_event_line (event_code, line_no, side, account_key, component, subledger, optional) VALUES
 ('SALES_DEBIT_MEMO',1,'D','AR_RECON','GROSS','AR',false), ('SALES_DEBIT_MEMO',2,'C','REVENUE','NET',NULL,false), ('SALES_DEBIT_MEMO',3,'C','OUTPUT_TAX','TAX',NULL,true),
 ('RA_CONTRACT_ASSET',1,'D','CONTRACT_ASSET','VALUE',NULL,false), ('RA_CONTRACT_ASSET',2,'C','REVENUE','VALUE',NULL,false),
 ('RA_CONTRACT_LIABILITY',1,'D','REVENUE','VALUE',NULL,false), ('RA_CONTRACT_LIABILITY',2,'C','CONTRACT_LIABILITY','VALUE',NULL,false),
 ('RA_DEFERRED_REVENUE',1,'D','REVENUE','VALUE',NULL,false), ('RA_DEFERRED_REVENUE',2,'C','DEFERRED_REVENUE','VALUE',NULL,false),
 ('RA_WIP',1,'D','CONTRACT_WIP','VALUE',NULL,false), ('RA_WIP',2,'C','CONTRACT_COST_DEFERRAL','VALUE',NULL,false);
