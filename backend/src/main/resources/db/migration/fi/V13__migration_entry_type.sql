-- WP-15 (data migration hardening): opening balances and open items loaded by the migration importers become journal entries of their own type MIGRATION (number prefix MG),
-- so that the reconciliation report, the controller sign-off and an audit can find and reverse exactly what a migration posted. The V2 CHECK allowed only five types, so the new value
-- is refused on PostgreSQL unless the constraint is widened here.
-- ADDITIVE in effect: every row that satisfied the old constraint satisfies the new one; existing OPENING entries keep their type. Rollback: re-create the V2 constraint after no
-- journal entry has type MIGRATION (reverse or re-type them first).
ALTER TABLE fi.journal_entry DROP CONSTRAINT journal_entry_type_check;
ALTER TABLE fi.journal_entry ADD CONSTRAINT journal_entry_type_check CHECK (type IN ('STANDARD','ADJUSTING','OPENING','REVERSAL','CLOSING','MIGRATION'));
