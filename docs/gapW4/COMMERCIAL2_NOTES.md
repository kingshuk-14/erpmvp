# Wave W4 notes: commercial pass 2 (Sales, Materials, CRM, Sourcing)

Branch gapW4-70 from main a0022892. Gap IDs follow `docs/gap/AlphaVyne_SAP_Gap_Register_and_Plan_v9.xlsx` (the CSV copies are stale in places). Approvals are in `COMMERCIAL2_APPROVALS.md` (A-2400 to A-2432). Every switch defaults to off; with all off, results equal wave W3 (tests assert this).

## Migrations used
mm V8 only (`V8__w4_ers_source.sql`: unique partial index `iv_ers_source_ux` on `mm.record ((data->>'ersSource'))` for non-cancelled IV, so one ERS draft per goods receipt; rollback line inside). sd V9, src V8 and crm V7 were not needed (all new fields are jsonb). Importer orders: sd 1206 (SD_ITEM_CATEGORY), mm 1250 to 1253 (MM_MATERIAL_EXT, MM_SERVICE_MASTER, MM_ERS_VENDOR, MM_REVAL_BASIS).

## Built per row
- SD (`SdW4`, `SdW4Service`, `SdW4Output`, `SdW4Controller` /api/sd/w4, `SdW4Config`, `SdW4Importers`; `SdW4Test`): SD-002 customer defaults and tolerances, SD-018 item categories, SD-048 per customer/material tolerance, partial-delivery rule and delivery proposal, SD-052 packing list and shipping label PDFs, SD-060/SD-031 (part) billing dimensions on invoice and credit memo through PostingApi, SD-079 profitability.
- MM (`MmW4`, `MmW4Service`, `MmW4Rules`, `MmW4Controller` /api/mm/w4, `MmW4Config`, `MmW4Importers`; `MmW4Test`): MM-001 material extension validation, MM-050 service master and SES line check, MM-081 ERS draft invoices, MM-069 revaluation proposal (DRAFT document; needs mm.revaluation.enabled), MM-070 movement simulation.
- CRM (`CrmW4`, `CrmW4Service`, `CrmW4Controller` /api/crm/w4; `CrmW4Test`): CRM-040 survey sending (needs a mail provider; the survey record switch crm.csat is separate).
- SRC (`SrcW4`, `SrcW4Controller` /api/src/w4/portal, `PortalService` additions; `SrcW4Test`): portal supplier change requests, files on the supplier's own draft bid.
- UI (`frontend/src/modules/w4/`): report pages (delivery proposal, profitability, packing list PDF, labels PDF, ERS proposal, surveys to send), action pages (ERS draft, revaluation proposal, simulation, survey send, supplier invitation by e-mail), portal forms: bid revision or alternative, bid file upload, invoice or credit memo by line, "Change my details". All on the standard Tile/Card components; no page defines its own tile classes.

## Notes for the integrator
- Permissions to seed into roles: sd.delivery.proposal, sd.delivery.paperwork, sd.profitability.read, sd.itemcategory.* (ref kind), mm.ers.run, mm.reval.propose, mm.movement.simulate, mm.materialext.*, mm.servicemaster.*, mm.ersvendor.*, mm.revalbasis.*, crm.survey.send, crm.survey.read, src.portal.supplier_change (supplier portal role; portal users also need src.portal.rfx for bid files).
- Adapters needed at run time: a `SrcFiles` storage implementation (A-1972) for bid files; a mail provider behind `MailApi` for survey and invitation e-mails. Without them the calls refuse or record a failed send.
- No new ledger event: billing dimensions are passed as `LineDimensions` and item dimensions of the existing invoice PostingRequest; ERS creates only a draft; simulation uses `EventPosting.problems`.
- Optional collaborators are wired by `@Autowired(required=false)` setters (SalesOrderService, DeliveryService, BillingService), so tests without W4 beans are unchanged.
- OpenAPI, the generated client and the role matrix were not regenerated (as in W3).
- `CrmW4Service.send` is `@Transactional` (it takes a row lock; tx-mandatory-check requires it).
- MM ERS: GST and self-billing consequences stay under A-1506; the draft carries no tax decision.

## Not built (see the approvals file for the approval that blocks each)
SD-068, SD-078, SD-009, SD-031 time-and-material billing, SD-060 profit-centre determination rules, MM-024, MM-025, MM-039, MM-077, MM-083, MM-090, MM-002 per-type stock behaviour, MM-004 base-quantity receipts. Already built earlier (nothing to add): SD-045, SD-056, SD-028 (accrual posting waits for A-1958), SD-067, MM-005, MM-012, MM-004 PO-line conversion. Not built inside built rows: text-only item categories, weight-based delivery split, CO-PA ledger, carrier label formats, virus scan of bid files.

## Verification
Stand-in build (`OUT=/tmp/avb-w4a`): baseline 1672 passed, now TOTAL passed=1691 failed=0 classes=325 (added SdW4Test 8, MmW4Test 6, CrmW4Test 3, SrcW4Test 2); ModuleBoundaryTest, PermissionLintTest, WiringTest, SpringContractTest, JacksonContractTest pass. flyway-all (DB_SUFFIX=w4a): 124 files, all apply (mm V8 included). pg-stores exit 0; jdbc-typed not re-run (no new SQL in stores; the only SQL is the mm V8 index). tx-mandatory-check: only the existing WmOpsController.submit entry. Frontend: vitest 378 passed (53 files), vite build ok, Playwright w4commercialpages 13/13, w3commercialpages 21/21, src 16/16 (the portal invoice button was renamed so the existing test's button name stays unique).
