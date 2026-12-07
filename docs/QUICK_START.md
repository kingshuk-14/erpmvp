# User quick-start by module (services firm, no payroll)

Each section: who, the five things to do first, and what to ask the administrator. Screens open from the launcher at `/`. A tile is hidden when your role lacks the permission; ask the administrator for the role, not for a shared login. If you loaded the demo data (`DEMO_DATA.md`), every example below exists there.

## Finance (controller, accountants)
1. **Periods**: confirm the current fiscal period is open (Finance > Periods).
2. **Chart of accounts**: look up accounts (Finance > Accounts); new accounts come from the administrator (6 digits, reporting lines required).
3. **Journal**: Finance > Journal > New. Debits must equal credits; save as draft, post when correct. Posted entries are final: correct with **Reverse**.
4. **Receivables / Payables**: open items per customer or vendor; ageing reports; customer statement. Customer receipts are the document kind `CUSTRECEIPT` (Finance > Documents).
5. **Reports**: trial balance, general ledger, statements (Ind AS and US GAAP views). Month end: close the period.
Ask the administrator for: new accounts, exchange rates, account determination changes.

## Projects and timesheets (project managers, consultants)
1. Project managers create a **Project** (kind PROJECT) with a WBS, planned cost and a billing plan (kind BILLPLAN: fixed milestones or time-and-material).
2. Consultants enter weekly **Timesheets** (kind TIMESHEET) against the project/WBS, then submit.
3. The project manager (a different person) approves the timesheet.
4. Record cost with **Project cost** (PSCOST) and progress with **Progress** (PSPROGRESS); mark a billing-plan milestone achieved to bill it.
5. Billing creates the customer invoice in finance; follow it in Receivables.
Limits: utilisation and margin dashboards are basic; see `KNOWN_LIMITATIONS.md`.

## CRM and sales billing (account managers)
1. Create a **Lead** (LEAD) from an enquiry; qualify it.
2. Convert to an **Opportunity** (OPPORTUNITY) with value and stage; win or lose it.
3. A won deal becomes a sales order / contract in Sales and Distribution; the billing plan produces invoices.
4. Customers are business partners with role CUSTOMER (shared master data: never create the same client twice, search first).
5. Credit notes and receipts are handled in Finance.
No GST e-invoice is produced: tax is entered on the invoice; the finance team issues the statutory invoice outside AlphaVyne for the pilot.

## Procurement (purchasing, requesters)
1. Create a **Purchase order** (PO) for a vendor partner: lines, quantities, price, delivery date.
2. Release it. A purchase order goes to an approver (maker-checker); you cannot approve your own.
3. Record the **Goods receipt** (GR) when goods or licences arrive (services: confirm the service entry as your process requires).
4. Post the vendor **Invoice** (IV); it is matched against the order and receipt, and approved by a second person.
5. Payment follows in Finance > Payables.

## Human resources, without payroll (HR)
1. **Employees** (EMPLOYEE): one record per person including contractors; reporting line and cost centre are mandatory for project staffing.
2. **Leave**: employees raise a **Leave request** (LEAVEREQUEST); the manager approves.
3. **Timesheets** are owned by projects (above); HR does not approve them unless a role says so.
4. **Recruiting**: vacancies and the public career page (`/careers/<slug>`).
5. Payroll is not available: salaries are processed outside AlphaVyne. The pay-structure data is not a payroll run. Keep salary files out of AlphaVyne.
Personal data: employee records are personal data. Access is by role and company code; do not export lists into shared drives.

## Everyone
- Search by number in the box at the top; open the document, see its history and attachments.
- Approvals waiting for you are on the launcher; nobody can approve something they created.
- Report a problem to the administrator with the document number and what you expected.
