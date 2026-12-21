-- Wave A1 Finance (FI-055, FI-074, FI-092, FI-002, FI-095, FI-146, FI-082, FI-012). ADDITIVE ONLY: one column with a default, CHECK constraints and unique indexes for the new reference kinds and
-- documents of fi.record, nothing dropped, renamed or rewritten, no data ships. Rollback: drop the named constraints and indexes and the column; the application of the previous version never writes these kinds.

-- FI-012: a G/L account can be flagged for deletion (only a blocked account, see the check). A flagged account stays in the books; no physical delete exists.
ALTER TABLE fi.account ADD COLUMN deletion_flag BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE fi.account ADD CONSTRAINT account_deletion_flag_blocked CHECK (NOT deletion_flag OR NOT active);

-- FI-055 payment terms: a name, whole net days (0-3650), a known baseline rule; the instalment text and the discount tiers are validated by the application (they are recorded only).
ALTER TABLE fi.record ADD CONSTRAINT paymentterm_shape CHECK (
  kind <> 'ref.PAYMENT_TERM' OR (
    COALESCE(btrim(data ->> 'name') <> '', false)
    AND COALESCE((data ->> 'netDays') ~ '^[0-9]{1,4}$', false)
    AND ((data ->> 'baseline') IS NULL OR (data ->> 'baseline') IN ('ITEM_DATE', 'MONTH_END'))
    AND ((data ->> 'discount1Bp') IS NULL OR (data ->> 'discount1Bp') ~ '^[0-9]{1,5}$')
    AND ((data ->> 'discount2Bp') IS NULL OR (data ->> 'discount2Bp') ~ '^[0-9]{1,5}$')
  )
);

-- FI-092 house bank and bank account.
ALTER TABLE fi.record ADD CONSTRAINT housebank_shape CHECK (kind <> 'ref.HOUSE_BANK' OR COALESCE(btrim(data ->> 'name') <> '', false));
ALTER TABLE fi.record ADD CONSTRAINT bankaccount_shape CHECK (
  kind <> 'ref.BANK_ACCOUNT' OR (
    COALESCE((data ->> 'glAccount') ~ '^[1-5][0-9]{5}$', false)
    AND COALESCE(btrim(data ->> 'houseBank') <> '', false)
    AND COALESCE(btrim(data ->> 'companyCode') <> '', false)
    AND COALESCE((data ->> 'accountNumber') ~ '^[A-Za-z0-9-]{4,34}$', false)
    AND COALESCE((data ->> 'currency') ~ '^[A-Z]{3}$', false)
    AND ((data ->> 'accountType') IS NULL OR (data ->> 'accountType') IN ('CURRENT', 'SAVINGS', 'CASH_CREDIT', 'DEPOSIT', 'OTHER'))
  )
);
-- One active bank account per G/L account and company code.
CREATE UNIQUE INDEX record_bankaccount_gl ON fi.record ((data ->> 'companyCode'), (data ->> 'glAccount')) WHERE kind = 'ref.BANK_ACCOUNT' AND status = 'ACTIVE';

-- FI-002 account alias: which numbering it belongs to and the six-digit account it maps to.
ALTER TABLE fi.record ADD CONSTRAINT accountalias_shape CHECK (
  kind <> 'ref.ACCOUNT_ALIAS' OR (
    COALESCE((data ->> 'account') ~ '^[1-5][0-9]{5}$', false)
    AND COALESCE((data ->> 'chart') IN ('LEGACY', 'GROUP', 'COUNTRY'), false)
  )
);

-- FI-095 bank matching rule.
ALTER TABLE fi.record ADD CONSTRAINT bankmatchrule_shape CHECK (
  kind <> 'ref.BANK_MATCH_RULE' OR (
    COALESCE(length(btrim(data ->> 'contains')) >= 3, false)
    AND COALESCE((data ->> 'category') IN ('PAYROLL', 'CHARGES', 'TRANSFER', 'OTHER'), false)
    AND COALESCE(btrim(data ->> 'reason') <> '', false)
    AND ((data ->> 'direction') IS NULL OR (data ->> 'direction') IN ('IN', 'OUT', 'ANY'))
  )
);

-- FI-146 master data change request: its statuses and the kind it may change.
ALTER TABLE fi.record ADD CONSTRAINT record_status_masterchange CHECK (kind <> 'MASTER_CHANGE' OR status IN ('DRAFT', 'APPLIED', 'REJECTED'));
ALTER TABLE fi.record ADD CONSTRAINT masterchange_shape CHECK (
  kind <> 'MASTER_CHANGE' OR COALESCE((data ->> 'kind') IN ('PAYMENT_TERM', 'VENDOR_FI', 'CUSTOMER_FI', 'CUSTOMER_SHIPTO', 'HOUSE_BANK', 'BANK_ACCOUNT', 'BANK_MATCH_RULE', 'ACCOUNT_ALIAS'), false)
);

-- FI-082 dunning state: the level last issued for a customer invoice (internal record, one per company and invoice).
ALTER TABLE fi.record ADD CONSTRAINT dunningstate_shape CHECK (
  kind <> 'DUNNING_STATE' OR (
    status = 'ACTIVE'
    AND COALESCE((data ->> 'lastLevel') ~ '^[1-9][0-9]{0,2}$', false)
    AND COALESCE((data ->> 'lastDate') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$', false)
    AND COALESCE(btrim(data ->> 'customer') <> '', false)
  )
);
