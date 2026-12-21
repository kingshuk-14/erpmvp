-- Wave W2 CRM: shape checks for consent, ticket time, target groups, mailings, web forms and service rates. ADDITIVE ONLY (checks and indexes; no column changes, the fields live in the jsonb of crm.record). Every check is null-safe.
-- Rollback: ALTER TABLE crm.record DROP CONSTRAINT consent_shape, tickettime_shape, targetgroup_shape, mailing_shape, webform_shape, servicerate_shape; DROP INDEX tickettime_ticket_ix, lead_email_open_ix;
ALTER TABLE crm.record ADD CONSTRAINT consent_shape CHECK (kind NOT IN ('LEAD', 'CONTACT') OR data ->> 'consent' IS NULL OR (data ->> 'consent') IN ('UNKNOWN', 'OPT_IN', 'OPT_OUT'));
ALTER TABLE crm.record ADD CONSTRAINT tickettime_shape CHECK (
  kind <> 'TICKET_TIME' OR COALESCE(btrim(data ->> 'ticket') <> '' AND (data ->> 'minutes') ~ '^[0-9]+$' AND (data ->> 'minutes')::bigint BETWEEN 1 AND 1440
                                   AND (status <> 'BILLED' OR btrim(COALESCE(data ->> 'invoice', '')) <> '')
                                   AND (data ->> 'ratePerHour' IS NULL OR (data ->> 'ratePerHour') ~ '^[0-9]+$'), false)
);
CREATE INDEX tickettime_ticket_ix ON crm.record ((data ->> 'ticket')) WHERE kind = 'TICKET_TIME';
ALTER TABLE crm.record ADD CONSTRAINT targetgroup_shape CHECK (
  kind <> 'TARGET_GROUP' OR COALESCE((data ->> 'audience') IN ('LEADS', 'CONTACTS', 'BOTH') AND (data ->> 'channel') IN ('EMAIL', 'SMS', 'WHATSAPP'), false)
);
ALTER TABLE crm.record ADD CONSTRAINT mailing_shape CHECK (
  kind <> 'MAILING' OR COALESCE(btrim(data ->> 'targetGroup') <> '' AND btrim(data ->> 'subject') <> '' AND (status <> 'SENT' OR (data ->> 'sentOn') IS NOT NULL), false)
);
ALTER TABLE crm.record ADD CONSTRAINT webform_shape CHECK (kind <> 'ref.WEB_FORM' OR COALESCE(btrim(data ->> 'name') <> '', false));
ALTER TABLE crm.record ADD CONSTRAINT servicerate_shape CHECK (
  kind <> 'ref.SERVICE_RATE' OR COALESCE(btrim(data ->> 'name') <> '' AND (data ->> 'ratePerHour') ~ '^[0-9]+$' AND btrim(data ->> 'currency') <> '', false)
);
CREATE INDEX lead_email_open_ix ON crm.record (lower(data ->> 'email')) WHERE kind = 'LEAD' AND status IN ('NEW', 'QUALIFIED');
