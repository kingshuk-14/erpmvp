-- Wave W4 Product Lifecycle: shape checks for the new document link and document class records, and lookups for alternatives, where-used and document search. ADDITIVE ONLY; the new kinds are empty until their switches are on.
-- Rollback: ALTER TABLE plm.record DROP CONSTRAINT w4_doclink_shape, DROP CONSTRAINT w4_docclass_shape; DROP INDEX plm_w4_doclink_active_idx; DROP INDEX plm_w4_doclink_object_idx; DROP INDEX plm_w4_bom_alt_idx; DROP INDEX plm_w4_doc_class_idx;
ALTER TABLE plm.record ADD CONSTRAINT w4_doclink_shape CHECK (
  kind <> 'DOCLINK' OR (COALESCE(btrim(data ->> 'document') <> '', false) AND COALESCE(btrim(data ->> 'objectKey') <> '', false)
    AND COALESCE(data ->> 'objectType', '') IN ('MATERIAL', 'BOM', 'ROUTING', 'CHANGE', 'EQUIPMENT', 'PROJECT', 'INSPECTION_PLAN', 'OTHER'))
);
ALTER TABLE plm.record ADD CONSTRAINT w4_docclass_shape CHECK (
  kind <> 'ref.DOC_CLASS' OR COALESCE(btrim(data ->> 'name') <> '', false)
);
CREATE UNIQUE INDEX plm_w4_doclink_active_idx ON plm.record ((data ->> 'document'), (data ->> 'objectType'), (data ->> 'objectKey')) WHERE kind = 'DOCLINK' AND status = 'ACTIVE';
CREATE INDEX plm_w4_doclink_object_idx ON plm.record ((data ->> 'objectType'), (data ->> 'objectKey')) WHERE kind = 'DOCLINK' AND status = 'ACTIVE';
CREATE INDEX plm_w4_bom_alt_idx ON plm.record ((data ->> 'material'), (data ->> 'plant'), COALESCE(data ->> 'alternative', '01')) WHERE kind = 'BOM';
CREATE INDEX plm_w4_doc_class_idx ON plm.record ((data ->> 'classCode')) WHERE kind = 'DOCUMENT' AND data ->> 'classCode' IS NOT NULL;
