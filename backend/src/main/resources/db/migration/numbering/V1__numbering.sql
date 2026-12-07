-- Number ranges: configuration data, never hard-coded. One row per (object, scope, fiscal year).
CREATE SCHEMA IF NOT EXISTS numbering;

CREATE TABLE numbering.number_range (
  id          BIGSERIAL PRIMARY KEY,
  object_key  TEXT NOT NULL CHECK (object_key ~ '^[A-Z][A-Z0-9_]*$'),
  scope       TEXT NOT NULL DEFAULT '*',          -- company code or '*' for global
  fiscal_year INT  NOT NULL DEFAULT 0,            -- 0 = not year-dependent
  prefix      TEXT NOT NULL DEFAULT '',
  pad_length  INT  NOT NULL DEFAULT 6 CHECK (pad_length BETWEEN 1 AND 18),
  next_value  BIGINT NOT NULL DEFAULT 1 CHECK (next_value >= 1),
  max_value   BIGINT NOT NULL DEFAULT 999999999 CHECK (max_value >= 1),
  active      BOOLEAN NOT NULL DEFAULT TRUE,
  description TEXT NOT NULL DEFAULT '',
  version     INT NOT NULL DEFAULT 0,
  UNIQUE (object_key, scope, fiscal_year),
  CHECK (next_value <= max_value + 1)
);

-- Atomically takes the next number. The row lock serialises concurrent callers, and because it runs in the
-- caller's transaction a rolled-back transaction gives its number back (gapless).
CREATE FUNCTION numbering.next_number(p_object TEXT, p_scope TEXT DEFAULT '*', p_fy INT DEFAULT 0)
RETURNS TEXT AS $$
DECLARE r numbering.number_range%ROWTYPE; taken BIGINT;
BEGIN
  SELECT * INTO r FROM numbering.number_range
   WHERE object_key = p_object AND scope = p_scope AND fiscal_year = p_fy FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'No number range configured for % / % / %', p_object, p_scope, p_fy USING ERRCODE = 'P0002';
  END IF;
  IF NOT r.active THEN
    RAISE EXCEPTION 'Number range % / % / % is inactive', p_object, p_scope, p_fy USING ERRCODE = 'P0003';
  END IF;
  IF r.next_value > r.max_value THEN
    RAISE EXCEPTION 'Number range % / % / % is exhausted', p_object, p_scope, p_fy USING ERRCODE = 'P0004';
  END IF;
  taken := r.next_value;
  UPDATE numbering.number_range SET next_value = next_value + 1, version = version + 1 WHERE id = r.id;
  RETURN r.prefix || lpad(taken::text, r.pad_length, '0');
END $$ LANGUAGE plpgsql;

-- Initial DEFAULT configuration (editable in the Admin Console), not business data.
INSERT INTO numbering.number_range (object_key, scope, fiscal_year, prefix, pad_length, next_value, max_value, description) VALUES
 ('BUSINESS_PARTNER', '*', 0, 'BP', 8, 1, 99999999, 'Business partners (customers, vendors, employees, banks)'),
 ('MATERIAL',         '*', 0, 'MAT', 8, 1, 99999999, 'Materials');
