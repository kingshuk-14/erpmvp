-- Wave B1 (SD-044 / FI-086): credit risk classes are reference records of kind ref.CREDIT_RISK_CLASS in sd.record, and a customer credit profile can name one. Additive: no existing row is touched.
-- Shape of a class: a name, and limits that are non-negative numbers when given. NULL cannot pass (COALESCE).
ALTER TABLE sd.record ADD CONSTRAINT record_credit_risk_class_shape CHECK (
    kind <> 'ref.CREDIT_RISK_CLASS' OR (
        COALESCE(btrim(data ->> 'name') <> '', false)
        AND COALESCE((data->>'maxLimit') IS NULL OR (data->>'maxLimit') ~ '^[0-9]+$', false)
        AND COALESCE((data->>'reviewMonths') IS NULL OR (data->>'reviewMonths') ~ '^[0-9]+$', false)
        AND COALESCE((data->>'maxOverdueDays') IS NULL OR (data->>'maxOverdueDays') ~ '^[0-9]+$', false)));
