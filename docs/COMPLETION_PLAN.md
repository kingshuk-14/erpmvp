# AlphaVyne — plan to complete the PRD/BRD scope

Baseline (2026-11-25, commit a4cac74): 179 requirements → DONE 13 · IN_PROGRESS 76 · TODO 66 · PARKED 24 (EWM, TM — parked by you). Phase 0–1 platform and Finance core exist; P2P, O2C, plan-to-produce, HCM, SRC, inventory depth exist as partial vertical slices. **Nothing has ever been built with Maven or started under Spring.**

## 1. Principles
1. **Prove before building more.** Wave 0 is a gate: until `mvn verify` and the compose stack run, every later "green" is only stand-in evidence.
2. **A requirement is DONE only with test evidence** (unit + real-Postgres + browser where it has a screen). The 76 partial rows each get a closing pass.
3. **Statutory/external work is gated by your approvals** (APPROVALS_REQUIRED.md). The agent builds structure and configuration; rates, formats and filings wait for named reviewers and official specs.
4. **Parallelise with people, not just agents.** One agent session finishes ~1–6 slices before hitting limits; module owners (human) review and steer.

## 2. Waves
| Wave | Scope | Requirements/items | Exit criterion | Gate / owner |
|---|---|---|---|---|
| **0 Prove it runs** | Run `mvn verify`, compose stack, fix Spring/Jackson/Flyway/transaction issues; add CI (build, tests, Playwright); swap hand-written JWT for Spring Security resource server (A-01); decide JS vs TS (A-07) | A-01, A-07, A-11 | Clean `mvn verify`; stack up; e2e suites green on real Postgres (not in-memory) | **You/dev team** run Maven; agent fixes |
| **1 Platform hardening** | OIDC login in UI, generated OpenAPI client, Helm chart, backup/restore runbook, secrets handling, config transport tested, audit/AI screens, performance test (<2 s screens), basic security review | PRD non-functionals | Cloud + on-prem deploy from same artifacts; perf and VAPT baseline | A-09; security reviewer |
| **2A Quality ↔ Maintenance** | QM-004..010 (CoC/MTC, SPC, calibration, supplier scorecards, audit export, warranty), PM-003/005/008/009/010 (calibration, statutory inspections, mobile PWA, MTBF/MTTR; IoT as adapter), MM-009 incoming inspection | 12 TODO + closing QM/PM partials | Inspection-at-GR scenario; calibration shared QM↔PM | — |
| **2B Projects** | PS-002..011 (portfolio, milestone billing → SD, EVM, change orders, resource levelling, critical path/Monte Carlo, stage gates, dashboards, P6/MSP exchange) | 9 TODO + partials | Project-to-profit scenario test | P6/MSP file-format samples |
| **2C Controlling & Finance rest** | CO-002/004/005/008 (internal orders, profitability, budgeting/forecast, dashboards), FI-010 intercompany + elimination, FI-011 treasury/cash position (bank connectivity per A-28) | 6 TODO | Consolidation and profitability reports reconcile to GL | CA review (A-02) |
| **2D Production depth** | PP-002 (MTO/ETO/CTO modes), PP-007 rework loop, PP-008 digital work instructions, PP-009 alerts, PP-010 OEE; PP-006/QM-007 vision as pluggable service | 7 TODO | Plan-to-produce incl. rework and OEE | Camera/model provider (A-10) |
| **2E PLM** | PLM-001..010 (document vault, EBOM→MBOM gates, 3D viewer, traceability, as-built, parts library, doc control with e-signature) | 8 TODO | Governed change → released BOM → PP | CAD sample files; e-signature policy (A-22/A-26) |
| **2F Warehouse & materials** | WM-002..005 (barcode/RFID, waves, cross-dock, replenishment), MM-001/003/007/010/011 (material master config, vendor eval link to SRC, subcontracting, punch-out, landed cost), SD-003/009/010/011 (contracts, portal, quote costing, export checks), CRM-007 portal | ~19 TODO | Subcontracting + landed-cost scenarios | Scanner hardware choice |
| **2G AI features** | MM-008 forecast + supplier risk, PM-003 predictive, PLM-009, QM-010 clustering; copilot tools for every module | PRD §AI list | Each model behind the provider SPI with evaluation set and audit | A-10 (provider, data egress) |
| **3 Statutory packs** | FI-008/009, MM-012/013, SD-005/006 (GST, e-invoice IRN/QR, e-way bill), TDS/TCS, payroll HCM-024/025 and leave/holiday rules, Schedule III validation | 8 TODO + A-03/A-04/A-20/A-21 | CA/tax-reviewed outputs; sandbox filings pass | **Blocked on you**: reviewers, specs, GSP/IRP sandbox credentials |
| **4 Close the partials** | Acceptance pass on the 76 IN_PROGRESS rows: write missing tests (Postgres, e2e), fill gaps, mark DONE or document a deliberate cut | 76 | DONE count ≥ 90% of non-parked | Module owners sign off |
| **5 Extensions & accelerators** | Treasury & Risk, EHS, Real Estate; industry accelerators; offline PWA; optional multi-tenancy | not in requirement tables | Per-module scope agreed first | Product decision |
| **6 Pilot & release** | Data migration tools (SAP/legacy import), UAT with a pilot customer, DR drill, VAPT, docs/training, licensing/legal (A-12) | — | Pilot go-live checklist | Customer, legal |
| **Parked** | EWM, TM (24 rows) | — | Resume on your instruction | — |

## 3. Sequencing and parallelism
- Wave 0 → Wave 1 are sequential and gate everything.
- After that, **2A–2G can run in parallel on separate branches** (one owner/agent each; shared platform changes go through one integrator). 2A and 2B first (largest value, fewest external dependencies); 2C next; 2D/2E/2F follow; 2G alongside.
- Wave 3 starts only when approvals and sandboxes exist; prepare configuration structures earlier.
- Wave 4 runs continuously per module as each wave finishes.

## 4. Effort (rough, uncertain)
Observed so far: one agent session ≈ 1–6 vertical slices before limits. Remaining ≈ 66 new rows + 76 closing passes + platform/AI/pilot work.
- **Agent sessions:** roughly 60–100.
- **Calendar with agents only, sequential:** many months. **With 3–4 parallel streams plus 4–6 human engineers/functional owners reviewing:** about 9–15 months to a pilot-ready product (excluding EWM/TM and extension modules; statutory waves depend on approval turnaround).
- These are planning estimates, not commitments; the first Maven run may change them either way.

## 5. What I need from you (unblocks the plan)
1. Run Maven + compose (A-11) — or nominate a developer to do so.
2. Answer the open approvals, in this order: A-01, A-09, A-10, A-03/A-04 (name the CA/tax reviewer and GSP choice), A-20/A-21, then the rest.
3. Name human owners per stream (functional lead for FI/CO, MM/SD/WM, PP/QM/PLM/PM, PS, HCM) and a security reviewer.
4. Provide: sample CAD/P6/MS Project files, bank statement formats you target, scanner hardware, and a pilot customer or internal pilot.
5. Confirm scope: are Treasury & Risk, EHS, Real Estate in the first release? Keep EWM/TM parked?

## 6. Risks
- Unverified Spring layer (highest). · Single-agent throughput. · Statutory content accuracy (needs professionals). · Scope breadth vs SAP — plan targets requirement parity, not SAP feature parity. · Hand-written security code until A-01 resolved. · Trademark/licence checks (A-12).

## 7. Tracking
`docs/backlog.csv` (status + evidence), `docs/STATUS.md` (what is verified how), `docs/APPROVALS_REQUIRED.md` (your decisions), `docs/DECISIONS.md` (design log). Each wave ends with a recounted tally and a fresh repo zip.
