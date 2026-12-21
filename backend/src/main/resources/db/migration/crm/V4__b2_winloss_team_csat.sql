-- Wave B2 CRM: shape checks for competitors, loss reasons, ticket categories, opportunity team shares and satisfaction results. ADDITIVE ONLY.
-- Rollback: ALTER TABLE crm.record DROP CONSTRAINT competitor_shape, lossreason_shape, ticketcategory_shape, oppteam_shape, csat_shape; DROP INDEX csat_ticket_uq, oppteam_member_uq;
ALTER TABLE crm.record ADD CONSTRAINT competitor_shape CHECK (kind <> 'ref.COMPETITOR' OR COALESCE(btrim(data ->> 'name') <> '', false));
ALTER TABLE crm.record ADD CONSTRAINT lossreason_shape CHECK (kind <> 'ref.LOSS_REASON' OR COALESCE(btrim(data ->> 'name') <> '', false));
ALTER TABLE crm.record ADD CONSTRAINT ticketcategory_shape CHECK (kind <> 'ref.TICKET_CATEGORY' OR COALESCE(btrim(data ->> 'name') <> '', false));
ALTER TABLE crm.record ADD CONSTRAINT oppteam_shape CHECK (
  kind <> 'OPPTEAM' OR (COALESCE(btrim(data ->> 'opportunity') <> '', false) AND COALESCE(btrim(data ->> 'user') <> '', false)
                        AND (data ->> 'splitBp') ~ '^[0-9]+$' AND (data ->> 'splitBp')::bigint BETWEEN 0 AND 10000)
);
CREATE UNIQUE INDEX oppteam_member_uq ON crm.record ((data ->> 'opportunity'), (data ->> 'user')) WHERE kind = 'OPPTEAM' AND status = 'ACTIVE';
ALTER TABLE crm.record ADD CONSTRAINT csat_shape CHECK (
  kind <> 'CSAT' OR (COALESCE(btrim(data ->> 'ticket') <> '', false) AND (data ->> 'score') ~ '^[1-5]$')
);
CREATE UNIQUE INDEX csat_ticket_uq ON crm.record ((data ->> 'ticket')) WHERE kind = 'CSAT';
