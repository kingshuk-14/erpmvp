-- A-820 (Security/Infra SME, 2026-12-08): forced password change. Additive (expand): a NOT NULL column with a constant default, so existing rows and running replicas are unaffected.
-- Set by an administrator reset and by the creation of a customer-portal login with a handed-over password; cleared by a successful self-service change.
ALTER TABLE iam.app_user ADD COLUMN password_must_change BOOLEAN NOT NULL DEFAULT FALSE;
