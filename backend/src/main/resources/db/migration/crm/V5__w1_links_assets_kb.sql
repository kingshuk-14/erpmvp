-- Wave W1 CRM: shape checks and uniqueness for contact links, installed assets, knowledge articles, territories, canned replies, automation rules and the NPS answer. ADDITIVE ONLY.
-- Rollback: ALTER TABLE crm.record DROP CONSTRAINT contactlink_shape, asset_shape, kb_shape, territory_shape, cannedreply_shape, automation_shape, csat_nps_shape; DROP INDEX contactlink_uq, contactlink_primary_uq, asset_serial_uq, kb_title_uq;
ALTER TABLE crm.record ADD CONSTRAINT contactlink_shape CHECK (
  kind <> 'CONTACT_LINK' OR (COALESCE(btrim(data ->> 'contact') <> '', false) AND COALESCE(btrim(data ->> 'customer') <> '', false))
);
CREATE UNIQUE INDEX contactlink_uq ON crm.record ((data ->> 'contact'), (data ->> 'customer')) WHERE kind = 'CONTACT_LINK' AND status = 'ACTIVE';
CREATE UNIQUE INDEX contactlink_primary_uq ON crm.record ((data ->> 'customer')) WHERE kind = 'CONTACT_LINK' AND status = 'ACTIVE' AND data ->> 'primary' = 'true';
ALTER TABLE crm.record ADD CONSTRAINT asset_shape CHECK (
  kind <> 'INSTALLED_ASSET' OR (COALESCE(btrim(data ->> 'customer') <> '', false) AND COALESCE(btrim(data ->> 'product') <> '', false))
);
CREATE UNIQUE INDEX asset_serial_uq ON crm.record ((data ->> 'customer'), (data ->> 'product'), (data ->> 'serialNo')) WHERE kind = 'INSTALLED_ASSET' AND status = 'ACTIVE' AND COALESCE(btrim(data ->> 'serialNo'), '') <> '';
ALTER TABLE crm.record ADD CONSTRAINT kb_shape CHECK (
  kind <> 'KB_ARTICLE' OR (COALESCE(btrim(data ->> 'title') <> '', false) AND COALESCE(btrim(data ->> 'body') <> '', false))
);
CREATE UNIQUE INDEX kb_title_uq ON crm.record (lower(data ->> 'title')) WHERE kind = 'KB_ARTICLE' AND status <> 'RETIRED';
ALTER TABLE crm.record ADD CONSTRAINT territory_shape CHECK (kind <> 'ref.TERRITORY' OR (COALESCE(btrim(data ->> 'name') <> '', false) AND COALESCE((data ->> 'sequence') ~ '^[0-9]+$', false)));
ALTER TABLE crm.record ADD CONSTRAINT cannedreply_shape CHECK (kind <> 'ref.CANNED_REPLY' OR (COALESCE(btrim(data ->> 'name') <> '', false) AND COALESCE(btrim(data ->> 'body') <> '', false)));
ALTER TABLE crm.record ADD CONSTRAINT automation_shape CHECK (
  kind <> 'ref.AUTOMATION_RULE' OR COALESCE((data ->> 'object') IN ('LEAD', 'OPPORTUNITY', 'TICKET') AND (data ->> 'event') IN ('SAVE', 'TRANSITION')
                                    AND (data ->> 'action') IN ('SET_FIELD', 'CREATE_TASK', 'NOTIFY', 'BLOCK', 'ROUTE_APPROVAL') AND (data ->> 'sequence') ~ '^[0-9]+$', false)
);
ALTER TABLE crm.record ADD CONSTRAINT csat_nps_shape CHECK (kind <> 'CSAT' OR data ->> 'npsScore' IS NULL OR (data ->> 'npsScore') ~ '^([0-9]|10)$');
