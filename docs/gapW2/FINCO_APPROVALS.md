# Wave 2 FI/CO/PS: approvals raised (A-1900..)

Everything below is built behind a switch that ships OFF or empty (or is report-only); none blocks the build. Defaults are stated.

| ID | Topic | Default built | Decision needed |
|---|---|---|---|
| A-1900 | FI-022 journal number ranges: prefix, padding, external ranges | Gap-check report only (`/finance/number-ranges`); numbering unchanged | Prefix and padding per company and document type; whether external number ranges are allowed |
| A-1901 | FI-094 posting from a bank statement (bank charges, interest) | Off (`fi.bank.posting_rules_enabled`); no rule ships; each rule names an explicit counter account; manual journal in the user's name | Which counter accounts, which phrases per bank, who may run `post_rules` (fi.bankstmt.postrules) |
| A-1902 | FI-093 structured statement files | Off (`fi.bank.structured_import`); MT940 and CAMT.053 (one statement per file); balances must equal the document's; BAI2 not supported | Banks and formats in use; whether the file text is kept next to the CSV for audit |
| A-1903 | FI-020 mass change of accounts | Off (`fi.account.mass_change_enabled`); only reporting lines and the blocked flag; reconciliation accounts cannot be blocked | Who may run it (fi.account.massupdate) and which fields may ever be mass-changed |
| A-1904 | PS assignment capacity (PS-001/PS-010 family) | Off (`ps.assignment.enforce_capacity`); day = 8 hours (`ps.assignment.day_hours_milli`) | Hours per working day and whether over-allocation blocks or only warns |
| A-1905 | PS contract against billing plan | Off (`ps.contract.match_billing_plan`) | Whether activation must refuse when contract value differs from the billing plan |
| A-1906 | PS interest on funded project cost | Report only; PS_INTEREST_RATE records, none ship | Rate, basis (cost or net funded) and whether it is ever posted |
| A-1907 | PS-050 single released WBS document per type | Off (`ps.documents.single_released`) | Whether only one released document per WBS element and type is allowed |
| A-1908 | PS network activity types | Off (`ps.network.activity_type_required`) | Whether every network activity needs an activity type and cost element |
| A-1909 | CO-057 planned allocation saved into the plan | Proposal always; saving needs `co.plan.allocation_enabled` (off) | Whether allocation lines may be written into a plan version |
| A-1910 | CO standard hierarchy check | Report only (`co.hierarchy.standard`, empty) | The name of the standard cost-centre hierarchy |
| A-1911 | FI-136 commitments by G/L account | Not built | Needs an MM cost-element to G/L account mapping (MM owner) |
| A-1912 | PS-048 sales order to WBS link | Not built | Needs an SD lookup interface by order number (SD owner) |
| A-1913 | FI-081 payment differences and bank charges on receipts (migration fi V35, events PAYMENT_DIFFERENCE_WRITEOFF, BANK_CHARGE_DEDUCTION) | Off (`fi.ar.payment_differences`); both limits ship 0 = refused; DEMO accounts 550800 and new 551100 Bank charges | The two limits per company, the accounts, who may run the action (fi.custreceipt.apply) |
| A-1914 | FI-088 interest on overdue receivables | Computation only; rate (`fi.ar.overdue_interest_bp`) and day basis (`fi.ar.overdue_day_basis`) ship unset = refused; grace days 0 | Rate, basis, grace, and whether interest may be invoiced per contract; draft invoices only |
| A-1915 | FI-076 customer invoice without sales order | Off (`fi.ar.manual_invoice_enabled`); no tax of any kind (exempt, out of scope, nil rated); income account by determination per category (DEMO INTEREST to 420100) | Whether taxable manual invoices are wanted (GST engine needed); who may post |
| A-1916 | FI-050 expected credit loss | Off (`fi.ecl.enabled`); matrix FI_ECL_RATE ships empty; accounts `fi.ecl.expense_account` and `fi.ecl.allowance_account` blank; true-up journal only | The loss rates (chartered accountant), the two accounts, review frequency |
| A-1917 | CO-026 order settlement by rules | Off (`co.order.settlement_rules`); receivers cost centres or released orders by basis points; no G/L or asset receiver | G/L and asset receivers need ledger posting (A-200) and a settlement profile decision |
| A-1918 | PS-048 sales order to project link | Link record PS_ORDER_LINK, read-only backlog; sales orders unchanged | Whether a sales order line must carry the WBS element (SD change) and whether invoicing must follow the link |
| A-1919 | PS-026 re-billable expenses | Line flag `rebillable` on expense claims, report only, nothing billed | How re-billed expenses enter the project invoice (billing plan or order), and the tax on them |
| A-1920 | FI-116 asset physical inventory | Counts recorded and reported, nothing posted | Treatment of missing or damaged assets (retirement, impairment) |
| A-1921 | FI-045 clearing of old GR/IR balances (SPI fi.api.GrIrBalanceProvider, implemented by mm as GrIrBalanceAdapter) | Off (`fi.grir.clearing_enabled`); age, GR/IR account and offset account ship unset; foreign-currency lines not cleared; each line cleared once (FI_GRIR_CLEARING) | Minimum age, the offset account (price difference or other income), review step before posting |
| A-1922 | PS-051 service entry sheet (PS_SES, interface ps.api.ServiceEntryBooker, fail-closed booker ships) | Off (`ps.ses.enabled`); approval by a person other than the creator; booking refused until MM provides a booker | MM to implement the booker (service receipt against the PO line) |
| A-1923 | FI-118 group assets and low-value assets | Reports only; `fi.asset.low_value_limit` ships 0 = no list; nothing written off | The low-value limit and whether a write-off is allowed at all (tax and depreciation policy) |
| A-1924 | CO-001 controlling area | Data and report only (CO_AREA); company codes of one area must share its currency; CO stays per company code | Cross-company cost centres and a CO currency different from the company currency (translation) |
| A-1925 | PS-047 / PS-006 project material requirements and network components | Requirement list only (PS_MATERIAL_REQ, component fields on network activities); no requisition, planned order or reservation | Whether requirements should feed MRP or purchase requisitions (PP/MM owners) |
| A-1926 | FI-139 report packs | Pack of saved reports run together with CSV; no distribution | Which packs, who receives them (the schedule job exists from wave 1) |

