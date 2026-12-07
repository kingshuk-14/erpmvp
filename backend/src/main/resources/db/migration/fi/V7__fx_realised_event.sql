-- Realised exchange differences on clearing foreign-currency open items (internal event, used by the clearing only). Accounts come from determination rules.
INSERT INTO fi.posting_event (code, description) VALUES
 ('FX_REALISED', 'Realised exchange differences when foreign-currency open items are cleared (used by the clearing only)')
ON CONFLICT (code) DO NOTHING;
