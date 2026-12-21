-- Wave A1 (CRM-002..CRM-049): lookups and database-level backing for rules the services also check. Additive only; no data is touched.
-- One account record per customer.
CREATE UNIQUE INDEX record_account_customer ON crm.record (partner_id) WHERE kind = 'ACCOUNT';
-- One active owner per account team; a user holds a role on an account at most once while active.
CREATE UNIQUE INDEX record_team_owner ON crm.record (partner_id) WHERE kind = 'ACCOUNT_TEAM' AND status = 'ACTIVE' AND (data ->> 'role') = 'OWNER';
CREATE UNIQUE INDEX record_team_member ON crm.record (partner_id, (data ->> 'user'), (data ->> 'role')) WHERE kind = 'ACCOUNT_TEAM' AND status = 'ACTIVE';
-- Quote versions of an opportunity and the renewal opportunity of a contract or subscription (one open or won renewal per source).
CREATE INDEX record_quote_opportunity ON crm.record ((data ->> 'opportunity')) WHERE kind = 'QUOTE';
CREATE UNIQUE INDEX record_opp_renewal ON crm.record ((data ->> 'renewalOf')) WHERE kind = 'OPPORTUNITY' AND (data ->> 'renewalOf') IS NOT NULL AND status IN ('OPEN', 'WON');
-- Ticket load per agent and queue (routing, workload report).
CREATE INDEX record_ticket_assignee ON crm.record ((data ->> 'assignee'), status) WHERE kind = 'TICKET';
CREATE INDEX record_ticket_queue ON crm.record ((data ->> 'queue'), status) WHERE kind = 'TICKET';
CREATE INDEX record_entitlement_customer ON crm.record (partner_id, status) WHERE kind = 'ENTITLEMENT';
