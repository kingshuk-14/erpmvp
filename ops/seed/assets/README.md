# Fixed-asset class table seed (A-13) - UNSIGNED

`ASSETCLASS_seed.json` holds the rows of the CA schedule (books: Schedule II life, 5% residual, straight line; book 2: Income-tax block rate on written-down value). Leasehold improvements use the
shorter of the lease term and the useful life with residual 0. The building row is for OWNED property only (30 or 60 years: set the life on the asset). Every rate is a configuration row with an
effective date (`effectiveFrom` 2026-04-01); no rate is in code. Book 2 is tracked in the asset sub-ledger and NEVER posts to the general ledger.

**The table is unsigned.** `signOffName`, `signOffMembership` and `signOffDate` are blank and stay blank in this repository. The signing accountant checks each rate against the Income-tax Rules in
force on the date of seeding and enters all three in the Admin Console. Until then depreciation runs and the ASSET_OPENING importer refuse the table, unless `fi.asset.allow_unsigned_rates` is true
(default false; a dev or demo environment may set it). Settlement of capex orders to assets (A-200) stays off until the table is signed.

Load: `POST /api/config/reference/fi/ASSET_CLASS` with each element of `codes` (needs `fi.assetclass.update`).
