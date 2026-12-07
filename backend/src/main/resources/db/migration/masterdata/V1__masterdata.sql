-- Shared master data skeleton. Other modules reference these IDs and never copy the data.
CREATE SCHEMA IF NOT EXISTS masterdata;

CREATE TABLE masterdata.currency (
  code        CHAR(3) PRIMARY KEY CHECK (code ~ '^[A-Z]{3}$'),   -- ISO 4217
  name        TEXT NOT NULL,
  minor_units INT  NOT NULL CHECK (minor_units BETWEEN 0 AND 4),
  active      BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE masterdata.uom (
  code      TEXT PRIMARY KEY CHECK (code ~ '^[A-Z0-9]{1,6}$'),
  name      TEXT NOT NULL,
  dimension TEXT NOT NULL CHECK (dimension IN ('COUNT','MASS','VOLUME','LENGTH','TIME','AREA')),
  active    BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE masterdata.business_partner (
  number       TEXT PRIMARY KEY,                       -- from numbering BUSINESS_PARTNER
  kind         TEXT NOT NULL CHECK (kind IN ('ORGANISATION','PERSON')),
  name         TEXT NOT NULL CHECK (name <> ''),
  tax_id       TEXT,
  country      CHAR(2) CHECK (country ~ '^[A-Z]{2}$'),
  email        TEXT,
  phone        TEXT,
  city         TEXT,
  address      TEXT,
  active       BOOLEAN NOT NULL DEFAULT TRUE,
  created_at   TIMESTAMPTZ NOT NULL,
  created_by   TEXT NOT NULL,
  updated_at   TIMESTAMPTZ NOT NULL,
  updated_by   TEXT NOT NULL,
  version      INT NOT NULL DEFAULT 0
);
CREATE INDEX business_partner_name_idx ON masterdata.business_partner (lower(name));

CREATE TABLE masterdata.business_partner_role (
  bp_number TEXT NOT NULL REFERENCES masterdata.business_partner(number),
  role      TEXT NOT NULL CHECK (role IN ('CUSTOMER','VENDOR','EMPLOYEE','BANK')),
  PRIMARY KEY (bp_number, role)
);

CREATE TABLE masterdata.material (
  number        TEXT PRIMARY KEY,                      -- from numbering MATERIAL
  description   TEXT NOT NULL CHECK (description <> ''),
  material_type TEXT NOT NULL CHECK (material_type IN ('RAW','SEMI','FINISHED','TRADED','SERVICE','MRO')),
  base_uom      TEXT NOT NULL REFERENCES masterdata.uom(code),
  active        BOOLEAN NOT NULL DEFAULT TRUE,
  created_at    TIMESTAMPTZ NOT NULL,
  created_by    TEXT NOT NULL,
  updated_at    TIMESTAMPTZ NOT NULL,
  updated_by    TEXT NOT NULL,
  version       INT NOT NULL DEFAULT 0
);

-- Reference data (ISO 4217 / common units): factual standing data, not customer data.
INSERT INTO masterdata.currency (code, name, minor_units) VALUES
 ('INR','Indian rupee',2),('USD','US dollar',2),('EUR','Euro',2),('GBP','Pound sterling',2),
 ('NOK','Norwegian krone',2),('JPY','Japanese yen',0),('AED','UAE dirham',2),('SGD','Singapore dollar',2);
INSERT INTO masterdata.uom (code, name, dimension) VALUES
 ('EA','Each','COUNT'),('PC','Piece','COUNT'),('KG','Kilogram','MASS'),('G','Gram','MASS'),
 ('L','Litre','VOLUME'),('ML','Millilitre','VOLUME'),('M','Metre','LENGTH'),('HR','Hour','TIME');
