# TDS rate table seed (customer configuration, not code)

`TDSCODE_seed.csv` and `TDSCODE_seed.json` hold the six rows of `docs/wave8/TDSCODE_seed_mapping.xlsx` in a form the product can import. They are **configuration data that
the customer's chartered accountant must sign**. The product ships with an empty `TDSCODE` table; these files are NOT loaded by any migration, start-up hook or demo loader, and
must never be.

## Before you load anything

1. **The CA signs the table (approval Q-CA-09).** The rates and thresholds in the workbook are "corroborated across two independent professional sources, not read off the bare Act
   text" (workbook note 9). Nothing here is tax advice.
2. `signOffName` and `signOffDate` are **blank on purpose**. The engine refuses any code without both (`TdsService.resolve`), so an unsigned table cannot deduct anything even if
   `fi.tds.enabled` were switched on. The CA's name and date are entered in Admin Console > Reference data > TDS codes after the review.
3. Only then switch `fi.tds.enabled` on (per company code), after the configuration check at Finance > TDS shows no errors.

## Loading

* CSV: Admin Console > Data migration > importer **TDSCODE** (permission `fi.tdscode.import` plus `migration.import.*`). Dry run first. The importer only adds codes, never changes one, and
  a rollback switches the loaded codes off.
* JSON: `POST /api/config/reference/fi/TDSCODE` with each element of `codes` (needs `fi.tdscode.update`).

## Review points the file cannot settle (each is an open question for the CA)

| Row / column | Question | Tracked as |
|---|---|---|
| all rows, `baseRule` | The workbook gives no base rule per row. The specification default `EX_GST` (tax shown separately is excluded) was used for all six. | A-722 |
| all rows, `effectiveFrom` | The workbook gives no effective date; `2026-04-01` is taken from workbook note 1 (the renumbered Act applies from 1 April 2026). | A-722 |
| all rows, `itAct2025Ref` | Stored as the exact text of the workbook ("393(1) Table Sl.6(i)"), opaque; never parsed. The workbook's note 2 writes the reference as `393(1)/6(i)`; use whichever form the CA signs. | A-722 |
| `TDS-Q-GOODS` | The workbook says the Rs 50 lakh aggregate is a threshold on purchases; the engine applies the rate to the **whole payment** that crosses an aggregate threshold (specification WP-02 point 5), and has no "excess over the threshold only" basis. The CA must say whether the rate applies to the excess; until then do not use this code. The interplay with TCS (only one applies) is also not modelled. | A-723 |
| `TDS-C-IND`, `TDS-C-OTH` | Threshold basis `SINGLE_OR_AGGREGATE`: the engine deducts when a single payment exceeds the single threshold or the annual total exceeds the aggregate threshold. "Exceeds" versus "reaches" is an arithmetic choice that the CA must confirm. The transport-contractor exemption (workbook row 1 note) is not modelled beyond a flag on the party. | A-721 |
| `TDS-J-*` | Aggregate threshold only (`AGGREGATE`); same "exceeds" question. | A-721 |

## Columns of the CSV

`code, name, itAct2025Ref, legacySection1961, natureCode, formRef, rateBp, thresholdSingleMinor, thresholdAggregateMinor, thresholdBasis, baseRule, effectiveFrom, effectiveTo, companyCode,
tdsPayableAccountKey, tdsReceivableAccountKey, signOffName, signOffDate`. Rates are basis points (1% = 100); thresholds are minor units (paise): 3000000 = Rs 30,000. `0` means no threshold.
`legacySection1961` and `formRef` are display text only. The two account-key columns are blank: the TDS accounts are then selected by account determination with the code itself as the
"Tax code" value; set a key to share one account between several codes.

## Account determination to configure before the first deduction

Admin Console > Account determination: events `TDS_RECEIVABLE_BOOK` (keys `TDS_RECEIVABLE`, `AR_RECON`), `TDS_RECEIVABLE_WRITEOFF` (keys `TDS_RECEIVABLE`, `TDS_WRITEOFF_EXPENSE`); one rule per key,
optionally per TDS code through the "Tax code" dimension. The demo starter rules map `TDS_RECEIVABLE` to the default chart's "TDS / TCS receivable" and deliberately leave `TDS_WRITEOFF_EXPENSE`
unmapped.
