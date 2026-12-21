# Wave A2: GST tax determination and invoice layout (A-1303)

Branch gapA2-gst-tax, based on gapA2-ledger-dimensions 11684f3. Decision A-1303 (Chairman, 2026-12-09): build tax determination and invoice layout now from configuration the customer or the tax adviser loads. NO rate, code, state or rule is in code or in a seed. The engine is off by default and fails closed until the rules are signed. No GSP or portal call. e-invoice (IRN/QR), e-way bill and returns are Phase 2 and are not built. Open decisions are in GST_APPROVALS.md (A-1370 to A-1389). docs/APPROVALS_REQUIRED.md is not edited by this wave; the coordinator merges the rows.

## Migrations
fi V28 (`a2_gst_determination`): one OPTIONAL posting template line (INVOICE_RECEIPT, credit, account key RCM_LIABILITY, component RCM_TAX) and shape checks for the new reference kinds (`gst_ref_shape`). fi V29 (`a2_gst_register`): shape check and period index for the tax register (kind GSTREG in fi.record) and a guard trigger that allows only ACTIVE to VOIDED. Both are additive; rollback steps are in the file headers. No other module has a migration (sd and mm needed none: the new document fields live in the record data).

## Switches and sign-off (all data; all default off or empty)
- `tax.gst.enabled` (per company): off by default. With it off nothing below runs.
- `tax.rules_signed` (true), `tax.rules_signed_by` (adviser name), `tax.rules_signed_on` (date, not in the future). Until all three are set every determination is refused: "the GST rules are not signed off". The status screen shows why.
- `tax.gst.rounding_scope` (DOCUMENT or LINE; empty = DOCUMENT), `tax.gst.rounding_unit_minor` (default 1), mode from the existing `fi.tax.rounding`.
- `tax.itc.default_status` (ELIGIBLE, INELIGIBLE or BLOCKED; empty = a purchase line with no credit rule is refused).
- Layout (sd): `tax.invoice.header`, `.footer`, `.bank_details`, `.declaration`, `.reverse_charge_yes_text`; the existing `a17.invoice.*` keys still supply title, signatory, terms, LUT and reverse-charge wording.

## Master data and rule tables (reference kinds, empty by default, Admin Console and CSV importers)
GST_STATE (state codes), GST_REGISTRATION (GSTIN per company code and state, validity, default flag, legal name and address printed), GST_PARTY (code = customer or vendor number: state, GSTIN, registration type token), GST_HSN (HSN/SAC master), GST_HSN_TAX (rate table: HSN to tax code with validity), GST_ITEM (material or service key to HSN), GST_POS_RULE (place-of-supply rules), GST_RCM_RULE (reverse-charge rules), GST_ITC_RULE (credit rules). Rates stay where they were: TAX_CODE and TAX_RULE (rate in basis points, validity, company, determination key), which gained four optional fields: `appliesTo` (scope the component applies to, for example INTRA or INTER), `rcmLiabilityKey`, `itcIneligibleKey`, `itcBlockedKey`. Importers (order 350 to 360): FI_GST_STATE, FI_GST_REGISTRATION, FI_GST_PARTY, FI_GST_HSN, FI_GST_HSN_TAX, FI_GST_ITEM, FI_GST_POS_RULE, FI_GST_RCM_RULE, FI_GST_ITC_RULE, FI_TAX_CODE, FI_TAX_RULE. Registration type, supply type and scope labels are free tokens that you define and your rule tables match; the code compares strings only. Validators check structure only (dates in order, a GSTIN is well formed with the configured checks and starts with its state, a party is an existing partner, references exist).

## Determination (`fi.api.GstApi`, `fi.internal.service.GstService`)
Inputs: company, direction (OUTPUT sales, INPUT purchase), date, partner, supply type, reverse-charge flag, typed place of supply, lines (item key, optional HSN, optional tax code, base in minor units). Steps, each refusing when nothing or more than one thing fits:
1. Registration of the company code valid on the date (the only one, or the one marked default, or the one named).
2. Party data of the customer or vendor.
3. Place of supply: first valid GST_POS_RULE by priority that fits direction, supply type and the other party's registration type (equal priorities that both fit are refused). Basis SUPPLIER_STATE, RECIPIENT_STATE, SHIP_TO_STATE, FIXED or TYPED. A place typed on the document that differs from the result is refused, never overwritten.
4. Scope: the rule's scope label, else INTRA when supplier state equals the place, else INTER (credit memos keep the scope of the invoice they credit).
5. Per line: HSN (line, else item map), HSN in the master, tax code (line, else exactly one valid rate row), the tax code's rules valid on the date for the company whose `appliesTo` is blank or equals the scope (overlaps refused; a zero rate is a rule).
6. Purchases: reverse charge from the typed flag or a GST_RCM_RULE; credit status from the first GST_ITC_RULE by priority, else the configured default, else refusal.
7. Amounts: per component, scope DOCUMENT (component rounded once on the document and spread over the lines by largest remainder) or LINE; rounding unit and mode from configuration.

## Where it is used (behind `tax.gst.enabled`)
- Sales billing (`sd.BillingService`): tax lines, place of supply, layout (INTRA, INTER, NONE), reverse charge, HSN on the line replace typed values; the typed split check is skipped because the split is determined. Posts one OUTPUT_TAX item per account key (the rule's determination key).
- Sales credit memo: same registration and scope as the invoice, rates of the invoice date, register entries negative.
- Vendor invoice (`mm.InvoiceService`): input tax per component; eligible tax goes to the rule's key, ineligible and blocked tax to `itcIneligibleKey` / `itcBlockedKey` (any account you map); on reverse charge the vendor's invoice total is the net, the tax is debited as above and credited to RCM_LIABILITY under `rcmLiabilityKey` (the optional template line of V28). New optional fields: vendor invoice header `reverseCharge`, line `hsn`.
- Cancelling a posted document voids its register records (and the ledger reversal is the existing one).
- Not covered: project invoices (PROJBILL, advances and retention, A-32), vendor invoices without a purchase order, service receipts, vendor credit notes (A-1379, A-1380).

## Tax register and reports (read-only, CSV, permission `fi.gstreport.read`)
Posting a determined document writes one GSTREG record per line and component (append-only, voidable once). Reports read only that register.
- `GET /api/finance/a2/gst/itc?company&from&to` and `/itc/export`: claimed, reversed and net per credit status and component, plus the lines behind them. A reversal is the cancellation of a document in the period.
- `GET /api/finance/a2/gst/liability` and `/liability/export`: per period and component, output tax, tax payable on reverse charge, eligible credit, net payable.
- `GET /api/finance/a2/gst/status` and `/check` (`fi.gst.read`): switch, sign-off, counts of what is loaded, findings. `POST /api/finance/a2/gst/determine` (`fi.gst.determine`): preview, posts nothing.
- UI (existing components, Finance > Tax): GST determination status, Input tax credit workings, Tax liability register (/finance/gst-status, /gst-itc, /gst-liability). Master data screens are the Admin Console reference data pages of the kinds above.
These are workings for the tax adviser, not a return; nothing is formatted for a portal.

## Invoice layout (sd)
For a billing document that carries the determination header (`gst`) and with the switch on, `InvoicePdfService` uses `GstInvoiceLayout`: configurable header lines, supplier legal name, address, GSTIN and state, recipient name, GSTIN (or "unregistered / not given") and state, place of supply, supply scope, reverse charge yes or no, HSN/SAC per line, one column per tax component with rate and amount (names and rates are the loaded ones), totals per component, amount in words, tax summary by HSN/SAC and rate, reverse-charge and LUT sentences, bank details, terms, declaration, signatory and footer. The fixed GSTIN disclaimer is still printed. Every other document, and every document with the switch off, uses the existing layout unchanged. No IRN, no QR.

## Behaviour with the switch OFF
Identical output. `A2GstFlagOffTest` pins the SHA-256 of a typed-tax scenario (billing data, vendor invoice data, the ledger chain and the invoice PDF bytes) taken from the unchanged baseline commit 11684f3; the test passes on this branch. The new posting template line is optional and unused, the new fields are optional, no register record is written, `tax.gst.enabled` is read only to choose the branch.

## Phase 2 (not built, hook points only)
e-invoice IRN and QR, e-way bill, GSTR returns and reconciliation with portal data (A-03, A-17, A-701, A-702). The tax register is the data they will read; `fi.api.EInvoiceProvider` and `EWayBillProvider` are not called by this engine. No GSP, no network call, no portal credential.

## How to test
From backend/standin with your own OUT and DB_SUFFIX (here OUT=/tmp/avb-gst DB_SUFFIX=gst): `./build.sh` (A2GstTest 13, A2GstLayoutTest 3, A2GstFlagOffTest 1, ModuleBoundaryTest, PermissionLintTest, ImportHandlerCatalogueTest), `../db-tests/pg-stores.sh` (includes PostgresGstTest), `jdbc-typed.sh`, `flyway-all.sh`, `tx-mandatory-check.sh`. Frontend: `npx vitest run`, `npx vite build`. Results are in the hand-over report.
