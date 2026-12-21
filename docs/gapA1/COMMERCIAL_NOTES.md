# Wave A1 commercial gaps: build notes

Branch gapA1-commercial (worktree alphavyne-erp-w40). No approvals were raised (docs/gapA1/COMMERCIAL_APPROVALS.md does not exist). No backlog row is marked DONE.

## Migrations (additive, indexes and constraints only)
ps V7__wave_a1_indexes (renumbered from V3 at integration: finance took ps V3), crm V2__wave_a1_indexes, mm V2 (pochange by po), sd V3__wave_a1_indexes (renumbered from V2 at integration: revenue took sd V2). Doc types, statuses and fields live in the jsonb record tables, so no column changes.

## Config keys (all flags default OFF unless stated)
- PS (PsA1Config, 12 keys): availability control, WBS status rules, close checks, project access, plan and budget controls (see ps/internal/config/PsA1Config.java).
- CRM: crm.owner.default_to_creator (true), crm.owner.restrict_to_owner, crm.sla.business_hours, crm.ticket.auto_route, crm.entitlement.require_for_tickets, crm.entitlement.block_when_exhausted, crm.quote.discount_approval_bp, crm.renewal.window_days (60), crm.account.auto_promote, crm.ticket.escalate_on_breach.
- MM: mm.po.amend_enabled, mm.po.amend_reapproval_bp, mm.iv.two_way_enabled, mm.output.rules_required.
- SD: sd.partners.determination, sd.partners.bill_to_payer, sd.order.amend_enabled, sd.order.amend_reapproval_bp, sd.approval.enabled/order_value_min/quotation_value_min/discount_bp, sd.output.enabled/company_name/company_address/footer.

## Built per module
- PS (001,003,004,012,013,014,015,019,042,045,053,008,035,046,052): project team and access (PSMEMBER), WBS status and structure rules, availability control with commitments, close checks and archive, budget documents, plan versions, milestone trend, reconciliation runs, line item / hierarchy / cost element / margin reports, importers. UI: nav, close checks, commitments, milestone trend cards, margin page.
- CRM (002,003,009,020,032,033,034,044,014,049): owner defaulting/reassign, account promotion, account teams, quote versions with discount approval and SD hand-off, entitlements, business-hours SLA, ticket queues and routing, escalation, renewals, custom fields and picklists, mass update/export, lead/contact/opportunity importers. UI: nav, workload, renewals, quote hand-off.
- MM (031,034,005,080,099): PO change documents with versions and re-approval (change notice PDF), output rules, 2-way invoice match, importers for price conditions, vendor purchasing data, open POs (as DRAFT). No GR/IR balances imported.
- SD (005,016,030,071,083): partner functions, order change documents with credit re-check, approval triggers, output (PDF, e-mail) with rules, importers for conditions, credit profiles, VALUE contracts (DRAFT). UI: nav, output/approval cards.

## Tests
Full stand-in build 1075 passed, 0 failed, 190 classes (ModuleBoundaryTest, PermissionLintTest, SpringContractTest, WiringTest green). Unit/scenario: PsA1Test, CrmA1Test, CrmA1CustomFieldTest, MmA1Test, SdA1Test, SdOutputTest, A1ImportTest. Real PostgreSQL: PostgresWaveA1Test, flyway-all, jdbc-typed 0 failed. Identical-ledger tests for 2-way match and bill-to-payer. tx-mandatory-check: posting 0, rowlock only the existing WmOpsController.submit. vitest 287 passed, vite build ok. openapi regenerated last (565 operations).

## Remaining / unverified
- Playwright e2e not run for the touched pages (pages only checked by vitest and build); UI cards render some A1 responses generically (DataTable) and column shapes are unverified against live data.
- PS: WIP report bypasses project access; requisitions not counted as commitments; no fiscal-year budget split; reconciliation CSV returned as JSON; importers lack dedicated tests.
- CRM: PartnerRegistry.createCustomer not wired into lead conversion; owner restriction only on lead/opportunity save; no quote PDF (hand-off creates an SD draft quotation); CSV export returned as text.
- MM: no price-condition permission check on PO change prices; open GR/IR not imported.
- SD: margin approval trigger is an SPI only; order change cannot add lines; credit exposure by sold-to when payer differs; open quotations/orders not importable; one generic output layout.
- Mass change of materials limited to description/active.
