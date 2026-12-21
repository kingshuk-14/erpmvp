-- Gap wave 3 (HCM): lookups of the new kinds by the fields the services read. Additive and reversible (DROP INDEX); no data changes.
CREATE INDEX IF NOT EXISTS record_nurturelog_candidate ON hcm.record ((data->>'candidate'), (data->>'campaign')) WHERE kind = 'NURTURELOG';
CREATE INDEX IF NOT EXISTS record_preboardtoken_case ON hcm.record ((data->>'onboarding')) WHERE kind = 'PREBOARDTOKEN' AND status = 'OPEN';
CREATE INDEX IF NOT EXISTS record_compoff_expiry ON hcm.record ((data->>'expiresOn')) WHERE kind = 'COMPOFF' AND status = 'APPROVED';
