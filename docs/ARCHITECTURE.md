# AlphaVyne ERP — target architecture (Spring Boot · PostgreSQL · React)

Status: **proposal for approval** · derived from *AlphaVyne PRD & BRD v1.0* (179 requirements, 15 modules; see `BACKLOG.md`).
The builder agent treats this file as the contract. Changing a decision here requires a recorded entry in `docs/DECISIONS.md`.

## 1. Decisions that differ from the PRD (please confirm)
| PRD v1.0 says | This blueprint | Why |
|---|---|---|
| Node.js/NestJS backend | **Spring Boot 3 / Java 21** | Your instruction. Update PRD §"Technology" before it goes to customers. |
| Independent microservices per module, Kafka/Pulsar | **Modular monolith (Spring Modulith) first**, one deployable, one PostgreSQL, **one schema per module**; transactional-outbox events; modules can be split out later | SAP's integrity comes from posting in one transaction (goods receipt + stock + GL together). Microservices make that a distributed-transaction problem on day one. A single JAR is also far easier to run on-prem. Kafka becomes an optional outbox publisher for scale/integration. |
| Next.js | **React 18 + TypeScript + Vite SPA** (Next.js optional later) | Your instruction ("React JS"); the ERP is behind login so SSR gives little. |
| Python FastAPI AI services | **Spring `platform-ai` gateway** now; Python sidecar only for ML (forecasting, vision) | One security/audit path for all AI traffic. |

## 2. Module layout (backend)
```
backend/src/main/java/com/alphaxine/alphavyne/
  platform/   iam · org · config · masterdata · numbering · events · workflow · audit · documents · ai
  fi/ co/ mm/ sd/ pp/ qm/ pm/ ps/ plm/ wm/ hcm/ src/ crm/        (Phase 1)
  ewm/ tm/                                                          (Phase 2)
  <module>/api        published facade + events — the ONLY thing other modules may import
  <module>/internal   domain, services, repositories, web — package-private
```
* Rules enforced by an ArchUnit/Spring Modulith test: no module imports another's `internal`; no cross-schema SQL joins
  (read another module's data through its `api` or a published read view); no cycles.
* Flyway: `db/migration/<module>/V<n>__*.sql`, each module owns its schema (`fi`, `mm`, `sd`, …) and its own history table.
* Every table has `company_code`/tenant columns where the business needs them (§4), `created_at/by`, and optimistic-lock `version`.

## 3. Integration "like SAP"
1. **One master data, shared.** A single *Business Partner* (customer + vendor + employee + bank roles), *Material*, *UoM*, *Currency & rates*, *Tax code*, *Calendar* in `platform-masterdata`. Modules reference IDs; they never copy master data.
2. **Organisation structure** in `platform-org`: Client → Legal entity/Company code → Plant → Storage location; Purchasing org/group; Sales org/channel/division; Controlling area, Cost centre, Profit centre. Authorisation, numbering, account determination and reporting all key off this tree.
3. **Account determination (the OBYC/VKOA idea).** Business modules never write GL lines. They call `fi.api.PostingApi.post(PostingRequest)` with a *business event* (e.g. `GR_FOR_PO`, `INVOICE_RECEIPT`, `SALES_BILLING`, `PRODUCTION_ORDER_SETTLEMENT`, `DEPRECIATION_RUN`, `PAYROLL_POSTING`) plus dimensions (material group, plant, partner group). FI resolves accounts from rules configured in the Admin Console, builds the balanced entry, and posts it **in the caller's transaction**. If determination fails the whole business transaction rolls back, as in SAP.
4. **Document flow.** `platform-documents` keeps a `document_link(source_type, source_id, target_type, target_id)` graph (Quotation → Order → Delivery → Billing → FI doc → Payment; Req → RFQ → PO → GR → IR → Payment). Every document screen shows its flow; reversals/cancellations follow it.
5. **Events** (`platform-events`): transactional outbox table + Spring application events. Used for *non-atomic* reactions (notifications, search indexing, AI indexing, analytics, external connectors), not for postings.
6. **End-to-end flows the agent must demonstrate with an automated scenario test:**
   * **Procure-to-pay:** SRC (RFQ/award/contract) → MM (PO) → WM (goods receipt) → FI-AP (3-way match, payment) → CO.
   * **Order-to-cash:** CRM (lead/opportunity) → SD (quotation, order, delivery via WM) → billing → FI-AR → cash application.
   * **Plan-to-produce:** PLM (BOM/routing) → PP (planned/production order) → MM (component issue) → QM (inspection lot) → CO (order settlement) → FI.
   * **Maintain-to-account:** PM (notification, order) → MM (spares) → CO/FI (settlement, depreciation).
   * **Hire-to-retire:** HCM (employee, time, payroll) → FI/CO (payroll posting).
   * **Project-to-profit:** PS (WBS, budget) → MM/PP/HCM actuals → CO → billing (SD).

## 4. Multi-entity, multi-currency, multi-GAAP (FI-001) — prerequisite for everything else
The Finance prototype is single-company. Before other modules post to it: add `company_code` to journals, per-company numbering and hash chain, transaction/local/group currency with rate tables, per-company chart of accounts assignment, and year-end close. This is **Phase 1** of the build plan, ahead of any other business module.

## 5. Identity, authorisation, audit
* AuthN: OIDC (Keycloak for on-prem, any OIDC IdP for cloud); local users for small installs. Spring Security resource server, JWT.
* AuthZ: **RBAC** (role → permission = `module.object.action`, e.g. `fi.journal.post`) **+ ABAC** scoping by org unit (company code, plant, cost centre, sales org). SoD rules (e.g. cannot create and approve the same PO / post and release payment) evaluated centrally; maker–checker via `platform-workflow`.
* Every controller method declares a permission; a test fails the build if any endpoint lacks one.
* Audit: append-only `audit.event` (who/what/when/before-after), plus the existing hash-chained ledger for financial postings.
* Security baseline from PRD §Non-functionals: TLS 1.3, AES-256 at rest (volume/pgcrypto for sensitive columns), secrets outside the image, VAPT before go-live.

## 6. Admin & Configuration Console (separate area of the app, role `ADMIN`/`CONFIG_MANAGER`)
| Section | Manages |
|---|---|
| Organisation | Legal entities, plants, storage locations, purchasing/sales orgs, cost/profit centres, calendars |
| Master data | Business partners, materials, UoM, currencies & rates, tax codes (incl. GST), banks, payment terms, import/export (CSV/Excel) with validation and dry-run |
| Users & access | Users, roles, permission matrix, org-scope assignments, SoD rules, SSO/OIDC settings, password/MFA policy, access review report |
| Modules & features | Activate/deactivate modules per entity, feature flags, industry-accelerator packs, compliance packs (e.g. India GST) |
| Number ranges & document types | Per entity/type/year ranges, prefixes |
| Account determination | Rule tables per business event (§3.3) with test-a-posting simulator |
| Workflow & approvals | Approval chains by amount/org/doc type, delegations, escalation timers |
| Integrations | Connectors (GSP/IRP, banks, CAD, P6, IoT), credentials in a secret store, health/retry queue |
| AI | Provider & model per use case, data scopes, enabled tools, redaction rules, usage and cost, prompt/tool audit |
| System | Audit viewer, job scheduler, notifications/SMTP, backups status, licence, health |
* **Configuration is data**, versioned and audited. Every change is a draft → review → activate with who/when. A **configuration transport** exports a signed YAML bundle from DEV/UAT and imports it into PROD (the SAP "transport" idea) so environments stay reproducible.

## 7. Gen AI inside the ERP (`platform-ai`)
* **Provider SPI** with adapters: on-prem open-weight models via an OpenAI-compatible endpoint (vLLM/Ollama on the customer's GPU), Azure OpenAI, AWS Bedrock, Vertex. Chosen per customer **and per use case** in the Admin Console. **Default for on-prem: nothing leaves the network.**
* **Copilot = tool calling, not free-form SQL.** Each module publishes *tools* (JSON-schema'd, e.g. `mm.search_purchase_orders`, `fi.get_trial_balance`, `sd.draft_sales_order`). The model can only call registered tools.
* **Runs as the user.** Tool calls execute with the caller's identity and permissions/ABAC scope; the AI has no service-account superpowers. Row- and field-level security therefore applies automatically.
* **AI proposes, human disposes.** Write-type tools only create *drafts* (or workflow tasks) the user reviews and confirms in the normal UI. No AI-initiated posting, payment, approval or master-data change.
* **RAG** over documents and records using `pgvector` in the same PostgreSQL; the ACL filter is applied at query time (a user's retrieval set = what they may open).
* **Prompt-injection hygiene:** record/document text is passed as delimited *data*, never as instructions; tool results are size-capped and sanitised; no tool can reach the network or filesystem; per-user rate limits.
* **Audit:** every prompt, retrieved source IDs, tool call, and result summary is logged (with optional redaction of PII/amounts); visible to auditors in the Console.
* **First use cases (ship with the module that owns the data):** natural-language search and Q&A over a module's data; document summarisation (contracts, RFQs, tickets); drafting (emails, PO/order text, collection reminders); variance and exception explanations (FI/CO); bank-reconciliation and 3-way-match *suggestions* (FI); report/KPI narration. Predictive/vision features from PRD §7 (forecasting, predictive maintenance, defect detection) follow via a Python sidecar behind the same gateway.

## 8. Frontend
React 18 + TypeScript + Vite; React Router; TanStack Query; a typed API client **generated from the backend OpenAPI spec** (springdoc) so UI and API can't drift; component library with a shared **DataGrid**, **Document form (header + lines)**, **Approval inbox**, **Document-flow viewer**, **Admin forms**, and a persistent **AI side panel**. Shell = launcher of modules the user's roles allow (like a Fiori launchpad). Palette/typography as in the Finance prototype. WCAG-AA, keyboard-first data entry, i18n-ready (en-IN default), PWA for shop-floor/field screens in PP/QM/PM/WM.

## 9. Existing Finance prototype → `fi` module
Keep: double-entry engine, integer paise, hash chain, Ind AS/US GAAP ledgers, DB triggers, tests. Change: move into `fi/internal`; expose `fi.api.PostingApi`; add company code, currency, account-determination, periods per company, year-end close; replace the single-user stub with `platform-iam`.

## 10. Deployment (cloud **and** on-prem from the same artifacts)
* Artifacts: one backend image, one frontend image, Flyway migrations in the jar.
* **Compose profile `onprem`:** PostgreSQL (+pgvector), backend, frontend/nginx, Keycloak, MinIO, vLLM/Ollama (GPU optional), Prometheus/Grafana/Loki. Works air-gapped (images pre-loaded).
* **Helm chart** for Kubernetes (on-prem or EKS/GKE/AKS) with values for managed Postgres, S3/GCS/Blob, external OIDC, and external LLM endpoints.
* 12-factor config (env/secret mounts). Backups: `pg_dump`/WAL archiving documented and tested. Health: Actuator + readiness/liveness. Terraform modules per cloud later.
* Single-tenant by default; multi-tenant (schema- or row-level) is a deliberate later increment (PRD "optional").

## 11. Build order
| Phase | Scope | Exit criteria |
|---|---|---|
| 0 Platform | iam, org, config, masterdata, numbering, events, audit, workflow skeleton, **App shell + Admin Console**, OpenAPI client, CI, compose profile `onprem`, Spring Modulith/ArchUnit tests | Admin can create entity/plant/users/roles; permission-gated menu; config transport round-trip works |
| 1 FI core | Migrate Finance prototype; multi-entity/currency; account determination; PostingApi; AP/AR sub-ledger skeleton; year-end close; GST pack design | FI-001…FI-004 DONE with tests; other modules can post |
| 2 Procure-to-pay | SRC, MM, WM, FI-AP | P2P scenario test green |
| 3 Order-to-cash | CRM, SD, FI-AR | O2C scenario test green |
| 4 Manufacturing | PLM, PP, QM, CO | Plan-to-produce scenario green |
| 5 Assets & projects | PM, PS | Maintain-to-account, project-to-profit green |
| 6 People | HCM (29 reqs) | Hire-to-retire green |
| 7 Phase-2 modules | EWM, TM | Per PRD §3.2 |
| AI (continuous) | Gateway + copilot shell in Phase 0; each module ships its tools & RAG sources with the module | Per-module AI acceptance list in `docs/ai/<module>.md` |
| Hardening | Performance (<2 s screens), VAPT, DR drill, accelerator & compliance packs | PRD non-functionals met |
Realistic expectation: this is a multi-year, multi-team programme (SAP-equivalent breadth). The agent produces working vertical slices per session; human engineers, a functional-consulting owner for each module, and a chartered accountant for FI/GST sign-off are still required.
