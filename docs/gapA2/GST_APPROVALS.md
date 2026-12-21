# Wave A2 GST determination: approvals raised (A-1370 to A-1389)

A-1303 (Chairman, 2026-12-09) is built as approved: configuration-driven, behind `tax.gst.enabled` (default off), refused until `tax.rules_signed` with the adviser's name and date is set, identical pilot output with the switch off, no portal call. docs/APPROVALS_REQUIRED.md is not edited by this wave; the coordinator merges these rows.

Each row below needs tax-adviser or accountant content, or is a product decision the build left at a stated default. None blocks the switch being built; each blocks turning it ON in production as stated.

## A-1370 Sign-off of the loaded GST rules (tax.rules_signed)
- Type: LEGAL.
- Context: Who signs (name of the chartered accountant or tax adviser), what they review (the lists below), how often (any change to a rule table or a rate), and whether a change after sign-off must clear the flag. Built: the flag, the name and the date are checked before every determination, but changing a rule after signing does not clear the sign-off automatically.
- Options: (a) as built, the adviser clears the flag by hand; (b) a change to any GST rule record clears tax.rules_signed (needs a config write from the reference service, a small change).
- Default and recommendation: (a). Recommendation: (b) once the adviser agrees to re-sign after each change.

## A-1371 Place-of-supply rule content (GST_POS_RULE)
- Type: LEGAL.
- Context: The adviser supplies the rows: for goods and for services, by registered or unregistered recipient, export, SEZ, ship-to, and any special service whose place is not the recipient. The engine only chooses by priority and compares states; it ships no rows.
- Options: Load rows from the adviser's workbook through FI_GST_POS_RULE.
- Default and recommendation: Block go-live until rows exist; a determination without a matching rule is refused.

## A-1372 HSN/SAC master and the rate table (GST_HSN, GST_HSN_TAX, TAX_CODE, TAX_RULE)
- Type: LEGAL/PRODUCT.
- Context: Source of the HSN/SAC list and the rates, who maintains them, the effective-date discipline when a rate changes (end the old row, add the new one), and whether a rate row may name a condition (value slabs, notified exceptions). Slab or conditional rates are NOT modelled: a line names its tax code when a condition applies.
- Options: Load from the adviser's workbook through the importers; one tax code per rate with one rule per component and scope.
- Default and recommendation: Load by import; model slab rates as separate tax codes chosen on the line.

## A-1373 Rounding (tax.gst.rounding_scope, tax.gst.rounding_unit_minor, fi.tax.rounding)
- Type: LEGAL/ACCOUNTING.
- Context: A-700 answered: round each component at document level to the nearest rupee. Built: DOCUMENT scope (default) and unit are configuration. The adviser must confirm the unit for INR (100 minor units) and the mode, and whether the invoice total itself is rounded off with a separate round-off line (not built).
- Options: (a) unit 1 (no rounding to the rupee); (b) unit 100 with HALF_UP, no round-off line; (c) (b) plus a round-off posting.
- Default and recommendation: Set (b) at go-live after the adviser confirms. (c) needs a round-off account decision.

## A-1374 Reverse-charge rules and self-invoicing (GST_RCM_RULE)
- Type: LEGAL.
- Context: Which purchases are on reverse charge (categories, unregistered suppliers, thresholds), the timing of the liability, and whether a payment voucher or self-invoice document must be issued. Built: a rule row or a typed flag marks the vendor invoice, the liability is posted on the invoice date and the ITC follows the credit rule. No self-invoice or payment voucher document is generated.
- Options: Adviser supplies the rows; decide whether to add a self-invoice document later.
- Default and recommendation: Load rows; self-invoice is Phase 2.

## A-1375 Input tax credit rules (GST_ITC_RULE) and the default
- Type: LEGAL.
- Context: Which purchases are blocked or ineligible, by HSN prefix, tax code or supply type; what happens with no matching rule. Built: first rule by priority wins; with no rule the line is refused unless tax.itc.default_status is set. Rules match HSN prefix, tax code and supply type only, not an expense category or a cost centre.
- Options: Adviser supplies rows; choose the default (refuse is the safe one).
- Default and recommendation: Keep refuse until the adviser has loaded the blocked categories.

## A-1376 Credit reversals beyond document cancellation
- Type: LEGAL.
- Context: Reversal for non-payment within the statutory time, proportionate reversal for exempt or personal use, annual true-up, and vendor credit notes. Built: only the reversal that follows a cancelled vendor invoice, shown in the workings. Not built: time-based, proportionate and annual reversals, and any posting of a reversal.
- Options: (a) as built; (b) a reversal worklist from open payables older than the configured days; (c) proportionate reversal by a configured ratio.
- Default and recommendation: (a) at go-live; the adviser decides (b) and (c).

## A-1377 Accounts for the tax keys
- Type: ACCOUNTING.
- Context: Each tax rule names determination keys (output, input, not creditable, blocked, reverse-charge liability). The accounts behind them (output and input tax per component, a non-creditable and a blocked tax expense account, an RCM liability account) must exist in the chart and be mapped in Account determination (events SALES_BILLING OUTPUT_TAX, INVOICE_RECEIPT INPUT_TAX and RCM_LIABILITY). No account or mapping ships.
- Options: The chartered accountant names the accounts; the implementer creates the rules.
- Default and recommendation: Required before the switch is turned on; a missing mapping refuses the posting.

## A-1378 Export, SEZ and zero-rated supplies
- Type: LEGAL.
- Context: Zero-rated and export supplies are expressed by a place-of-supply rule with a scope label (for example EXPORT) and tax rules with appliesTo that label (zero rate or integrated tax). Interplay with A-781 (an LUT export invoice must carry no tax): with the engine on, a zero-rated scope gives tax 0 and the A-781 check still runs on the typed export flag; the adviser must confirm that the two agree.
- Options: Adviser supplies the scope labels and rows.
- Default and recommendation: Load and test with sample export invoices before go-live.

## A-1379 Credit memos and debit notes
- Type: LEGAL.
- Context: Built: a credit memo keeps the invoice's registration and scope and uses the rates of the invoice date; the register shows it negative. Time limits for credit notes, the effect on the period of the original invoice and the ITC side (vendor credit and debit notes) are not built: there is no vendor credit note flow in the product.
- Options: (a) as built; (b) build vendor credit/debit notes with the matching reversal.
- Default and recommendation: (a).

## A-1380 Documents outside the engine
- Type: LEGAL.
- Context: Project invoices (advances, stage, retention: A-32), vendor invoices without a purchase order, service receipts and manual journals are not determined by the engine; they keep typed tax. The A-32 answer (tax on receipt of an advance) needs its own determination step.
- Options: (a) as built; (b) extend the engine to project billing after A-32 is built.
- Default and recommendation: (a) for the pilot.

## A-1381 Register versus ledger
- Type: ACCOUNTING.
- Context: The register is written from the document, the ledger from the posting; they should agree. No automatic tie-out report exists (the reports say what the register holds, not that the accounts match).
- Options: (a) as built; (b) a tie-out of register totals to the balances of the mapped accounts per period.
- Default and recommendation: (b) before the first filing period.

## A-1382 e-invoice and e-way bill (Phase 2)
- Type: LEGAL/EXTERNAL.
- Context: IRN and QR through a GSP and the IRP, e-way bill by value and movement. Not built. Hook points: the tax register, EInvoiceProvider, EWayBillProvider. The clock is running above the turnover threshold (A-17).
- Options: Phase 2 per A-03 and A-17.
- Default and recommendation: As decided: Phase 2.

## A-1383 Mandatory content of the printed invoice
- Type: LEGAL.
- Context: The adviser must confirm the layout carries every mandatory particular for the supplies you make (including the wording of the declaration, a round-off line, e-invoice QR for B2C where applicable). Built: the layout prints what is listed in GST_NOTES.md; the wording comes from configuration.
- Options: Adviser reviews a sample PDF (docs/wave9/sample_invoice.pdf style) after the first load.
- Default and recommendation: Review before the switch is turned on.

## A-1384 Party GSTIN checks and multiple GSTINs
- Type: LEGAL.
- Context: The GSTIN is checked for format, check character and state prefix only; whether the registration exists or is active needs the portal (Phase 2). A customer with several GSTINs (A-1 CUSTOMER_SHIPTO, CUSTOMER_FI gstins) has ONE GST_PARTY row; ship-to specific GSTIN and state are not yet used (the SHIP_TO_STATE basis takes a state only from the document call).
- Options: (a) as built; (b) take the ship-to state and GSTIN from CUSTOMER_SHIPTO.
- Default and recommendation: (a).

## A-1385 Composition, SEZ, overseas and other registration types
- Type: LEGAL.
- Context: Registration types are tokens the customer defines; the engine does not know that one of them means composition (no credit) or SEZ. The adviser must express each through the rule tables (place-of-supply scope, credit rules by supply type, rate rows).
- Options: Adviser supplies tokens and rows.
- Default and recommendation: Load with the rules.

## A-1386 Loading party GST data
- Type: PRODUCT.
- Context: GST_PARTY rows (state, GSTIN, registration type) must be loaded for every customer and vendor that transacts once the switch is on. The existing customer and vendor finance data carry GSTIN strings only and are not read by the engine.
- Options: Import FI_GST_PARTY from the customer master; a missing party refuses the document.
- Default and recommendation: Import before go-live.

## A-1387 Supply type tokens
- Type: PRODUCT.
- Context: The supply type (goods or services or your own tokens) comes from the item mapping, else the HSN row, else is blank; rule tables match it. A document-level supply type is not yet an input of billing or the vendor invoice.
- Options: (a) as built; (b) add a header field.
- Default and recommendation: (a).

## A-1388 Tax collected or deducted at source under GST
- Type: LEGAL.
- Context: Not built; separate from the income-tax TDS of wave 8.
- Options: Not scheduled.
- Default and recommendation: Out of scope.

## A-1389 Go-live of the switch
- Type: LEGAL/ACCOUNTING.
- Context: Opening credit balance, the first period, invoices already issued with typed tax, the date from which the engine applies, and parallel comparison with typed invoices. The switch is per company code and applies to documents saved after it is turned on; a draft saved earlier is re-determined when it is saved again.
- Options: Dry run in a copy with the adviser's data; compare the determination preview with the invoices of a past month.
- Default and recommendation: Do the dry run; set tax.rules_signed only after it.
