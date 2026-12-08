#!/usr/bin/env node
// AlphaVyne pilot DEMO data set: a fictional SAP / IT consulting services firm ("Demo Consulting Pvt Ltd", company code DM01, office DM10), the profile of the
// first pilot customer, loaded through the public REST API as a person with the Administrator role would do it by hand: the data-migration importers for the
// organisation, chart of accounts, partners, opening balances, open items and employees, then real documents for sales (CRM), projects and milestone billing,
// timesheets, procurement and leave. No payroll and no tax e-invoicing. Every name is invented.
//
//   node ops/demo/demo-data.mjs load   [--base http://localhost:8080] [--user admin]   (password in AV_ADMIN_PASSWORD)
//   node ops/demo/demo-data.mjs status [--base ...]
//
// The load is repeatable: importers skip rows they already imported (idempotency keys) and the document part is skipped once its marker exists.
// Removal is NOT an API action (posted accounting documents are immutable); see ops/demo/remove-demo.sh and docs/DEMO_DATA.md.
import { pathToFileURL } from 'node:url';

export const DEMO = { company: 'DM01', plant: 'DM10', sloc: '0001', currency: 'INR', note: 'DEMO data set v1 (fictional)', fyStart: '2026-04-01' };

export async function client(base, user, password) {
  let token = null;
  const call = async (method, path, body, okStatuses = [200, 201, 204]) => {
    const res = await fetch(base + path, { method, headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: `Bearer ${token}` } : {}) }, body: body === undefined ? undefined : JSON.stringify(body) });
    let data = null;
    try { data = await res.json(); } catch { /* empty body */ }
    if (!okStatuses.includes(res.status)) throw new Error(`${method} ${path} -> HTTP ${res.status}: ${(data?.errors ?? [JSON.stringify(data)]).join('; ')}`);
    return data;
  };
  const login = await call('POST', '/api/auth/login', { username: user, password });
  token = login.token;
  if (!token) throw new Error('Login did not return a token (is multi-factor sign-in required for this user? use a service user).');
  return { get: (p) => call('GET', p), post: (p, b) => call('POST', p, b ?? {}), put: (p, b) => call('PUT', p, b) };
}

const log = (m) => console.log(m);

/** The demo approver: user demo.approver with the APPROVER role, scoped to the demo company and plant. Created or its password reset, then signed in. */
export async function ensureApprover(api, base, password) {
  const users = (await api.get('/api/iam/users')) ?? [];
  const have = users.find((u) => u.username === 'demo.approver');
  const scopes = { COMPANY_CODE: [DEMO.company], PLANT: [DEMO.plant] };
  if (!have) await api.post('/api/iam/users', { username: 'demo.approver', displayName: 'Demo approver (fictional)', email: 'demo.approver@demo-consulting.example', password, roles: ['APPROVER'], scopes });
  else {
    await api.put(`/api/iam/users/${have.id}`, { displayName: have.displayName, email: have.email, active: true, roles: ['APPROVER'], scopes });
    try { return await client(base, 'demo.approver', password); } catch { /* the password changed since the last load: set it again */ }
    await api.post(`/api/iam/users/${have.id}/password`, { password });
  }
  return client(base, 'demo.approver', password);
}

/** Creates a reference record (valuation class, work centre...) unless it exists. */
async function ref(api, module, kind, code, fields) {
  const have = await api.get(`/api/config/reference/${module}/${kind}`);
  if ((have ?? []).some((r) => (r.number ?? r.code) === code)) return;
  await api.post(`/api/config/reference/${module}/${kind}`, { code, active: true, fields });
}

/** Uploads a CSV through the data-migration API, requires a clean check, commits, and reports the batch. Re-runs are safe (rows already imported are skipped). */
async function importCsv(api, importer, rows, label) {
  const cols = Object.keys(rows[0]);
  const esc = (v) => { const s = String(v ?? ''); return /[",\n;]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s; };
  const csv = [cols.join(','), ...rows.map((r) => cols.map((c) => esc(r[c])).join(','))].join('\n');
  const staged = await api.post('/api/migration/batches', { importer, csv, fileName: `demo-${importer.toLowerCase()}.csv`, label: `DEMO ${label}`, onExisting: 'SKIP' });
  const b = staged.batch;
  if (b.invalid > 0) throw new Error(`${importer}: ${b.invalid} invalid row(s): ` + (staged.problems ?? []).slice(0, 5).map((p) => `row ${p.row}: ${(p.errors ?? []).join(', ')}`).join(' | '));
  if (b.valid === 0) { await api.post(`/api/migration/batches/${b.id}/discard`); log(`  ${importer}: already loaded (${b.duplicate} rows skipped)`); return b; }
  const done = await api.post(`/api/migration/batches/${b.id}/commit`, { mode: 'ALL', chunkSize: 0 });
  log(`  ${importer}: ${done.committed} row(s) committed (batch ${done.id})`);
  return done;
}

async function legacyRef(api, batch, row = 0) { return (await api.get(`/api/migration/batches/${batch.id}/rows?limit=500`))[row]?.ref; }

export async function load(api, approverApi) {
  const { company, plant, sloc, currency } = DEMO;
  log('1. Reference data');
  await ref(api, 'mm', 'VALUATION_CLASS', 'RM', { name: 'Raw material (demo)' });
  await ref(api, 'mm', 'VALUATION_CLASS', 'FG', { name: 'Finished goods (demo)' });

  log('2. Organisation, finance setup and chart of accounts (migration importers)');
  await importCsv(api, 'ORG_UNIT', [
    { type: 'COMPANY_CODE', code: company, name: 'Demo Consulting Pvt Ltd (fictional)', parent: '', country: 'IN', currency },
    { type: 'PLANT', code: plant, name: 'Demo Consulting Kolkata Office (fictional)', parent: company, country: 'IN', currency: '' },
    { type: 'STORAGE_LOCATION', code: sloc, name: 'Main store (demo)', parent: plant, country: '', currency: '' },
    { type: 'COST_CENTRE', code: 'DMPRJ', name: 'Project delivery (demo)', parent: company, country: '', currency: '' },
    { type: 'COST_CENTRE', code: 'DMSAL', name: 'Sales and pre-sales (demo)', parent: company, country: '', currency: '' },
    { type: 'COST_CENTRE', code: 'DMADM', name: 'Administration (demo)', parent: company, country: '', currency: '' },
    { type: 'PROFIT_CENTRE', code: 'DMPC1', name: 'Consulting services (demo)', parent: company, country: '', currency: '' },
  ], 'organisation');
  await importCsv(api, 'FI_COMPANY', [{ companyCode: company, groupCurrency: currency, fyStartMonth: 4, firstFiscalYear: 2026, copyChartFrom: '', retainedEarningsAccount: '' }], 'finance setup');
  await importCsv(api, 'GL_ACCOUNT', [{ code: '329900', name: 'Data migration clearing (demo)', indAsLine: 'OTHER_EQUITY', gaapLine: 'G_APIC', reconType: '', companyCode: company }], 'chart of accounts');

  log('3. Business partners and materials');
  await importCsv(api, 'BUSINESS_PARTNER', [
    { legacyId: 'DEMO-C1', kind: 'ORGANISATION', name: 'Fictional Steel Industries Ltd (demo)', roles: 'CUSTOMER', country: 'IN', city: 'Durgapur', email: 'it@fictional-steel.example' },
    { legacyId: 'DEMO-C2', kind: 'ORGANISATION', name: 'Imaginary Healthcare Group (demo)', roles: 'CUSTOMER', country: 'IN', city: 'Kolkata', email: 'cio@imaginary-health.example' },
    { legacyId: 'DEMO-V1', kind: 'ORGANISATION', name: 'Made-Up Laptops and Devices (demo)', roles: 'VENDOR', country: 'IN', city: 'Bengaluru', email: 'sales@madeup-devices.example' },
    { legacyId: 'DEMO-V2', kind: 'ORGANISATION', name: 'Pretend Cloud Licences (demo)', roles: 'VENDOR', country: 'IN', city: 'Hyderabad', email: 'sales@pretend-cloud.example' },
  ], 'partners');
  await importCsv(api, 'MATERIAL', [
    { legacyId: 'DEMO-M1', description: 'Consultant laptop (demo)', materialType: 'TRADED', baseUom: 'EA' },
    { legacyId: 'DEMO-M2', description: 'Cloud sandbox licence, annual (demo)', materialType: 'TRADED', baseUom: 'EA' },
  ], 'materials');
  await importCsv(api, 'MATERIAL_PLANT', [
    { material: 'DEMO-M1', companyCode: company, plant, valuationClass: 'RM' },
    { material: 'DEMO-M2', companyCode: company, plant, valuationClass: 'RM' },
  ], 'valuation setup');

  log('4. Opening balances, open items, employees');
  await importCsv(api, 'OPENING_BALANCE', [
    { companyCode: company, postingDate: DEMO.fyStart, account: '160200', debit: '2500000.00', credit: '', memo: 'Opening bank balance (demo)' },
    { companyCode: company, postingDate: DEMO.fyStart, account: '329900', debit: '236000.00', credit: '', memo: 'Clearing of the open items below' },
    { companyCode: company, postingDate: DEMO.fyStart, account: '310100', debit: '', credit: '2736000.00', memo: 'Share capital (demo)' },
  ], 'opening balances');
  await importCsv(api, 'OPEN_ITEM', [
    { companyCode: company, kind: 'AR', partner: 'DEMO-C1', documentNo: 'OLD-INV-001', postingDate: DEMO.fyStart, amount: '236000.00', reconAccount: '150100', offsetAccount: '329900', currency: '', memo: 'Opening open invoice (demo)' },
  ], 'open items');
  const emp = (id, name, cc, pos, join, mgr, type = 'PERMANENT', end = '', grade = '') => ({ grade, legacyId: id, name, companyCode: company, costCentre: cc, position: pos, employmentType: type, joiningDate: join, department: cc === 'DMPRJ' ? 'Delivery' : cc === 'DMSAL' ? 'Sales' : 'Management', manager: mgr, email: `${name.split(' ')[0].toLowerCase()}@demo-consulting.example`, workCountry: 'IN', contractEnd: end });
  await importCsv(api, 'EMPLOYEE', [
    emp('DEMO-E1', 'Asha Verma (demo)', 'DMADM', 'Managing director', '2019-04-01', ''),
    emp('DEMO-E2', 'Ravi Menon (demo)', 'DMPRJ', 'Delivery head', '2020-06-14', 'DEMO-E1'),
    emp('DEMO-E3', 'Meera Iyer (demo)', 'DMPRJ', 'Senior SAP consultant', '2022-01-09', 'DEMO-E2', 'PERMANENT', '', 'DEMO-G2'),
    emp('DEMO-E4', 'Kabir Shah (demo)', 'DMPRJ', 'Technical consultant', '2023-08-22', 'DEMO-E2'),
    emp('DEMO-E5', 'Leela Das (demo)', 'DMSAL', 'Sales manager', '2021-10-01', 'DEMO-E1'),
    emp('DEMO-E6', 'Imran Qureshi (demo)', 'DMPRJ', 'Contract developer', '2026-02-01', 'DEMO-E2', 'CONTRACT', '2027-01-31'),
  ], 'employees');
  return documents(api, approverApi);
}

const q = (o) => new URLSearchParams(o).toString();
const money = (major) => Math.round(major * 100);

/** Business documents of the manufacturing story. Skipped once the marker purchase order exists, so a second `load` does not duplicate them. */
async function documents(api, approverApi) {
  const { company, plant, sloc, currency, note } = DEMO;
  const numberOf = async (list, name) => { const r = (await api.get(list)).find((x) => (x.name ?? x.description ?? '').startsWith(name)); if (!r) throw new Error(`${name} not found; run the load from the start`); return r.number; };
  const vendor1 = await numberOf(`/api/masterdata/business-partners?${q({ q: 'Made-Up Laptops', limit: 5 })}`, 'Made-Up Laptops');
  const vendor2 = await numberOf(`/api/masterdata/business-partners?${q({ q: 'Pretend Cloud', limit: 5 })}`, 'Pretend Cloud');
  const cust1 = await numberOf(`/api/masterdata/business-partners?${q({ q: 'Fictional Steel', limit: 5 })}`, 'Fictional Steel');
  const cust2 = await numberOf(`/api/masterdata/business-partners?${q({ q: 'Imaginary Healthcare', limit: 5 })}`, 'Imaginary Healthcare');
  const m1 = await numberOf(`/api/masterdata/materials?${q({ q: 'Consultant laptop', limit: 5 })}`, 'Consultant laptop');
  const m2 = await numberOf(`/api/masterdata/materials?${q({ q: 'Cloud sandbox', limit: 5 })}`, 'Cloud sandbox');
  const docs = (m) => ({
    create: (kind, header, lines) => api.post(`/api/${m}/docs/${kind}`, { header, lines: lines ?? [] }),
    act: (kind, number, action, params) => api.post(`/api/${m}/docs/${kind}/${encodeURIComponent(number)}/actions/${action}`, { params: params ?? {} }),
    list: (kind) => api.get(`/api/${m}/docs/${kind}`),
  });
  const mm = docs('mm');
  /** A release that is held by an approval chain is decided by the second person (maker-checker): the demo approver. */
  const approve = async () => {
    for (const r of (await approverApi.get('/api/workflow/inbox')) ?? []) await approverApi.post(`/api/workflow/requests/${encodeURIComponent(r.number)}/approve`, { comment: 'DEMO approval' });
  };
  const marker = (await mm.list('PO')).filter((d) => d.data?.note === note);
  if (marker.length) { log('5. Business documents: already loaded (marker purchase order exists)'); return {}; }

  log('5. Procurement: laptops and a cloud licence (order, receipt, vendor invoice)');
  const poHeader = (vendor, date) => ({ companyCode: company, plant, vendor, docDate: date, currency, note });
  const po1 = await mm.create('PO', poHeader(vendor1, '2026-10-05'), [{ material: m1, qty: 3, uom: 'EA', unitPrice: money(85000) }]);
  await mm.act('PO', po1.number, 'release'); await approve();
  const gr1 = await api.post('/api/mm/receipts/from-order', { po: po1.number, storageLocation: sloc });
  await mm.act('GR', gr1.number, 'post');
  const iv1 = await api.post('/api/mm/invoices/from-order', { po: po1.number, invoiceNumber: 'DEMO-VINV-1001', invoiceDate: '2026-10-20', taxAmount: money(45900) });
  await mm.act('IV', iv1.number, 'post'); await approve();
  const po2 = await mm.create('PO', poHeader(vendor2, '2026-10-08'), [{ material: m2, qty: 5, uom: 'EA', unitPrice: money(24000) }]);
  await mm.act('PO', po2.number, 'release'); await approve();
  log(`  orders ${po1.number}, ${po2.number}; receipt ${gr1.number}; invoice ${iv1.number}`);

  log('6. Sales pipeline (CRM)');
  const crm = docs('crm');
  const stages = ((await api.get('/api/config/reference/crm/PIPELINE_STAGE')) ?? []).map((x) => x.number ?? x.code);
  if (stages.length < 2) await ref(api, 'crm', 'PIPELINE_STAGE', 'DMQUAL', { name: 'Qualification (demo)', probability: 20 });
  const stage = ((await api.get('/api/config/reference/crm/PIPELINE_STAGE')) ?? []).map((x) => x.number ?? x.code)[0];
  const lead = await crm.create('LEAD', { name: 'Anil Kapoor (demo)', organisation: 'Hypothetical Logistics Ltd (demo)', email: 'anil@hypothetical-logistics.example', source: 'REFERRAL', estimatedValue: money(2400000), note }, null);
  await crm.act('LEAD', lead.number, 'qualify');
  const opp = await crm.create('OPPORTUNITY', { name: 'SAP S/4HANA rollout phase 1 (demo)', customer: cust2, lead: lead.number, stage, expectedClose: '2027-01-31', currency, estimatedValue: money(2400000), note }, null);
  await crm.act('LEAD', lead.number, 'convert', { opportunity: opp.number });
  const opp2 = await crm.create('OPPORTUNITY', { name: 'Support retainer renewal (demo)', customer: cust1, stage, expectedClose: '2026-12-31', currency, estimatedValue: money(600000), note }, null);
  await crm.act('OPPORTUNITY', opp2.number, 'win');
  log(`  lead ${lead.number} converted to opportunity ${opp.number}; ${opp2.number} won`);

  log('7. Projects, timesheets and milestone billing');
  await ref(api, 'co', 'CC_ASSIGNMENT', 'DMPRJ', { name: 'Project delivery (demo)', activityRatePerHour: money(2500), profitCentre: 'DMPC1' });
  const ps = docs('ps'), hcm = docs('hcm');
  const w = (wbs, name, parent, budget, start, finish) => ({ wbs, name, ...(parent ? { parent } : {}), ...(budget ? { budget } : {}), ...(start ? { start, finish } : {}) });
  const prj = await ps.create('PROJECT', { name: 'SAP S/4HANA finance migration for Fictional Steel (demo)', companyCode: company, startDate: '2026-09-01', endDate: '2027-03-31', currency, costCentre: 'DMPRJ', customer: cust1 },
    [w('1', 'Delivery'), w('1.1', 'Blueprint and design', '1', money(400000), '2026-09-01', '2026-11-30'), w('1.2', 'Build and test', '1', money(800000), '2026-11-01', '2027-03-31')]);
  await ps.act('PROJECT', prj.number, 'release');
  await ps.create('PSCOST', { project: prj.number, wbs: '1.1', companyCode: company, postingDate: '2026-11-10', amount: money(180000), currency, costElement: 'Subcontract (demo)' }, null);
  await ps.create('PSPROGRESS', { project: prj.number, asOf: '2026-11-30' }, [{ wbs: '1.1', percentBp: 10000 }, { wbs: '1.2', percentBp: 1500 }]);
  const plan = await ps.create('BILLPLAN', { project: prj.number, contractValue: money(1200000), advanceBp: 0, retentionBp: 0 }, [{ name: 'Blueprint signed off (demo)', percentBp: 3000, wbs: '1.1', dueDate: '2026-11-30' }, { name: 'Go-live (demo)', percentBp: 7000, dueDate: '2027-03-31' }]);
  await ps.act('BILLPLAN', plan.number, 'activate');
  await ps.act('BILLPLAN', plan.number, 'achieve', { line: 1, on: '2026-11-30', evidence: 'Blueprint sign-off DEMO-SO-1 (fictional)' });
  await ps.act('BILLPLAN', plan.number, 'invoice_stage', { line: 1, tax: money(64800) });
  const emps = (await hcm.list('EMPLOYEE')).filter((e) => (e.data?.name ?? '').includes('(demo)'));
  const meera = emps.find((e) => e.data.name.startsWith('Meera'));
  if (meera) {
    const ts = await hcm.create('TIMESHEET', { employee: meera.number, weekStart: '2026-11-23' }, ['2026-11-23', '2026-11-24', '2026-11-25', '2026-11-26', '2026-11-27'].map((d) => ({ date: d, hours: 8, activity: `${prj.number}/1.2` })));
    await hcm.act('TIMESHEET', ts.number, 'submit'); await hcm.act('TIMESHEET', ts.number, 'approve');
    await ref(api, 'co', 'COST_RATE', 'DEMO-G2', { name: 'Demo grade 2 (fictional rate, not a market rate)', grade: 'DEMO-G2', costPerHour: 80000, billPerHour: 160000, currency: 'INR', validFrom: '2026-04-01' });
    await ref(api, 'hcm', 'LEAVE_TYPE', 'DMANNUAL', { name: 'Annual leave (demo)', annualDays: 18 });
    const lr = await hcm.create('LEAVEREQUEST', { employee: meera.number, leaveType: 'DMANNUAL', fromDate: '2026-12-21', toDate: '2026-12-24', reason: 'Family visit (demo)' }, null);
    await hcm.act('LEAVEREQUEST', lr.number, 'submit');
    log(`  project ${prj.number}, billing plan ${plan.number} (first milestone invoiced); timesheet ${ts.number} approved; leave ${lr.number} submitted`);
  }
  return {};
}

/** What the demo set contains right now (counts from the live API) and whether the demo ledger balances. */
export async function status(api) {
  const { company } = DEMO;
  const count = async (path, pred = () => true) => { try { return ((await api.get(path)) ?? []).filter(pred).length; } catch { return 'n/a'; } };
  const demoName = (x) => String(x.name ?? x.data?.name ?? x.description ?? '').includes('(demo)') || String(x.number ?? '').startsWith('DEMO');
  const tb = await api.get(`/api/finance/trial-balance?company=${company}`).catch(() => null);
  const dr = tb ? tb.rows.reduce((a, r) => a + r.debit, 0) : null, cr = tb ? tb.rows.reduce((a, r) => a + r.credit, 0) : null;
  const out = {
    companyLoaded: !!tb,
    ledgerBalanced: tb ? dr === cr && dr > 0 : false,
    partners: await count('/api/masterdata/business-partners?limit=500', demoName),
    materials: await count('/api/masterdata/materials?limit=500', demoName),
    employees: await count('/api/hcm/docs/EMPLOYEE', demoName),
    purchaseOrders: await count('/api/mm/docs/PO', (d) => d.companyCode === company),
    goodsReceipts: await count('/api/mm/docs/GR', (d) => d.companyCode === company),
    vendorInvoices: await count('/api/mm/docs/IV', (d) => d.companyCode === company),
    opportunities: await count('/api/crm/docs/OPPORTUNITY'),
    projects: await count('/api/ps/docs/PROJECT', (d) => d.companyCode === company),
    timesheets: await count('/api/hcm/docs/TIMESHEET'),
    leaveRequests: await count('/api/hcm/docs/LEAVEREQUEST'),
  };
  return out;
}

if (import.meta.url === pathToFileURL(process.argv[1]).href) {
  const args = process.argv.slice(2);
  const cmd = args[0];
  const opt = (n, d) => { const i = args.indexOf(`--${n}`); return i >= 0 ? args[i + 1] : d; };
  const password = process.env.AV_ADMIN_PASSWORD;
  if (!['load', 'status'].includes(cmd) || !password) { console.error('Usage: AV_ADMIN_PASSWORD=... node demo-data.mjs load|status [--base URL] [--user NAME]'); process.exit(2); }
  const api = await client(opt('base', 'http://localhost:8080'), opt('user', 'admin'), password);
  if (cmd === 'status') console.log(JSON.stringify(await status(api), null, 2));
  if (cmd === 'load') {
    const approverPw = process.env.AV_DEMO_APPROVER_PASSWORD;
    if (!approverPw) { console.error('AV_DEMO_APPROVER_PASSWORD is required: the demo approver (user demo.approver, role APPROVER) decides the release of orders and invoices, because nobody approves their own request.'); process.exit(2); }
    const approverApi = await ensureApprover(api, opt('base', 'http://localhost:8080'), approverPw);
    await load(api, approverApi);
    log('Demo data loaded.');
  }
}
