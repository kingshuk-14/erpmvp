-- Service receipt with a blank service type (A-764, wave 9). ADDITIVE: one new posting event; GR_SERVICE is unchanged.
-- A blank type no longer falls to the default expense account: it is posted Dr SERVICE_SUSPENSE / Cr GR/IR clearing, a key that has NO default account (the owner maps it in the Admin Console;
-- until then the receipt is refused: fail closed) and is listed in the weekly unmapped-service-spend report.
INSERT INTO fi.posting_event (code, description) VALUES
 ('GR_SERVICE_SUSPENSE', 'Service receipt without a service type (suspense vs GR/IR accrual; reported weekly as unmapped spend)');
INSERT INTO fi.posting_event_line (event_code, line_no, side, account_key, component, subledger, optional) VALUES
 ('GR_SERVICE_SUSPENSE',1,'D','SERVICE_SUSPENSE','VALUE',NULL,false), ('GR_SERVICE_SUSPENSE',2,'C','GR_IR_CLEARING','VALUE',NULL,false);
