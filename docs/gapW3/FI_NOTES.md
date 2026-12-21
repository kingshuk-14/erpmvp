# FI wave 3 (large design) - notes

Branch `gapW3-fi-large` (worktree w60). Migrations used: V36 (nine posting events with lines, no account mapping), V37 (immutability trigger and unique source index for non-leading ledger entries, kind NLE in fi.record).

## Built (service, engine documents, controller, tests; every switch default off)

| Gap | What | Test |
|---|---|---|
| FI-105 | Depreciation areas: ref kinds FI_DEP_AREA, FI_ASSET_AREA; document DEPAREARUN; BOOK/TAX/GROUP types; derived areas (share of parent); a TAX area never posts; a ledger-bound area posts through `NonLeadingLedgerApi` (currently fail-closed placeholder) | FiW3AssetsTest |
| FI-106 | Methods straight-line, WDV, units, manual, none from FI_DEP_METHOD + FI_DEP_RULE; no rate ships; unsigned rule refused unless `fi.asset.allow_unsigned_rates`; prospective life change | FiW3AssetsTest |
| FI-110 | AUC document, line-item settlement to a new or existing asset, `AucApi` fail-closed | FiW3AssetsTest |
| FI-111 | ASSETRETIRE: sale, scrap, without revenue, partial (basis points) | FiW3AssetsTest |
| FI-113 | ASSETIMPAIR: impairment, reversal, netted revaluation | FiW3AssetsTest |
| FI-107 | Tax block workings compute/commit, never posts, refuses unsigned | FiW3AssetsTest |
| FI-117 | LEASE: commencement, schedule, payment, remeasurement, maturity, end | FiW3AssetsTest |

16 tests in FiW3AssetsTest, 4 in FiW3LedgersTest, 2 in FiW3CurrencyTest; full stand-in suite 1549 passed, 0 failed (includes PermissionLintTest, ModuleBoundaryTest, WiringTest).

| FI-039 | Leading/non-leading ledgers: FI_LEDGER, FI_ACCOUNTING_PRINCIPLE; `NonLeadingLedgerService` (NonLeadingLedgerApi) appends entries (kind NLE) with a per-(company, ledger) hash chain, DB-immutable (V37); trial balance, comparison with the leading ledger, chain verify; area runs post here. Leading ledger untouched (chain-identical test) | FiW3LedgersTest |
| FI-040 | FI_LEDGER_GROUP, `ledgersOfGroup`; principle scope (ALL/IND_AS/US_GAAP) selects what a mirror copies | FiW3LedgersTest |
| FI-041 | LEDGERADJ document posts a balanced adjustment to one non-leading ledger; mirror from the leading ledger is idempotent | FiW3LedgersTest |

| FI-142 | Translation report: leading ledger trial balance into another currency, closing/average/historical rate types from configuration (none ship), cumulative translation adjustment as the balancing difference. Report only, nothing posted; equity at the historical rate valid on the report date (no equity-movement history) | FiW3CurrencyTest |

Switch: `fi.ledger.nonleading.enabled` (default off). Permissions: fi.ledgeradj.post (engine), fi.ledgers.report/mirror/verify, fi.translation.report (controller); also switches fi.translation.enabled and rate-type keys fi.translation.closing_rate_type/average_rate_type/historical_rate_type. Approval A-2107 covers the design. A non-leading posting uses the leading account determination (same keys); per-ledger account mapping is not built.

## Built in slice 2 (every switch default off, identical-ledger tests where a posting path is touched)

| Gap | What | Test |
|---|---|---|
| FI-016 | Account currency check in PostingControlService; balances in account currency | FiW3AccountCurrencyTest |
| FI-008 | Zero balancing only (clearing lines per profit centre and segment; one currency per document; reversals and OPENING/MIGRATION/CLOSING skipped). NOT true splitting | FiW3ZeroBalanceTest |
| FI-141 | Consolidation: PL pair and investment/equity elimination with NCI and goodwill, report only | FiW3ConsolidationTest |
| FI-010 | CCJOURNAL: one entry per company with IC clearing line | FiW3CrossCompanyTest |
| FI-063 | Payment files from pay runs, status import | FiW3BankTest |
| FI-090 | Virtual accounts: propose and create receipts | FiW3BankTest |
| FI-089 | ADVRECEIPT: advance, tax adjust, apply, refund | FiW3ArTest |
| FI-070 | PAYROLLJRN payroll journal | FiW3ArTest |
| FI-102 | NETTING partner netting | FiW3ArTest |
| FI-127, 126, 167, 129 | Statutory workings TCS, GST on advance, late interest, remittance, advance tax, deferred tax; STATWORK commit | FiW3StatutoryTest |
| FI-134, 165, 166, 147, 153, 158 | Disclosure register, equity statement, archive manifest and verify, 26AS and GST history ref kinds, mail | FiW3DisclosureTest |
| FI-117 ext | Short-term and low-value exemption | FiW3LeaseExemptionTest |

Also: importers (ids 1926-1936), UI pages (modules/w3/fiSpecs.js and fiActions.jsx, 19 report pages, 9 action pages, menu entries and document list entries), PostgreSQL scenario PostgresW3FiBTest.

Migration: V38 (events CUSTOMER_ADVANCE, CUSTOMER_ADVANCE_TAX_ADJUST, CUSTOMER_ADVANCE_REFUND, PAYROLL_JOURNAL, PARTNER_NETTING, LEASE_EXEMPT_PAYMENT, with lines; no account mapping).

Switches: fi.account.currency.enabled, fi.ledger.zerobalance.enabled/account, fi.consolidation.rules.enabled, fi.crosscompany.enabled, fi.bank.payfile.enabled, fi.bank.virtual_accounts.enabled, fi.ar.advance.enabled, fi.payroll.posting.enabled, fi.netting.enabled, fi.statutory.enabled (+ allow_unsigned_rules), fi.disclosure.enabled, fi.archive.enabled (+ retention_years), fi.mail.enabled, fi.lease.short_term_max_months, fi.lease.low_value_max_minor.

Permissions to seed (engine): fi.advreceipt.post/apply/taxadjust/refund, fi.payrolljrn.post, fi.netting.post, fi.ccjournal.post, plus auto permissions of the new ref kinds and documents. Controller: fi.statutory.compute/commit/read, fi.payfile.generate/read/status, fi.virtualaccount.run, fi.accountcurrency.report, fi.consolidation.extended, fi.disclosure.register/equity, fi.archive.create/verify, fi.mail.send.

Not built: FI-163 (rate feed lives in masterdata, needs external feed), FI-099 (external bank adapter; BankConnector stub only), FI-130 (sales-tax engine), true document splitting, lease early termination, foreign-currency and index-linked leases (remeasure covers index changes). FI-159 not built. The deferred-tax engine needs a line array, so it has no form page (API only).

Integrator: regenerate OpenAPI and client once; seed role permissions; per-event account mapping is needed before any switch is turned on; bank payment files need a bank adapter for transmission.

## Partly built (gaps in slice 1)
- Leases: index-linked payments, foreign currency, early termination. Interest is recognised when the payment is booked.
- Impairment reversal is capped at the unreversed impairment, not the no-impairment carrying amount. Legacy `revalue` does not feed the netting counters. GST on asset sale not built.
- Tax year equals the company fiscal year.

## Not built
FI-016, 141 (account currency, intercompany elimination); FI-163: master data already carries rate types and a manual rate table, no new feed built; FI-008, 010 (document splitting, cross-company); FI-063, 090, 099/102, 089, 167 (bank/payments); FI-127, 126, 129, 134, 165, 166, 070, 130, 147, 153, 158, 159 (statutory/reporting). FI-056 skipped (A-1000 open). FI-123/124/125 skipped (Phase 2).

## Waiting on approval
See FI_APPROVALS.md (A-2100 to A-2124).

## New permissions needing role seeding
Engine-enforced: fi.deparearun.post, fi.auc.open/post/settle/close, fi.assetretire.post, fi.assetimpair.post, fi.lease.commence/pay/remeasure/end plus the auto read/create/update permissions of FI_DEP_AREA, FI_DEP_METHOD, FI_DEP_RULE, FI_ASSET_AREA, FI_TAX_BLOCK, FI_TAX_BLOCK_YEAR, FI_LEASE_RATE, DEPAREARUN, AUC, ASSETRETIRE, ASSETIMPAIR, LEASE.
Controller: fi.assetareas.life, fi.assetareas.report, fi.taxblock.compute, fi.taxblock.commit, fi.lease.report, fi.auc.report.

## Flags (all default off)
fi.asset.areas.enabled, fi.asset.auc.enabled, fi.asset.auc.capex_settlement_enabled, fi.asset.retirement.enabled, fi.asset.impairment.enabled, fi.asset.taxblock.enabled, fi.lease.enabled.
