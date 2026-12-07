-- Organisation structure: company code -> plant -> storage location; cost / profit centres per company code.
-- Currency validity is checked in the service through masterdata.api (no cross-schema joins).
CREATE SCHEMA IF NOT EXISTS org;

CREATE TABLE org.company_code (
  code       TEXT PRIMARY KEY CHECK (code ~ '^[A-Z0-9]{2,6}$'),
  name       TEXT NOT NULL CHECK (name <> ''),
  country    CHAR(2) NOT NULL CHECK (country ~ '^[A-Z]{2}$'),
  currency   CHAR(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
  active     BOOLEAN NOT NULL DEFAULT TRUE,
  version    INT NOT NULL DEFAULT 0
);

CREATE TABLE org.plant (
  code         TEXT PRIMARY KEY CHECK (code ~ '^[A-Z0-9]{2,6}$'),
  company_code TEXT NOT NULL REFERENCES org.company_code(code),
  name         TEXT NOT NULL CHECK (name <> ''),
  country      CHAR(2) NOT NULL CHECK (country ~ '^[A-Z]{2}$'),
  active       BOOLEAN NOT NULL DEFAULT TRUE,
  version      INT NOT NULL DEFAULT 0
);

CREATE TABLE org.storage_location (
  plant_code TEXT NOT NULL REFERENCES org.plant(code),
  code       TEXT NOT NULL CHECK (code ~ '^[A-Z0-9]{2,6}$'),
  name       TEXT NOT NULL CHECK (name <> ''),
  active     BOOLEAN NOT NULL DEFAULT TRUE,
  version    INT NOT NULL DEFAULT 0,
  PRIMARY KEY (plant_code, code)
);

CREATE TABLE org.cost_centre (
  code         TEXT PRIMARY KEY CHECK (code ~ '^[A-Z0-9]{2,10}$'),
  company_code TEXT NOT NULL REFERENCES org.company_code(code),
  name         TEXT NOT NULL CHECK (name <> ''),
  active       BOOLEAN NOT NULL DEFAULT TRUE,
  version      INT NOT NULL DEFAULT 0
);

CREATE TABLE org.profit_centre (
  code         TEXT PRIMARY KEY CHECK (code ~ '^[A-Z0-9]{2,10}$'),
  company_code TEXT NOT NULL REFERENCES org.company_code(code),
  name         TEXT NOT NULL CHECK (name <> ''),
  active       BOOLEAN NOT NULL DEFAULT TRUE,
  version      INT NOT NULL DEFAULT 0
);
