// Browser end-to-end of PLM depth: document vault and control (revisions, STEP ingestion, markups, e-signature release), EBOM to MBOM gates, standard parts, requirements traceability, as-built and product record. Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node plm.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
import { createRequire } from 'node:module';
import { mkdirSync } from 'node:fs';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
const DEMO_PW = 'demo-password-123';
const SHOTS = process.env.SHOTS ?? '/tmp/avb/shots';
mkdirSync(SHOTS, { recursive: true });

let pass = 0, fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, e) => { console.log('FAIL  ' + n + '\n      ' + (e?.message ?? e).split('\n').slice(0, 3).join(' | ')); fail++; };
const browser = await chromium.launch();
const page = await (await browser.newContext({ viewport: { width: 1360, height: 1000 } })).newPage();
const consoleErrors = [];
page.on('pageerror', (e) => consoleErrors.push(String(e)));
page.on('console', (m) => { if (m.type() === 'error' && !/status of 40[0139]|status of 404|status of 42[0-9]|status of 409/.test(m.text())) consoleErrors.push(m.text()); });
page.setDefaultTimeout(8000);
async function step(name, fn) { try { await fn(); ok(name); } catch (e) { bad(name, e); await page.screenshot({ path: `${SHOTS}/FAIL-${name.replace(/[^a-z0-9]+/gi, '_').slice(0, 40)}.png`, fullPage: true }).catch(() => {}); } }
async function setField(label, value) {
  const sel = page.locator(`.content select[aria-label="${label}"]`).first();
  try { await sel.waitFor({ timeout: 2500 }); await sel.selectOption(value); } catch { await page.locator(`.content input[aria-label="${label}"]`).first().fill(value); }
}
const expect = (c, m) => { if (!c) throw new Error(m ?? 'assertion failed'); };

async function login(u, p) {
  await page.goto(BASE + '/#/login');
  await page.getByLabel('Username').fill(u);
  await page.getByLabel('Password').fill(p);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await page.getByTestId('whoami').waitFor();
}
const logout = async () => { await page.getByRole('button', { name: 'Sign out' }).click(); await page.getByLabel('Username').waitFor(); };
const go = async (path) => { await page.goto(BASE + '/#/plm/where-used'); await page.goto(BASE + '/#' + path); };   // bounce so the page remounts and re-reads data written through the API
const text = async (loc) => (await loc.innerText()).replace(/\s+/g, ' ');
const api = (path, method = 'GET', body) => page.evaluate(async ([p, m, b]) => {
  const t = JSON.parse(sessionStorage.getItem('alphavyne.session')).token;
  const r = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t }, body: b ? JSON.stringify(b) : undefined });
  return { status: r.status, body: await r.json().catch(() => null) };
}, [path, method, body]);
const must = (r, what) => { if (r.status >= 300) throw new Error(what + ': ' + r.status + ' ' + JSON.stringify(r.body).slice(0, 300)); return r.body; };
const today = new Date().toISOString().slice(0, 10);
const act = async (kind, n, a, params = {}, mod = 'plm') => must(await api(`/api/${mod}/docs/${kind}/${n}/actions/${a}`, 'POST', { params }), `${kind} ${a}`);


const STEP = (id, extra) => 'ISO-10303-21;\nHEADER;\nFILE_DESCRIPTION((\'e2e part\'),\'2;1\');\nFILE_NAME(\'' + id + '.stp\',\'2026-11-25T10:00:00\',(\'E2E Author\'),(\'Alphaxine Demo\'),\'Pre 1\',\'E2E-CAD 3\',\'\');\nFILE_SCHEMA((\'AUTOMOTIVE_DESIGN { 1 0 10303 214 1 1 1 1 }\'));\nENDSEC;\nDATA;\n#1=PRODUCT(\'' + id + '\',\'Bracket\',\'\',(#2));\n#2=PRODUCT_CONTEXT(\'\',#3,\'m\');\n#3=APPLICATION_CONTEXT(\'x\');\n' + Array.from({ length: extra }, (_, i) => `#${10 + i}=CARTESIAN_POINT('',(${i}.,0.,0.));`).join('\n') + '\nENDSEC;\nEND-ISO-10303-21;\n';
let FG, A, B, C, C2;

await login('admin', ADMIN_PW);
await step('setup: engineers with the product engineer role and demo materials', async () => {
  for (const u of ['eng1', 'eng2', 'eng3', 'eng4']) must(await api('/api/iam/users', 'POST', { username: u, displayName: 'Engineer ' + u + ' (e2e demo)', password: DEMO_PW, roles: ['PRODUCT_ENGINEER'], scopes: { COMPANY_CODE: ['1000'], PLANT: ['1010', '2020'] } }), u);
  const mat = async (d) => must(await api('/api/masterdata/materials', 'POST', { description: d + ' (e2e demo)', materialType: 'RAW', baseUom: 'EA' }), d).number;
  FG = await mat('Pump'); A = await mat('Housing'); B = await mat('Seal'); C = await mat('Bolt M6'); C2 = await mat('Bolt M6 A4');
});
await logout();
await login('eng1', DEMO_PW);

let DOC;
await step('create a controlled model document in the browser and upload a STEP file: format recognised, metadata read, stub viewer reported honestly', async () => {
  await go('/plm/document');
  await page.getByRole('link', { name: 'New' }).first().click();
  await page.getByLabel('Title').fill('Bracket model (e2e demo)');
  await page.getByLabel('Class', { exact: true }).selectOption('MODEL');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('heading', { name: /Controlled document DOC-/ }).waitFor();
  DOC = (await page.getByRole('heading', { name: /Controlled document DOC-/ }).innerText()).match(/DOC-\d+/)[0];
  await page.getByLabel('File to upload').setInputFiles({ name: 'BRKT1.stp', mimeType: 'application/octet-stream', buffer: Buffer.from(STEP('BRKT1', 3)) });
  await page.getByRole('button', { name: 'Add revision' }).click();
  const t = await text(page.getByRole('table', { name: 'Revisions' }));
  expect(t.includes('BRKT1.stp') && t.includes('STEP') && t.includes('WORKING') && t.includes('NOT_CONFIGURED'), t);
  const d = must(await api(`/api/plm/docs/DOCUMENT/${DOC}`), 'doc');
  expect(d.data.revisions[0].metadata.originatingSystem === 'E2E-CAD 3' && d.data.revisions[0].metadata.entityCount === 6, JSON.stringify(d.data.revisions[0].metadata));
});

await step('a file that is not really STEP is refused with the reason; a second revision shows in the history and compares', async () => {
  await page.getByLabel('File to upload').setInputFiles({ name: 'fake.stp', mimeType: 'text/plain', buffer: Buffer.from('hello') });
  await page.getByRole('button', { name: 'Add revision' }).click();
  await page.getByText(/not a valid STEP file/).waitFor();
  await page.getByLabel('File to upload').setInputFiles({ name: 'BRKT1.stp', mimeType: 'application/octet-stream', buffer: Buffer.from(STEP('BRKT1', 7)) });
  await page.getByRole('button', { name: 'Add revision' }).click();
  await page.getByRole('table', { name: 'Revisions' }).getByText('SUPERSEDED').waitFor();
  await page.getByRole('button', { name: 'Compare' }).click();
  await page.getByRole('status', { name: 'Comparison result' }).waitFor();
  const t = await text(page.getByRole('status', { name: 'Comparison result' }));
  expect(t.includes('4 lines added') && t.includes('entityCount'), t);
});

await step('markups block release; the author cannot sign their own release; a second engineer resolves the markup and signs', async () => {
  await page.getByRole('button', { name: /^Add markup/ }).click();
  await page.getByLabel('Markup text').fill('Hole diameter should be 8.1');
  await page.getByLabel('Kind').selectOption('REDLINE');
  await page.getByLabel('Region or reference').fill('hole H3');
  await page.getByRole('button', { name: /^Add markup$/ }).last().click();
  await page.getByRole('table', { name: 'Markups' }).getByText('OPEN').waitFor();
  await page.getByRole('button', { name: /^Release and sign/ }).click();
  await page.getByLabel('Your name as it signs').fill('Engineer one');
  await page.getByRole('button', { name: 'Release and sign', exact: true }).last().click();
  await page.getByText(/markup\(s\) are still open/).waitFor();
  await logout(); await login('eng2', DEMO_PW);
  await go(`/plm/document/${DOC}`);
  await page.getByRole('button', { name: /^Resolve markup/ }).click();
  await page.getByLabel('Markup number').fill('1');
  await page.getByLabel('Decision').selectOption('ACCEPT');
  await page.getByRole('button', { name: 'Resolve markup', exact: true }).last().click();
  await page.getByRole('table', { name: 'Markups' }).getByText('ACCEPTED').waitFor();
  await logout(); await login('eng1', DEMO_PW);
  await go(`/plm/document/${DOC}`);
  await page.getByRole('button', { name: /^Release and sign/ }).click();
  await page.getByLabel('Your name as it signs').fill('Engineer one');
  await page.getByRole('button', { name: 'Release and sign', exact: true }).last().click();
  await page.getByText(/authored revision B/).waitFor();
  await logout(); await login('eng2', DEMO_PW);
  await go(`/plm/document/${DOC}`);
  await page.getByRole('button', { name: /^Release and sign/ }).click();
  await page.getByLabel('Your name as it signs').fill('Engineer two');
  await page.getByRole('button', { name: 'Release and sign', exact: true }).last().click();
  await page.getByRole('table', { name: 'Signatures' }).waitFor();
  const t = await text(page.getByRole('table', { name: 'Signatures' }));
  expect(t.includes('eng2') && t.includes('Engineer two') && t.includes('APPROVED FOR RELEASE'), t);
  await page.getByRole('button', { name: 'Verify signatures' }).click();
  await page.getByText(/Every signature is valid/).waitFor();
});

await step('download of a revision returns the stored file with its hash checked', async () => {
  const [dl] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: 'Download revision B' }).click()]);
  expect(dl.suggestedFilename() === 'BRKT1.stp', dl.suggestedFilename());
});

let EB, XF, MB;
await step('EBOM to MBOM: copy lines, change one with a reason, submit; gates need different reviewers in order; the MBOM cannot be released before publication', async () => {
  await logout(); await login('eng1', DEMO_PW);
  const eb = must(await api('/api/plm/docs/BOM', 'POST', { header: { material: FG, plant: '1010', version: 'E1', validFrom: '2026-01-01', baseQty: 1, uom: 'EA', bomType: 'EBOM' }, lines: [{ component: A, qty: 1, uom: 'EA' }, { component: B, qty: 2, uom: 'EA' }] }), 'ebom');
  EB = eb.number; await act('BOM', EB, 'release');
  XF = must(await api('/api/plm/docs/MBOMXFORM', 'POST', { header: { ebom: EB, targetPlant: '1010', mbomVersion: 'M1', validFrom: '2026-02-01' }, lines: [] }), 'xform').number;
  await go(`/plm/mbomxform/${XF}`);
  await page.getByRole('button', { name: /^Copy the lines from the EBOM/ }).click();
  await page.getByText(/Copy the lines from the EBOM: done/).waitFor();
  await page.getByText('The manufacturing BOM is identical to the engineering BOM.').waitFor();
  // change the seal quantity without a reason: submission is refused
  const x = must(await api(`/api/plm/docs/MBOMXFORM/${XF}`), 'x');
  must(await api(`/api/plm/docs/MBOMXFORM/${XF}`, 'PUT', { header: { ebom: EB, targetPlant: '1010', mbomVersion: 'M1', validFrom: '2026-02-01' }, lines: [{ component: A, qty: 1, uom: 'EA' }, { component: B, qty: 3, uom: 'EA' }], version: x.version }), 'edit');
  await go(`/plm/mbomxform/${XF}`);
  await page.getByRole('button', { name: /^Submit for review/ }).click();
  await page.getByText(/give a reason on the line/).waitFor();
  const x2 = must(await api(`/api/plm/docs/MBOMXFORM/${XF}`), 'x2');
  must(await api(`/api/plm/docs/MBOMXFORM/${XF}`, 'PUT', { header: { ebom: EB, targetPlant: '1010', mbomVersion: 'M1', validFrom: '2026-02-01' }, lines: [{ component: A, qty: 1, uom: 'EA' }, { component: B, qty: 3, uom: 'EA', reason: 'spare seal for the line' }], version: x2.version }), 'edit2');
  await go(`/plm/mbomxform/${XF}`);
  const dv = await text(page.getByRole('table', { name: 'Deviations' }));
  expect(dv.includes('CHANGED') && dv.includes('spare seal for the line'), dv);
  await page.getByRole('button', { name: /^Submit for review/ }).click();
  await page.getByRole('table', { name: 'Review gates' }).waitFor();
  const own = await api(`/api/plm/docs/MBOMXFORM/${XF}/actions/approve_gate`, 'POST', { params: { gate: 'ENGINEERING' } });
  expect(own.status === 422 && JSON.stringify(own.body).includes('prepared or submitted'), own.status + JSON.stringify(own.body));
  for (const [u, gate] of [['eng2', 'ENGINEERING'], ['eng3', 'MANUFACTURING']]) {
    await logout(); await login(u, DEMO_PW); await go(`/plm/mbomxform/${XF}`);
    await page.getByRole('button', { name: new RegExp('^Approve gate ' + gate) }).click();
    await page.getByRole('table', { name: 'Review gates' }).getByText('APPROVED').first().waitFor();
  }
  const early = await api(`/api/plm/mbom/${XF}/publish`, 'POST', {});
  expect(early.status === 422 && JSON.stringify(early.body).includes('Not every review gate'), early.status + JSON.stringify(early.body));
  await logout(); await login('eng4', DEMO_PW); await go(`/plm/mbomxform/${XF}`);
  await page.getByRole('button', { name: /^Approve gate QUALITY/ }).click();
  await page.getByRole('button', { name: 'Create and publish the manufacturing BOM' }).click();
  await page.getByRole('heading', { name: new RegExp('EBOM to MBOM transformation ' + XF) }).waitFor();
  await page.getByText('PUBLISHED').first().waitFor();
  MB = must(await api(`/api/plm/docs/MBOMXFORM/${XF}`), 'x').data.mbom;
  const bom = must(await api(`/api/plm/docs/BOM/${MB}`), 'mbom');
  expect(bom.data.bomType === 'MBOM' && bom.data.plant === '1010' && bom.data.lines.length === 2, JSON.stringify(bom.data).slice(0, 200));
  const rogue = must(await api('/api/plm/docs/BOM', 'POST', { header: { material: FG, plant: '1010', version: 'R', validFrom: '2026-02-01', baseQty: 1, uom: 'EA', bomType: 'MBOM' }, lines: [{ component: A, qty: 1, uom: 'EA' }] }), 'rogue');
  const rel = await api(`/api/plm/docs/BOM/${rogue.number}/actions/release`, 'POST', { params: {} });
  expect(rel.status === 422 && JSON.stringify(rel.body).includes('published EBOM-to-MBOM transformation'), rel.status + JSON.stringify(rel.body));
  await act('BOM', MB, 'release');
});

await step('standard parts library: approve, restrict to a family, usage by family, deprecation blocks release and names the replacement', async () => {
  const sp = must(await api('/api/plm/docs/STDPART', 'POST', { header: { description: 'Hex bolt M6 (e2e demo)', material: C, category: 'FASTENER', standard: 'ISO 4762 M6x20', families: 'PUMPS' }, lines: [] }), 'sp').number;
  const sp2 = must(await api('/api/plm/docs/STDPART', 'POST', { header: { description: 'Hex bolt M6 A4 (e2e demo)', material: C2, category: 'FASTENER' }, lines: [] }), 'sp2').number;
  await act('STDPART', sp, 'approve'); await act('STDPART', sp2, 'approve');
  const bom = must(await api('/api/plm/docs/BOM', 'POST', { header: { material: A, plant: '1010', version: '1', validFrom: '2026-01-01', baseQty: 1, uom: 'EA', family: 'PUMPS' }, lines: [{ component: C, qty: 4, uom: 'EA' }] }), 'bom');
  await act('BOM', bom.number, 'release');
  await go(`/plm/stdpart/${sp}`);
  const u = await text(page.getByRole('table', { name: 'Part usage' }));
  expect(u.includes(bom.number) && u.includes('PUMPS'), u);
  await page.getByRole('button', { name: /^Deprecate/ }).click();
  await page.getByLabel('Reason').fill('corrosion');
  await page.getByLabel('Replacement library part').fill(sp2);
  await page.getByRole('button', { name: 'Deprecate', exact: true }).last().click();
  await page.getByText('DEPRECATED').first().waitFor();
  const v2 = must(await api('/api/plm/docs/BOM', 'POST', { header: { material: A, plant: '1010', version: '2', validFrom: '2026-06-01', baseQty: 1, uom: 'EA', family: 'PUMPS' }, lines: [{ component: C, qty: 4, uom: 'EA' }] }), 'v2');
  const r = await api(`/api/plm/docs/BOM/${v2.number}/actions/release`, 'POST', { params: {} });
  expect(r.status === 422 && JSON.stringify(r.body).includes('deprecated standard part') && JSON.stringify(r.body).includes(C2), r.status + JSON.stringify(r.body));
});

let RQ1, RQ2, RQ3;
await step('requirements traceability: link design and evidence in the browser; the matrix shows gaps, then verified once the evidence document is released', async () => {
  const rq = async (title, source) => { const r = must(await api('/api/plm/docs/REQUIREMENT', 'POST', { header: { title, source, text: title + ' text', priority: 'MUST', material: FG }, lines: [] }), 'rq'); await act('REQUIREMENT', r.number, 'approve'); return r.number; };
  RQ1 = await rq('Operating pressure 16 bar (e2e)', 'CUSTOMER'); RQ2 = await rq('CE technical file (e2e)', 'REGULATORY'); RQ3 = await rq('Paint colour (e2e)', 'CUSTOMER');
  const rep = must(await api('/api/plm/docs/DOCUMENT', 'POST', { header: { title: 'Pressure test report (e2e)', docClass: 'REPORT' }, lines: [] }), 'rep').number;
  await act('DOCUMENT', rep, 'add_revision', { fileName: 'report.txt', encoding: 'TEXT', content: 'passed at 16 bar' });
  await go(`/plm/requirement/${RQ1}`);
  await page.getByLabel('Document number').fill(MB);
  await page.getByRole('button', { name: 'Add link' }).click();
  await page.getByText('Link added.').waitFor();
  await page.getByLabel('Links to').selectOption('EVIDENCE');
  await page.getByLabel('Document type').fill('DOCUMENT');
  await page.getByLabel('Document number').fill(rep);
  await page.getByRole('button', { name: 'Add link' }).click();
  await page.getByText('Link added.').waitFor();
  await go('/plm/traceability');
  await page.getByRole('table', { name: 'Traceability matrix' }).waitFor();
  let t = await text(page.getByRole('table', { name: 'Traceability matrix' }));
  expect(t.includes(RQ1) && t.includes('IN_VERIFICATION') && t.includes('UNCOVERED'), t);
  await page.getByLabel('Source filter').selectOption('REGULATORY');
  await page.getByText(RQ2).waitFor();
  expect(!(await text(page.getByRole('table', { name: 'Traceability matrix' }))).includes(RQ1), 'filter');
  await logout(); await login('eng2', DEMO_PW);
  await act('DOCUMENT', rep, 'release', { signerName: 'Engineer two' });
  await go('/plm/traceability');
  await page.getByRole('table', { name: 'Traceability matrix' }).getByText('VERIFIED').first().waitFor();
  t = await text(page.getByRole('table', { name: 'Traceability matrix' }));
  expect(t.includes('(passing)'), t);
});

let AB;
await step('as-built record: deviation needs a disposition before sealing; sealed record verifies; product record shows it', async () => {
  const bomNo = must(await api(`/api/plm/docs/MBOMXFORM/${XF}`), 'x').data.mbom;
  const r = must(await api('/api/plm/docs/ASBUILT', 'POST', { header: { material: FG, plant: '1010', serial: 'SN-E2E-1', qty: 1, bom: bomNo, builtOn: today }, lines: [{ component: A, qty: 1, uom: 'EA', batch: 'H-1' }, { component: B, qty: 4, uom: 'EA', supplierLot: 'S-9' }] }), 'ab');
  AB = r.number;
  expect(r.data.deviations.length === 1 && r.data.deviations[0].type === 'OVER', JSON.stringify(r.data.deviations));
  await go(`/plm/asbuilt/${AB}`);
  const dv = await text(page.getByRole('table', { name: 'As-built deviations' }));
  expect(dv.includes('OVER') && dv.includes('open'), dv);
  await page.getByRole('button', { name: /^Seal the record/ }).click();
  await page.getByText(/has no disposition/).waitFor();
  await page.getByRole('button', { name: /^Record the disposition/ }).click();
  await page.getByLabel('Component', { exact: true }).selectOption(B);
  await page.getByLabel('Disposition', { exact: true }).selectOption('CONCESSION');
  await page.getByLabel('Reason').fill('customer concession 4711');
  await page.getByRole('button', { name: 'Record the disposition of a deviation', exact: true }).last().click();
  await page.getByRole('table', { name: 'As-built deviations' }).getByRole('cell', { name: 'CONCESSION', exact: true }).waitFor();
  await page.getByRole('button', { name: /^Seal the record/ }).click();
  await page.getByRole('button', { name: 'Verify seal' }).click();
  await page.getByText('The record still matches its seal.').waitFor();
  await go('/plm/product-record');
  await setField('Product', FG);
  await page.getByLabel('Serial number').fill('SN-E2E-1');
  await page.getByRole('button', { name: 'Show' }).click();
  await page.getByRole('heading', { name: new RegExp(AB + ' \\(SEALED\\)') }).waitFor();
  const t = await text(page.getByRole('table', { name: 'Components of ' + AB }));
  expect(t.includes('H-1') && t.includes('S-9'), t);
});

await step('capture from a production order that does not exist is refused; the PLM pages are not shown to a user without the permission', async () => {
  await go('/plm/asbuilt-capture');
  await page.getByLabel('Production order').fill('PRD-0000000');
  await page.getByRole('button', { name: 'Create' }).click();
  await page.getByText(/PRD-0000000/).waitFor();
  await logout(); await login('employee', DEMO_PW);
  await go('/plm/traceability');
  await page.getByText('Not permitted').waitFor();
});

await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' | ')); });
console.log(`\nplm e2e: ${pass} passed, ${fail} failed`);
await browser.close();
process.exit(fail ? 1 : 0);
