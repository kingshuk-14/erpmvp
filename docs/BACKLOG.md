# AlphaVyne requirement backlog

Source: *AlphaVyne Product PRD & BRD v1.0*. One row per requirement ID. The builder agent keeps `docs/backlog.csv` as the single source of truth for status (`TODO` / `IN_PROGRESS` / `DONE` / `DEFERRED`) and records evidence (test name or file) in `notes`.

Total: **179** requirements in 15 modules. FI-001…FI-013 are covered in part by the existing Finance prototype (see `docs/ARCHITECTURE.md` §9).


## FI — Financial Accounting  (Phase 1; 13 reqs; {'High': 10, 'Medium': 3})

| ID | Requirement | Pri |
|---|---|---|
| FI-001 | Multi-entity, multi-currency, multi-GAAP general ledger with a configurable chart of accounts per legal entity. | High |
| FI-002 | Accounts Payable: OCR-assisted invoice capture, automated 3-way match (PO–GRN–Invoice), payment runs, vendor-statement reconciliation. | High |
| FI-003 | Accounts Receivable: customer invoicing, dunning, credit management, and AI-assisted cash-application matching. | High |
| FI-004 | Fixed-asset accounting: acquisition, depreciation (multiple methods/books), disposal and revaluation. | High |
| FI-005 | Automated bank reconciliation via statement import (MT940/BAI2/Open Banking API) with AI-assisted matching. | High |
| FI-006 | Parallel-ledger reporting so one transaction satisfies local statutory GAAP and group IFRS/US-GAAP simultaneously. | High |
| FI-007 | Period-end close automation: checklist engine, accrual/deferral automation, and close-cycle analytics. | High |
| FI-008 | Configurable tax engine covering VAT/GST/sales-tax across jurisdictions, with e-invoicing connectors — including, for India, automated e-invoice generation with IRN and QR code via GSP connectivity to the GST Invoice Registration Portal (IRP). | High |
| FI-009 | India GST return-filing integration with the Government GST Portal (GSTN): GSTR-1, GSTR-2A/2B reconciliation and GSTR-3B data preparation, with mismatch reporting against purchase/sales registers. | High |
| FI-010 | Intercompany accounting with automated elimination for group consolidation. | Medium |
| FI-011 | Basic treasury functions — cash positioning and bank connectivity — with full Treasury & Risk capability available as an extension module (Section 9.1). | Medium |
| FI-012 | Localisable statutory and management reporting packs, configurable per country of operation. | Medium |
| FI-013 | Full audit trail with role-based segregation of duties (maker-checker) on every posting. | High |

## CO — Controlling  (Phase 1; 8 reqs; {'High': 5, 'Medium': 3})

| ID | Requirement | Pri |
|---|---|---|
| CO-001 | Cost-centre and profit-centre accounting with flexible hierarchies and configurable allocation cycles. | High |
| CO-002 | Internal-order management for cross-functional cost tracking (capex, R&D, campaigns). | Medium |
| CO-003 | Product costing — standard cost estimate, actual costing and material/labour/overhead variance analysis. | High |
| CO-004 | Profitability analysis (contribution margin) by product, customer, channel or project. | High |
| CO-005 | Driver-based budgeting, planning and rolling-forecast workbench. | High |
| CO-006 | Overhead allocation and activity-based costing. | Medium |
| CO-007 | Real-time cost-posting integration from MM, PP, PS and HCM. | High |
| CO-008 | Management dashboards: cost-centre variance and profitability heat-maps. | Medium |

## MM — Materials Management & Procurement  (Phase 1; 14 reqs; {'High': 8, 'Medium': 5, 'Low': 1})

| ID | Requirement | Pri |
|---|---|---|
| MM-001 | Configurable, industry-neutral material master supporting any classification scheme (raw material, component, MRO, service). | High |
| MM-002 | Purchase Requisition → RFQ → PO → Goods Receipt → Invoice workflow with a configurable approval matrix. | High |
| MM-003 | Vendor master, vendor evaluation/scorecarding, e-sourcing/e-tendering and reverse-auction support. | High |
| MM-004 | Contract and scheduling-agreement management (blanket POs, release orders/call-offs). | Medium |
| MM-005 | Multi-location, multi-warehouse inventory with batch/serial traceability where the industry requires it. | High |
| MM-006 | Inventory valuation (FIFO / weighted-average / standard cost), ageing analysis and obsolescence reporting. | High |
| MM-007 | Subcontracting workflow — issue of components to a job-worker, receipt of finished sub-assemblies, consumption reconciliation. | Medium |
| MM-008 | AI-driven demand forecasting and supplier-risk scoring (financial health, geopolitical/logistics exposure). | Medium |
| MM-009 | Incoming-inspection integration with QM before goods-receipt acceptance. | High |
| MM-010 | Digital punch-out/e-catalogue workflow for indirect (MRO) procurement. | Low |
| MM-011 | Import/export documentation and landed-cost tracking, with a configurable local-content/compliance pack for regulated industries. | Medium |
| MM-012 | India inbound e-way bill capture and validation against the goods receipt (PO-based receipts, subcontracting dispatches and stock transfers) exceeding the statutory value threshold, integrated with the GST e-way bill portal. | High |
| MM-013 | India vendor e-invoice (IRN) reconciliation against goods receipt and purchase invoice, flagging mismatches before invoice posting. | Medium |
| MM-014 | Material reservation and issue against a cost object (project, production order, cost centre), posting automatically to CO/FI. | High |

## SD — Sales & Distribution  (Phase 1; 12 reqs; {'High': 7, 'Medium': 5})

| ID | Requirement | Pri |
|---|---|---|
| SD-001 | Quotation and sales-order management with a configurable pricing/discount engine. | High |
| SD-002 | Available-to-Promise (ATP) and capable-to-promise checks against live inventory and production capacity. | High |
| SD-003 | Contract and framework-agreement management with call-off tracking. | Medium |
| SD-004 | Flexible billing models — one-time, milestone/progress billing and recurring/subscription billing. | High |
| SD-005 | India e-invoicing: automatic e-invoice (IRN/QR code) generation on billing-document creation via GSP connectivity to the GST Invoice Registration Portal (IRP), with the signed invoice and QR code embedded on the printed/PDF invoice. | High |
| SD-006 | India e-way bill generation, updating and cancellation for outbound deliveries exceeding the statutory value threshold, auto-populated from the delivery document and synchronised with transporter/vehicle details (with TM where used). | High |
| SD-007 | Credit management with configurable customer credit-limit checks and holds. | High |
| SD-008 | Returns and RMA (Return Merchandise Authorisation) management. | Medium |
| SD-009 | Self-service customer portal for order status and delivery tracking. | Medium |
| SD-010 | AI-assisted quote/bid costing grounded in historical cost and margin data. | Medium |
| SD-011 | Export-compliance checks and multi-currency order handling. | Medium |
| SD-012 | Seamless handoff from CRM opportunity to SD sales order (lead-to-cash continuity). | High |

## PP — Production Planning  (Phase 1; 10 reqs; {'High': 8, 'Medium': 2})

| ID | Requirement | Pri |
|---|---|---|
| PP-001 | Master production scheduling and MRP (Material Requirements Planning) run across all plants. | High |
| PP-002 | Support for make-to-stock, make-to-order, engineer-to-order and configure-to-order manufacturing strategies within one system. | High |
| PP-003 | Finite and infinite capacity planning for critical resources (machines, labour, tooling). | High |
| PP-004 | Real-time shop-floor progress capture via barcode/RFID/tablet, replacing manual paper travelers. | High |
| PP-005 | Routing and BOM management with engineering-to-manufacturing BOM conversion. | High |
| PP-006 | Configurable computer-vision quality checkpoints (defect detection) at any process step. | Medium |
| PP-007 | Rework and non-conformance feedback loop with automatic re-planning. | High |
| PP-008 | Digital, paperless work instructions accessible on shop-floor tablets. | High |
| PP-009 | Bottleneck/exception alerting to supervisors and planners in real time. | Medium |
| PP-010 | OEE, downtime and bottleneck dashboards per work centre. | High |

## QM — Quality Management  (Phase 1; 10 reqs; {'High': 5, 'Medium': 5})

| ID | Requirement | Pri |
|---|---|---|
| QM-001 | Configurable inspection plans mapped to any material, process or applicable quality standard. | High |
| QM-002 | Incoming, in-process and final inspection workflows. | High |
| QM-003 | Non-Conformance Report (NCR) workflow with root-cause analysis and CAPA (Corrective/Preventive Action) tracking. | High |
| QM-004 | Certificate of Conformance / Material Test Certificate generation and verification. | High |
| QM-005 | Statistical Process Control (SPC) dashboards for any measured process parameter. | Medium |
| QM-006 | Calibration management for test and measurement equipment, synchronised with PM's asset register. | Medium |
| QM-007 | Native computer-vision defect-detection integration, configurable per production line. | Medium |
| QM-008 | Supplier quality scorecards feeding MM's vendor-evaluation process. | Medium |
| QM-009 | Full audit trail exportable for external/regulatory audit, with a configurable industry-standard compliance pack (e.g. defence QA, GMP, aerospace). | High |
| QM-010 | Post-delivery warranty/defect-liability tracking with NLP-assisted root-cause clustering. | Medium |

## PM — Plant Maintenance & Assets  (Phase 1; 10 reqs; {'High': 6, 'Medium': 4})

| ID | Requirement | Pri |
|---|---|---|
| PM-001 | Asset master and equipment hierarchy configurable for any plant, facility or fleet type. | High |
| PM-002 | Preventive-maintenance scheduling — calendar-based and usage/meter-based. | High |
| PM-003 | Predictive maintenance via IoT sensor integration (vibration, temperature, load) feeding ML-based failure-prediction models. | Medium |
| PM-004 | Breakdown-maintenance workflow: notification → work order → root-cause capture → close-out. | High |
| PM-005 | Calibration scheduling for test and measurement equipment, synchronised with QM. | High |
| PM-006 | Spare-parts inventory linkage to MM with automatic reorder triggers. | High |
| PM-007 | Maintenance-cost tracking rolled up to the relevant cost centre in CO. | Medium |
| PM-008 | Configurable statutory/safety inspection compliance tracking per jurisdiction and equipment class. | High |
| PM-009 | Mobile maintenance app — work order, checklist and digital sign-off on any device. | Medium |
| PM-010 | MTBF/MTTR dashboards and digital-twin integration for predictive maintenance scoping. | Medium |

## PS — Project Systems  (Phase 1; 11 reqs; {'High': 9, 'Medium': 2})

| ID | Requirement | Pri |
|---|---|---|
| PS-001 | Hierarchical Project → WBS → Activity structure, cloned from reusable, industry-configurable project templates. | High |
| PS-002 | Multi-project, multi-site portfolio views with roll-up dashboards. | High |
| PS-003 | Milestone-based progress billing against contract terms, including advance, stage-payment and retention logic. | High |
| PS-004 | Full Earned Value Management: BCWS, BCWP, ACWP, CPI, SPI, EAC, ETC at WBS, project and portfolio level. | High |
| PS-005 | Two-way integration/import-export with Primavera P6 and MS Project. | High |
| PS-006 | Budget-vs-actual tracking at WBS and cost-centre level, reconciled with CO/FI in real time. | High |
| PS-007 | Change-order/variation management with automatic schedule and budget re-baselining. | High |
| PS-008 | Resource loading and levelling of people and equipment across projects and sites. | Medium |
| PS-009 | Critical-path analysis with schedule-risk simulation (Monte Carlo) for delivery-date confidence. | Medium |
| PS-010 | Configurable stage-gate approval workflows. | High |
| PS-011 | Role-based programme dashboards with drill-down from portfolio to task level. | High |

## PLM — Product Lifecycle Mgmt  (Phase 1; 10 reqs; {'High': 6, 'Medium': 4})

| ID | Requirement | Pri |
|---|---|---|
| PLM-001 | CAD-neutral document and 3D-model vault with connectors/exchange-format ingestion for major CAD/design platforms. | High |
| PLM-002 | Governed EBOM-to-MBOM transformation workflow with mandatory review/approval gates. | High |
| PLM-003 | Engineering Change Notice (ECN/ECR) workflow with automatic impact analysis across open orders, purchase requisitions and inspection plans. | High |
| PLM-004 | Design-freeze and baseline versioning, with configuration/variant management for product families. | High |
| PLM-005 | Lightweight web-based 3D/2D viewer for shop-floor or field use — no full CAD licence required at the point of use. | High |
| PLM-006 | Requirement Traceability Matrix linking customer/regulatory requirements → design elements → test evidence. | Medium |
| PLM-007 | As-built documentation capture feeding a digital product record. | Medium |
| PLM-008 | Reusable, standard-parts component library shared across product families. | Medium |
| PLM-009 | AI-assisted generative design support and automated BOM extraction from 3D models. | Medium |
| PLM-010 | Full document control: revision history, markups/redlines and e-signature approval routing. | High |

## WM — Warehouse Management  (Phase 1; 6 reqs; {'High': 3, 'Medium': 3})

| ID | Requirement | Pri |
|---|---|---|
| WM-001 | Multi-warehouse, multi-bin location management with directed put-away and picking strategies. | High |
| WM-002 | Barcode/RFID-based inbound, outbound and cycle-count processes. | High |
| WM-003 | Basic wave/batch picking and slotting recommendations. | Medium |
| WM-004 | Straightforward cross-docking for pass-through flows. | Medium |
| WM-005 | Real-time inventory visibility with AI-assisted, demand-driven replenishment. | Medium |
| WM-006 | Tight integration with MM for stock transfer and PP for production kitting. | High |

## EWM — Extended Warehouse Mgmt  (Phase 2; 11 reqs; {'High': 2, 'Medium': 8, 'Low': 1})

| ID | Requirement | Pri |
|---|---|---|
| EWM-001 | Advanced wave management and optimisation engine (order priority, carrier cutoff, labor availability, multi-criteria). | High |
| EWM-002 | Yard management: dock/door scheduling, trailer and yard-move tracking, appointment scheduling for inbound/outbound. | High |
| EWM-003 | Warehouse labor management: engineered labor standards, productivity tracking, incentive calculation. | Medium |
| EWM-004 | Value-added services (VAS) workflows: kitting, deconsolidation, re-labelling, light assembly performed within the warehouse. | Medium |
| EWM-005 | Advanced slotting optimisation using velocity/ABC analysis and seasonal-demand modelling. | Medium |
| EWM-006 | Multi-client / multi-stock-owner warehousing (3PL-style) with activity-based billing. | Medium |
| EWM-007 | Automation and robotics integration (conveyors, sorters, AS/RS, AMRs) via standard device interfaces. | Medium |
| EWM-008 | Opportunistic and planned advanced cross-docking with automatic wave reassignment. | Medium |
| EWM-009 | Physical-inventory and cycle-count optimisation using statistical sampling. | Low |
| EWM-010 | Returns / reverse-logistics processing workflow within the warehouse. | Medium |
| EWM-011 | Advanced task interleaving and dynamic resource reallocation across zones. | Medium |

## TM — Transportation Mgmt  (Phase 2; 13 reqs; {'High': 5, 'Medium': 7, 'Low': 1})

| ID | Requirement | Pri |
|---|---|---|
| TM-001 | Multi-modal transportation planning (road, rail, sea, air) with mode/carrier optimisation. | High |
| TM-002 | Freight RFQ and carrier contract/rate management, integrated with SRC's sourcing engine for carrier sourcing events. | High |
| TM-003 | Load-building and consolidation optimisation (pallet/container fill, multi-stop routing). | Medium |
| TM-004 | Freight order/tender management with carrier acceptance/rejection workflow. | High |
| TM-005 | Real-time shipment track-and-trace with exception alerting (delay, route deviation). | High |
| TM-006 | Freight audit and payment: automated invoice matching against contracted rates, discrepancy management. | High |
| TM-007 | Dock/yard appointment scheduling integrated with EWM's yard management. | Medium |
| TM-008 | India e-way bill Part-B updates (vehicle number, transporter ID, transhipment) as a shipment moves, keeping SD/MM-generated e-way bills synchronised with actual transport execution. | Medium |
| TM-009 | Delivery / proof-of-delivery capture (e-POD) with automatic customer notification. | Medium |
| TM-010 | Transportation cost allocation back to the originating sales order, purchase order or project (SD/MM/PS). | Medium |
| TM-011 | Emissions/carbon-footprint tracking per shipment and per carrier, feeding ESG reporting. | Medium |
| TM-012 | AI-assisted carrier selection and dynamic routing based on cost, service level and historical performance. | Medium |
| TM-013 | Returns-transportation and reverse-logistics coordination. | Low |

## HCM — Human Capital Mgmt (SuccessFactors-equivalent)  (Phase 1; 29 reqs; {'High': 16, 'Medium': 11, 'Low': 2})

| ID | Requirement | Pri |
|---|---|---|
| HCM-001 | Core HR: global employee master with position management, org-chart visualisation and country-specific data models for multi-country workforces (an Employee Central equivalent). | High |
| HCM-002 | Global assignment and international mobility management — expatriate tracking, home/host country compensation split. | Medium |
| HCM-003 | Configurable business-rules engine for HR data validation, workflow triggers and approvals. | High |
| HCM-004 | Employee and manager self-service portal (personal data, org chart, leave requests, approvals) on web and mobile. | High |
| HCM-005 | Recruiting: job-requisition creation and approval workflow, with multi-channel job posting (career site, job boards, social). | High |
| HCM-006 | Candidate relationship management (CRM): talent pools, sourcing and pipeline nurturing ahead of a live requisition. | Medium |
| HCM-007 | Applicant tracking with configurable interview scheduling, structured scorecards and collaborative hiring-team feedback. | High |
| HCM-008 | Offer management with approval routing, e-offer-letter generation and offer-acceptance tracking. | Medium |
| HCM-009 | Career-site builder for employer branding and the candidate application experience. | Low |
| HCM-010 | Onboarding: pre-boarding portal for new hires — document collection, forms and policy acknowledgment — completed before day one. | High |
| HCM-011 | New-hire onboarding workflow: buddy/mentor assignment, equipment/access-provisioning tasks, and 30/60/90-day check-ins. | Medium |
| HCM-012 | Goal management with cascading/aligned goals from company to individual level, and continuous goal check-ins. | High |
| HCM-013 | Continuous performance feedback (real-time feedback requests, praise, coaching notes) alongside formal review cycles. | Medium |
| HCM-014 | Configurable performance-review templates with calibration sessions and 9-box (performance × potential) grids. | High |
| HCM-015 | Compensation planning and statement generation — merit increase, bonus and total-rewards statements — with budget-guided worksheets for managers. | High |
| HCM-016 | Long-term incentive and equity-award tracking (RSU/stock options) where applicable. | Low |
| HCM-017 | Succession planning: talent pools, successor nomination, readiness rating and org-chart-based succession views. | Medium |
| HCM-018 | Individual development plans (IDPs) linked to career-path and competency-gap analysis. | Medium |
| HCM-019 | Learning Management System (LMS): course catalogue (instructor-led, virtual, digital/self-paced), enrolment and completion tracking. | High |
| HCM-020 | Compliance-training assignment with automated expiry/renewal alerts and audit-ready completion records, including industry/role-specific certification tracking. | High |
| HCM-021 | Time tracking and timesheet capture (clock-in/out, project/task time allocation) integrated with PP/PS labour scheduling. | High |
| HCM-022 | Absence and leave management — configurable leave types, accrual rules, approval workflow and team leave calendars. | High |
| HCM-023 | Shift scheduling and roster management with skill/certification-based assignment. | High |
| HCM-024 | Payroll engine with configurable statutory rules per country, pay-scale/union-agreement structures, and off-cycle/retroactive payroll runs. | High |
| HCM-025 | Payroll-to-Finance posting integration (GL, cost-centre allocation) with full audit trail. | High |
| HCM-026 | Workforce analytics dashboards — headcount, attrition, diversity, span-of-control and pay-equity reporting. | Medium |
| HCM-027 | Strategic workforce planning: headcount and skills-gap forecasting against demand/orderbook, feeding PS/PP capacity models. | Medium |
| HCM-028 | Contract/contingent-workforce management, including site access-control integration. | Medium |
| HCM-029 | Employee engagement and pulse-survey capability with sentiment analytics (an Employee Experience Management equivalent). | Medium |

## SRC — Strategic Sourcing (Ariba-equivalent)  (Phase 1; 15 reqs; {'High': 11, 'Medium': 4})

| ID | Requirement | Pri |
|---|---|---|
| SRC-001 | Strategic sourcing workbench: RFI/RFP/RFQ (RFx) creation, publication and structured response collection, configurable per spend category. | High |
| SRC-002 | Online reverse e-auction engine with live bidding, configurable ranking visibility and auto-extend/overtime rules. | High |
| SRC-003 | Supplier self-registration and guided onboarding workflow — document collection (certifications, insurance, banking details), compliance checks and approval routing — before a supplier is activated in MM's vendor master. | High |
| SRC-004 | Supplier 360 profile — spend history, quality/delivery performance, compliance status and risk score — shared live with MM, QM and PM rather than duplicated. | High |
| SRC-005 | Weighted, configurable bid-scoring and comparative-statement generation (commercial + technical + sustainability criteria) with full audit trail. | High |
| SRC-006 | AI-assisted supplier discovery and shortlisting from the qualified supplier base, with should-cost modelling and AI bid-benchmarking against historical award data. | Medium |
| SRC-007 | Continuous supplier risk scoring — financial health, geopolitical exposure, ESG/compliance signals, single-source dependency — refreshed on an ongoing basis, not just at onboarding, with automated alerts on risk-tier changes. | High |
| SRC-008 | Category management workspace: spend-under-management dashboards, savings tracking (negotiated vs. realised) and category strategy playbooks. | Medium |
| SRC-009 | Contract Lifecycle Management (CLM): clause library, redlining/negotiation workflow, e-signature, obligation and milestone tracking, and automatic renewal/expiry alerts — feeding awarded terms straight into MM's contract/scheduling-agreement records. | High |
| SRC-010 | Contract-compliance tracking — spend against contracted terms, with maverick (off-contract) spend detection and alerting. | High |
| SRC-011 | Supplier collaboration portal — an Ariba Network equivalent, run natively — for RFx participation, PO acknowledgement, ASN visibility, invoice submission, scorecard access and dispute/query management. | High |
| SRC-012 | ESG and supplier-diversity tracking (minority-owned, local-content, sustainability certifications, carbon intensity) reportable at category and enterprise level. | Medium |
| SRC-013 | Direct, no-re-keying handoff of awarded sourcing events into MM purchase orders, contracts, pricing conditions and vendor-master updates. | High |
| SRC-014 | Supplier performance scorecarding (OTIF, quality-rejection rate, responsiveness) feeding back automatically into future sourcing-event shortlists and scoring. | Medium |
| SRC-015 | Configurable approval workflows for sourcing-event award and contract sign-off, tied into the shared workflow/approvals engine (Section 10.3). | High |

## CRM — Customer Relationship Mgmt  (Phase 1; 7 reqs; {'High': 3, 'Medium': 3, 'Low': 1})

| ID | Requirement | Pri |
|---|---|---|
| CRM-001 | Lead and opportunity management with configurable pipeline stages and forecasting. | High |
| CRM-002 | Account and contact management providing a 360-degree customer view across all modules. | High |
| CRM-003 | One-click handoff from won opportunity to SD sales order. | High |
| CRM-004 | Service/support ticket management with SLA tracking. | Medium |
| CRM-005 | Marketing campaign management and response tracking. | Low |
| CRM-006 | AI-assisted lead scoring and churn/renewal-risk prediction. | Medium |
| CRM-007 | Customer self-service portal for orders, tickets and account status. | Medium |
