# India GST pack — design only (no statutory logic implemented)

Status: DESIGN, 2026-11-19. Covers FI-008 (tax engine, e-invoicing) and FI-009 (GSTR-1 / 2A-2B / 3B). **Nothing in this document is implemented, and nothing here is tax advice.** Every rule, rate, field, validation and portal behaviour named below must be taken from the official specification current at build time and signed off by a qualified chartered accountant / GST practitioner before use. This file lists where the pieces plug in and what is unknown.

## 1. Where it plugs into what exists
| Need | Existing hook (Phase 1) | Gap |
|---|---|---|
| Tax code on a posting | `PostingRequest.taxCode` and determination-rule key `taxCode` select output / input tax accounts (`GR_FOR_PO`, `INVOICE_*` events) | No tax-code master, no rate table, no place-of-supply logic |
| GSTIN of company / partner | org company code; business partner master | `gstin`, state code, registration type are not columns yet |
| Tax accounts | `fi.company_account`, determination keys | Account keys for CGST/SGST/IGST/cess, input and output, RCM, ITC-blocked are not defined |
| Document trail | `documents.document_link` (FI_DOC to source documents) | IRN / ack number / signed QR need a place (proposal: `fi.einvoice` table keyed by FI document) |
| Period / filing calendar | fiscal periods, year-end | Return periods are calendar months; independent of fiscal period status |
| Audit | `audit.event` | Portal calls must be audited (request id, hash of payload, never credentials) |

## 2. Proposed components (none built)
1. **Tax master (platform.masterdata or new `tax` module):** tax code, jurisdiction, component rates (CGST, SGST/UTGST, IGST, cess) with validity dates, HSN/SAC master, GST registration per company code. Versioned and transportable like other configuration.
2. **Tax determination:** extend the determination key space (already contains `taxCode`) with a tax-code resolution step: inputs are supply type, place of supply, registration status, HSN/SAC, reverse-charge flag. Output: tax code, components, rate, accounts. The resolution rules are the legal part (see section 4).
3. **Tax lines in PostingApi:** callers pass base amounts and a tax code; FI posts tax lines through determination. Tax amount rounding rule must be specified (per line vs per invoice) by the CA.
4. **E-invoice connector (FI-008):** SPI `EInvoiceGateway` with a sandbox/stub adapter and a GSP adapter; payload builder from an FI document; stores IRN, ack no./date, signed invoice and QR. Cancellation within the portal's permitted window. All via async job with retry and idempotency key.
5. **E-way bill:** separate SPI, depends on SD/MM delivery documents (not built).
6. **Returns (FI-009):** GSTR-1 and GSTR-3B data preparation from posted tax lines; GSTR-2A/2B import and match against purchase register with mismatch reports; ITC eligibility and reversal workings. Filing remains a human action at first (export JSON/Excel); direct filing through a GSP only after sandbox access.
7. **Reports and Admin screens:** tax code and rate maintenance, GSTIN setup, return-period dashboard, mismatch workbench, e-invoice status per document.

## 3. Data model sketch (illustrative, not final)
`tax.code(code, description, valid_from, valid_to)`, `tax.component_rate(code, component, rate_bp, valid_from)`, `tax.hsn_sac(code, description, default_tax_code)`, `fi.company_registration(company_code, gstin, state_code, type, valid_from)`, `fi.tax_line(entry_id, line_no, tax_code, component, base_minor, tax_minor, direction)`, `fi.einvoice(company_code, entry_number, irn, ack_no, ack_date, status, signed_payload_ref, cancelled_at)`. Money stays BIGINT minor units; rates in basis points or NUMERIC with a documented scale.

## 4. Items that need the official specification or CA sign-off (all of them)
Do not implement any of the following from memory or from this list.
- Current GST rate schedule per HSN/SAC, exemptions, composition scheme, cess, and how rate changes apply to documents spanning a change date.
- Place-of-supply rules (goods, services, SEZ, exports, imports, B2C large/small thresholds) and the intra/inter-state decision.
- Reverse charge cases, ITC eligibility, blocked credits (Section 17(5)), reversal rules, time limits.
- Rounding rule for tax amounts and invoice totals.
- Invoice, credit note and debit note numbering rules for the statute (length, characters, per-year reset) versus our number ranges.
- E-invoice: which entities and turnover thresholds are in scope, the current IRP schema version and mandatory fields, IRN generation rules, cancellation window, QR content, report-within-N-days rules, authentication flow with the IRP/GSP.
- E-way bill thresholds, validity and part-B rules.
- GSTR-1, GSTR-3B, GSTR-2A/2B: current JSON schemas, table mapping, filing frequency options (monthly / QRMP), amendment and late-fee rules, interest computation.
- Reconciliation tolerance and matching keys between books and GSTR-2B.
- Retention periods and audit-trail expectations.
- GSP choice, commercial terms, sandbox credentials, digital signature / EVC requirements.

## 5. Blocked until
Official specification versions identified and cited in this file; a GSP sandbox (credentials, whitelisting); a named CA or tax professional for rule sign-off; a decision on a dedicated `tax` module versus extending `fi`. Until then FI-008 and FI-009 stay TODO in the backlog.

## 6. Suggested build order once unblocked
Tax master and registration data, then tax lines through PostingApi with test fixtures supplied by the CA, then GSTR-1/3B data preparation reports, then e-invoice against the sandbox, then 2A/2B matching.

## 7. Status 2026-12-02 (wave 7): structure only, still nothing statutory
A jurisdiction-neutral skeleton now exists where sections 1 and 2 describe gaps. It contains NO rate, HSN/SAC table, state-code list, return format, IRP/GSTN schema or IRN hashing, and rows FI-008, FI-009, MM-012, MM-013, SD-005 and SD-006 are IN_PROGRESS, never DONE (approvals A-03, A-04, A-17, A-700, A-701, A-702).
- Decision on section 5: no dedicated `tax` module yet; the structure lives in `fi` (`fi.api.TaxApi`, `TaxLines`, `FiTax`) so other modules call one published interface. A later split would move these files and keep the API.
- Tax master (section 2.1): tax codes and tax rules are reference data (`TAX_CODE`, `TAX_RULE`; component, jurisdiction free text, rate in basis points, validity, optional company, account-determination key), empty by default, maintained in Admin Console > Reference data. HSN/SAC, GSTIN and registration data are NOT modelled.
- Determination (2.2/2.3): a line names a tax code; the engine multiplies the line's net by the rates of the rules valid on the document date and refuses with a clear error when none applies or two overlap. Each component is rounded with `fi.tax.rounding`. The posting carries one TAX item per determination key, and the key is the value of the Tax code dimension in Account determination. Place of supply, reverse charge and ITC are not modelled.
- Switch: `fi.tax.engine_enabled` (default off, per company code). Off means documents behave exactly as before (tax typed by the user; a tax code on a line is refused).
- Connectors (2.4/2.5/2.6): SPIs `EInvoiceProvider`, `EWayBillProvider`, `ReturnFilingProvider`; the stubs open no connection. A request is recorded as a TAXREQ document with delivery NOT_TRANSMITTED; the adapter is offered it only when `fi.tax.transmission_enabled` is on. The recorded summary is internal text, not a statutory payload.
- Inbound (MM-012/013): TAXINBOUND documents are typed in by a person and reconciled, as advice, with the booked vendor invoice by supplier and supplier document number; no number format is checked and nothing is validated against a portal.
- Still open in section 4 and 5: every item, plus the CA sign-off, the GSP sandbox, the official specification versions.

