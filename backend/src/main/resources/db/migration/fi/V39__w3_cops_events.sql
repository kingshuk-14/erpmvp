-- Gap wave 3 (CO-027 order settlement, CO-036 work in progress, intercompany recharge, PS settlement to the ledger): posting events that the Controlling and Project System engines post with. Moved here from docs/gapW3/FI_POSTING_EVENTS_FOR_INTEGRATOR.sql by the integrator.
-- ADDITIVE: new posting events and their lines only; no table or constraint change, no data, NO account mapping (a new event refuses to post until the finance owner maps its keys in account determination:
-- PS_SETTLEMENT_GL SETTLEMENT_RECEIVER and PROJECT_COST_CLEARING; CO_SETTLEMENT_GL SETTLEMENT_RECEIVER and ORDER_COST_CLEARING; IC_RECHARGE_PROVIDER IC_RECEIVABLE and IC_RECHARGE_INCOME; IC_RECHARGE_RECEIVER IC_RECHARGE_EXPENSE and IC_PAYABLE; CO_WIP_BUILD ORDER_WIP and WIP_COST_RELIEF; CO_WIP_RELEASE the same two).
-- Used only behind switches that ship off: ps.settlement.gl_enabled, co.order.settle_to_ledger, co.ic.recharge_enabled, co.wip.ledger_enabled. Until the keys are mapped every posting of these events is refused by PostingApi (fail closed).
-- Rollback: DELETE FROM fi.posting_event_line WHERE event_code IN ('PS_SETTLEMENT_GL','CO_SETTLEMENT_GL','IC_RECHARGE_PROVIDER','IC_RECHARGE_RECEIVER','CO_WIP_BUILD','CO_WIP_RELEASE'); DELETE FROM fi.posting_event WHERE code IN (same list) (only while no determination rule or entry refers to them).
INSERT INTO fi.posting_event (code, description) VALUES
 ('PS_SETTLEMENT_GL',      'Settlement of project cost to a general ledger receiver (receiver account by settlement category vs project cost clearing); behind ps.settlement.gl_enabled'),
 ('CO_SETTLEMENT_GL',      'Settlement of an internal order to a general ledger receiver (receiver account by settlement category vs order cost clearing); behind co.order.settle_to_ledger'),
 ('IC_RECHARGE_PROVIDER',  'Intercompany recharge, providing company: intercompany receivable vs recharge income; behind co.ic.recharge_enabled'),
 ('IC_RECHARGE_RECEIVER',  'Intercompany recharge, receiving company: recharge expense vs intercompany payable; behind co.ic.recharge_enabled'),
 ('CO_WIP_BUILD',          'Work in progress of internal orders, increase at period end: work in progress vs WIP cost relief; behind co.wip.ledger_enabled'),
 ('CO_WIP_RELEASE',        'Work in progress of internal orders, decrease at period end: WIP cost relief vs work in progress; behind co.wip.ledger_enabled');
INSERT INTO fi.posting_event_line (event_code, line_no, side, account_key, component, subledger, optional) VALUES
 ('PS_SETTLEMENT_GL',1,'D','SETTLEMENT_RECEIVER','VALUE',NULL,false), ('PS_SETTLEMENT_GL',2,'C','PROJECT_COST_CLEARING','VALUE',NULL,false),
 ('CO_SETTLEMENT_GL',1,'D','SETTLEMENT_RECEIVER','VALUE',NULL,false), ('CO_SETTLEMENT_GL',2,'C','ORDER_COST_CLEARING','VALUE',NULL,false),
 ('IC_RECHARGE_PROVIDER',1,'D','IC_RECEIVABLE','VALUE',NULL,false), ('IC_RECHARGE_PROVIDER',2,'C','IC_RECHARGE_INCOME','VALUE',NULL,false),
 ('IC_RECHARGE_RECEIVER',1,'D','IC_RECHARGE_EXPENSE','VALUE',NULL,false), ('IC_RECHARGE_RECEIVER',2,'C','IC_PAYABLE','VALUE',NULL,false),
 ('CO_WIP_BUILD',1,'D','ORDER_WIP','VALUE',NULL,false), ('CO_WIP_BUILD',2,'C','WIP_COST_RELIEF','VALUE',NULL,false),
 ('CO_WIP_RELEASE',1,'D','WIP_COST_RELIEF','VALUE',NULL,false), ('CO_WIP_RELEASE',2,'C','ORDER_WIP','VALUE',NULL,false);
