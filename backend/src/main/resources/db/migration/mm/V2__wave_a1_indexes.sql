-- Wave A1 (MM-031): change documents of released purchase orders are looked up by order. Additive only.
CREATE INDEX record_pochange_po ON mm.record ((data ->> 'po')) WHERE kind = 'POCHANGE';
