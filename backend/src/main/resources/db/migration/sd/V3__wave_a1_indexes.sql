-- Wave A1 (SD-016): change documents of confirmed sales orders are looked up by order. Additive only.
CREATE INDEX record_sochange_order ON sd.record ((data ->> 'order')) WHERE kind = 'SOCHANGE';
