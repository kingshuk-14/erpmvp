# FI wave 3 - approval rows raised (A-2100 to A-2159)

Status of every row is OPEN. Nothing below is enabled by default; each switch defaults to off.

| ID | Subject | Decision needed | Default shipped |
|---|---|---|---|
| A-2100 | Depreciation areas (FI-105/106) | Which areas the company keeps (book, tax, group), which method and rate per class and area. Rates are configuration (FI_DEP_RULE) and need CA sign-off like A-13 | `fi.asset.areas.enabled` off; no area, method or rule ships |
| A-2101 | Capex-order settlement into assets under construction (FI-110) | Whether co/ps may book capex into an AuC through `fi.api.AucApi` (depends on A-200) | `fi.asset.auc.capex_settlement_enabled` off |
| A-2102 | Assets under construction (FI-110) | Switch on AuC documents and the account mapping of ASSET_AUC_CAPEX / ASSET_AUC_SETTLEMENT | `fi.asset.auc.enabled` off, events unmapped |
| A-2103 | Retirement policy (FI-111) | Partial/scrap/without-revenue retirement postings and their accounts; GST on sale is NOT built | `fi.asset.retirement.enabled` off, ASSET_SCRAP unmapped |
| A-2104 | Impairment and revaluation (FI-113) | Reversal ceiling (built: capped at the unreversed impairment), netting of revaluation against earlier loss, accounts | `fi.asset.impairment.enabled` off, events unmapped |
| A-2105 | Income-tax block engine (FI-107) | Block definitions, rates, short-use rule, additional depreciation. The A-13 asset table remains unsigned, so the engine refuses until signed or `fi.asset.allow_unsigned_rates` | `fi.asset.taxblock.enabled` off, no block ships. Never posts |
| A-2106 | Leases, Ind AS 116 (FI-117) | Discount-rate source (FI_LEASE_RATE, no rate ships), interest recognised when the payment is booked, exemptions (short-term, low-value) not built | `fi.lease.enabled` off, LEASE_* events unmapped |
| A-2107 | Non-leading ledger design (FI-039) | Whether parallel-accounting entries are held as a separate immutable store with their own hash chain | planned, see FI_NOTES |

| A-2108 | Translation rate types and account currency (FI-142, FI-016) | Which rate types (closing, average, historical) apply to which account classes, and whether accounts may be tied to a single currency. Rates are never in code; types are named by configuration | `fi.translation.*` and `fi.account.currency.enabled` off; no type ships |
| A-2109 | Zero balancing versus true document splitting (FI-008) | Built is zero balancing only: clearing lines per profit centre and segment, one currency per document. True splitting (item-level inheritance, split rules) depends on A-1313 and is not built. Choose the clearing account | `fi.ledger.zerobalance.enabled` off, `fi.ledger.zerobalance.account` empty |
| A-2110 | Bank payment file formats (FI-063) | Layouts per bank (FI_PAYFILE_FORMAT) need the bank's own specification and sign-off; no bank format ships and no bank connection exists (FI-099 not built) | `fi.bank.payfile.enabled` off |
| A-2111 | Virtual accounts (FI-090) | Virtual account numbering per customer (FI_VIRTUAL_ACCOUNT), who owns the matching rule, and when a receipt is auto-created | `fi.bank.virtual_accounts.enabled` off |
| A-2112 | Customer advance and tax on advance (FI-089) | Accounting for advance receipts, tax adjustment against the invoice and refund; accounts for CUSTOMER_ADVANCE* events. Tax treatment needs CA / tax adviser sign-off | `fi.ar.advance.enabled` off, events unmapped |
| A-2113 | Payroll journal posting (FI-070) | Account determination for PAYROLL_JOURNAL (salary expense, statutory dues, net pay) and whether HCM or Finance owns the trigger | `fi.payroll.posting.enabled` off, event unmapped |
| A-2114 | Partner netting (FI-102) | Which customer/vendor pairs may be netted, tolerance, approval, and the netting account | `fi.netting.enabled` off, PARTNER_NETTING unmapped |
| A-2115 | Cross-company journal clearing (FI-010) | Intercompany clearing accounts per company pair (FI_IC_CLEARING) and who approves | `fi.crosscompany.enabled` off, no pair ships |
| A-2116 | Consolidation elimination rules (FI-141) | Ownership percentages, goodwill and non-controlling-interest conventions and elimination pairs (FI_ELIM_RULE). Report only, nothing is posted. Needs CA sign-off | `fi.consolidation.rules.enabled` off |
| A-2117 | Statutory rules: TCS, GST on advance, late interest, remittance, advance tax, deferred tax (FI-127, 126, 167, 070, 129) | Every rate, threshold, section, due date and rounding convention is configuration (FI_STAT_RULE) and must be signed off by a CA / tax adviser. No constant ships. An unsigned rule is refused unless `fi.statutory.allow_unsigned_rules` | `fi.statutory.enabled` off, allow flag off, no rule ships. Workings never post |
| A-2118 | Disclosure registers and equity components (FI-134, 165) | Register definitions and their mapping to the applicable statute clause, equity components and their accounts. CA sign-off on the mapping | `fi.disclosure.enabled` off |
| A-2119 | Archive manifest and retention (FI-166) | Retention years (statute and company policy), who may create and verify manifests. The manifest lists checksums only; it does not move or delete data | `fi.archive.enabled` off, `fi.archive.retention_years` unset (refuses) |
| A-2120 | Mail templates and sending (FI-158) | Template texts, allowed documents and the mail adapter. Sending goes through the platform mail port | `fi.mail.enabled` off |
| A-2121 | 26AS and GST history import (FI-147, 153) | Source files, matching rule against books, who signs off differences | Importers only; nothing is posted |
| A-2122 | Lease exemptions (FI-117 extension) | Short-term maximum months and low-value maximum amount under Ind AS 116; both are configuration. 0 means refuse. Expense recognised on payment | `fi.lease.short_term_max_months` and `fi.lease.low_value_max_minor` 0, LEASE_EXEMPT_PAYMENT unmapped |
| A-2123 | Rate feed and bank connectivity (FI-163, FI-099) | Not built: needs an external rate feed (A-06) owned by master data, and an external bank adapter. Decision on providers | not built |
| A-2124 | Sales tax engine (FI-130) | Not built: a US or other sales-tax engine needs an external provider and statutory sign-off | not built |

Rows A-2125 to A-2159 are still free. All rows are OPEN. A-2106 is amended by A-2122: short-term and low-value exemptions are now built behind configuration.
