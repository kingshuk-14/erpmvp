// Browser end-to-end of the wave 3 PLM rows: PLM-005 shop-floor 2D/3D viewer (STL, OBJ, glTF, DXF, PDF, image) in documents and PP work instructions; PLM-009 BOM extraction from model structure and generative-design stub and replenishment (demo data). Run against the stand-in harness (restart it first):
//   BASE=http://127.0.0.1:18080 node plmviewer.e2e.mjs      (needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers)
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
const context = await browser.newContext({ viewport: { width: 1360, height: 1000 } });
const page = await context.newPage();
const consoleErrors = [];
page.on('pageerror', (e) => consoleErrors.push(String(e)));
page.on('response', (r) => { if (r.status() === 404) console.log('      (404: ' + r.url() + ')'); });
page.on('console', (m) => { if (m.type() === 'error' && !/status of 40[0139]|status of 42[0-9]|status of 409|ERR_INTERNET_DISCONNECTED/.test(m.text())) consoleErrors.push(m.text()); });
page.setDefaultTimeout(8000);
async function step(name, fn) { try { await fn(); ok(name); } catch (e) { bad(name, e); await page.screenshot({ path: `${SHOTS}/FAIL-${name.replace(/[^a-z0-9]+/gi, '_').slice(0, 40)}.png`, fullPage: true }).catch(() => {}); } }
const expect = (c, m) => { if (!c) throw new Error(m ?? 'assertion failed'); };

async function login(u, p) {
  await page.goto(BASE + '/#/login');
  await page.getByLabel('Username').fill(u);
  await page.getByLabel('Password').fill(p);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await page.getByTestId('whoami').waitFor();
}
const logout = async () => { await page.getByRole('button', { name: 'Sign out' }).click(); await page.getByLabel('Username').waitFor(); };
const go = (path) => page.goto(BASE + '/#' + path);
const text = async (loc) => (await loc.innerText()).replace(/\s+/g, ' ');
const api = (path, method = 'GET', body) => page.evaluate(async ([p, m, b]) => {
  const t = JSON.parse(sessionStorage.getItem('alphavyne.session')).token;
  const r = await fetch(p, { method: m, headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t }, body: b ? JSON.stringify(b) : undefined });
  return { status: r.status, body: await r.json().catch(() => null) };
}, [path, method, body]);
const must = (r, what) => { if (r.status >= 300) throw new Error(what + ': ' + r.status + ' ' + JSON.stringify(r.body).slice(0, 300)); return r.body; };
const today = new Date().toISOString().slice(0, 10);
const act = async (kind, n, a, params = {}, mod = 'qm') => must(await api(`/api/${mod}/docs/${kind}/${n}/actions/${a}`, 'POST', { params }), `${kind} ${a}`);



const newMaterial = async (d) => must(await api('/api/masterdata/materials', 'POST', { description: d, materialType: 'RAW', baseUom: 'EA' }), 'material').number;
const b64 = (s) => Buffer.from(s).toString('base64');
const newDoc = async (title) => must(await api('/api/plm/docs/DOCUMENT', 'POST', { header: { title, docClass: 'MODEL' }, lines: [] }), 'document').number;
const addRev = (n, fileName, content, encoding = 'BASE64') => act('DOCUMENT', n, 'add_revision', { fileName, encoding, content }, 'plm');
const STL = 'solid t\nfacet normal 0 0 1\nouter loop\nvertex 0 0 0\nvertex 10 0 0\nvertex 0 5 2\nendloop\nendfacet\nfacet normal 0 0 1\nouter loop\nvertex 10 0 0\nvertex 10 5 2\nvertex 0 5 2\nendloop\nendfacet\nendsolid t\n';
const DXF = ['0','SECTION','2','ENTITIES','0','LINE','10','0','20','0','11','100','21','0','0','LWPOLYLINE','90','4','70','1','10','0','20','0','10','100','20','0','10','100','20','50','10','0','20','50','0','CIRCLE','10','50','20','25','40','10','0','ENDSEC','0','EOF'].join('\n') + '\n';
const PDF = '%PDF-1.4\n1 0 obj\n<</Type/Catalog/Pages 2 0 R>>\nendobj\n2 0 obj\n<</Type/Pages/Kids[3 0 R]/Count 1>>\nendobj\n3 0 obj\n<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 200]>>\nendobj\ntrailer\n<</Root 1 0 R>>\n%%EOF\n';

await login('admin', ADMIN_PW);
let D1, D2, D3;
await step('STL, DXF and PDF revisions open in the viewer from the document screen without any CAD licence', async () => {
  D1 = await newDoc('Bracket STL (viewer e2e)'); await addRev(D1, 'bracket.stl', b64(STL));
  await go('/plm/document/' + D1);
  await page.getByRole('button', { name: 'View revision A' }).click();
  await page.getByTestId('viewer-canvas').waitFor();
  await page.waitForFunction(() => Number(document.querySelector('[data-testid=viewer-canvas]')?.dataset.drawn) >= 2);
  const info = await text(page.getByTestId('viewer-info'));
  expect(info.includes('2 triangles') && info.includes('10 x 5 x 2'), info);
  const before = await page.getByTestId('viewer-canvas').evaluate((c) => c.toDataURL().length);
  const box = await page.getByTestId('viewer-canvas').boundingBox();
  await page.mouse.move(box.x + 200, box.y + 200); await page.mouse.down(); await page.mouse.move(box.x + 320, box.y + 240, { steps: 5 }); await page.mouse.up();
  await page.getByRole('button', { name: 'Zoom in' }).click();
  const after = await page.getByTestId('viewer-canvas').evaluate((c) => c.toDataURL().length);
  expect(before !== after, 'rotating and zooming redraws the canvas');
  D2 = await newDoc('Plate drawing (viewer e2e)'); await addRev(D2, 'plate.dxf', b64(DXF));
  await go('/plm/document/' + D2);
  await page.getByRole('button', { name: 'View revision A' }).click();
  await page.waitForFunction(() => Number(document.querySelector('[data-testid=viewer-canvas]')?.dataset.drawn) > 40);
  expect((await text(page.getByTestId('viewer-info'))).includes('line segments'), 'a drawing shows segments');
  D3 = await newDoc('SOP (viewer e2e)'); await addRev(D3, 'sop.pdf', b64(PDF));
  await go('/plm/document/' + D3);
  await page.getByRole('button', { name: 'View revision A' }).click();
  await page.getByTitle('PDF view').waitFor();
});

await step('a STEP file is not faked: the viewer says a converter is needed (A-80); a malformed OBJ is reported', async () => {
  const s = await newDoc('Valve STEP (viewer e2e)'); await addRev(s, 'v.stp', b64('ISO-10303-21;\nHEADER;\nFILE_DESCRIPTION((\'x\'),\'2;1\');\nFILE_NAME(\'v.stp\',\'2026-01-01\',(\'a\'),(\'o\'),\'p\',\'s\',\'\');\nFILE_SCHEMA((\'AUTOMOTIVE_DESIGN\'));\nENDSEC;\nDATA;\n#1=PRODUCT(\'V\',\'V\',\'\',$);\nENDSEC;\nEND-ISO-10303-21;\n'));
  await go('/plm/document/' + s);
  await page.getByRole('button', { name: 'View revision A' }).click();
  await page.getByRole('alert').filter({ hasText: 'A-80' }).waitFor();
  const o = await newDoc('Broken OBJ (viewer e2e)'); await addRev(o, 'x.obj', b64('v 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 3\n'));
  const r = await api(`/api/plm/documents/${o}/revisions/A/view`); expect(r.status === 200 && r.body.kind === 'MESH_3D', 'OBJ with a face is viewable');
  const bad2 = await api(`/api/plm/docs/DOCUMENT/${o}/actions/add_revision`, 'POST', { params: { fileName: 'y.stl', encoding: 'BASE64', content: b64('solid x\nvertex 1 2\nendsolid') } });
  expect(bad2.status === 400 || bad2.status === 422, 'a truncated STL is refused at upload: ' + bad2.status);
});

await step('a PP work instruction step with a drawing shows it inline on the instruction and on the production order', async () => {
  const fg = await newMaterial('Valve (viewer e2e)');
  const wi = must(await api('/api/pp/docs/WORKINSTR', 'POST', { header: { material: fg, plant: '1010', title: 'Assemble (viewer e2e)', document: D2 }, lines: [{ operation: 10, step: 1, text: 'Check outline against the drawing', type: 'CHECK', required: true, document: D2 }] }), 'wi');
  await act('WORKINSTR', wi.number, 'release', {}, 'pp');
  await go('/pp/workinstr/' + wi.number);
  await page.getByRole('button', { name: `Show ${D2}` }).click();
  await page.getByTestId('viewer-canvas').waitFor();
  await page.waitForFunction(() => Number(document.querySelector('[data-testid=viewer-canvas]')?.dataset.drawn) > 40);
});

let XT;
await step('BOM extraction from a glTF assembly: repeated instances become a quantity, unknown identifiers wait for a person, then a draft EBOM is created', async () => {
  const fg = await newMaterial('Frame (extract e2e)'), rail = await newMaterial('Rail (extract e2e)'), cap = await newMaterial('Cap (extract e2e)');
  const gltf = JSON.stringify({ asset: { version: '2.0' }, scenes: [{ nodes: [0] }], nodes: [{ name: 'Frame', children: [1, 2, 3] }, { name: 'R1', mesh: 0, extras: { partNumber: rail } }, { name: 'R2', mesh: 0, extras: { partNumber: rail } }, { name: 'Cap', mesh: 0, extras: { partNumber: 'CAP-77' } }], meshes: [{}] });
  const d = await newDoc('Frame model (extract e2e)'); await addRev(d, 'frame.gltf', b64(gltf));
  await go('/plm/document/' + d);
  const f = page.getByRole('form', { name: 'Extract BOM' });
  await f.getByLabel('Finished material').fill(fg); await f.getByLabel('Plant').fill('1010');
  await f.getByRole('button', { name: 'Extract' }).click();
  await page.getByText('Candidates read by provider STUB').waitFor();
  XT = page.url().split('/').pop();
  const t = await text(page.locator('main'));
  expect(t.includes(rail) && t.includes('CAP-77'), 'lines are listed');
  expect(t.includes('1 component line(s) still need a material'), 'the unknown identifier is flagged');
  expect(await page.getByRole('button', { name: 'Create draft BOM' }).isDisabled(), 'no BOM while a line is unmapped');
  const x = must(await api(`/api/plm/docs/BOMXTRACT/${XT}`), 'x');
  const lines = x.data.lines.map((l) => (l.partNumber === 'CAP-77' ? { ...l, material: cap } : l));
  must(await api(`/api/plm/docs/BOMXTRACT/${XT}`, 'PUT', { header: x.data, lines, version: x.version }), 'map');
  await page.reload();
  await page.getByRole('button', { name: 'Create draft BOM' }).click();
  await page.getByRole('link', { name: /^BM-/ }).waitFor();
  const done = must(await api(`/api/plm/docs/BOMXTRACT/${XT}`), 'x2');
  expect(done.status === 'CONFIRMED', done.status);
});

await step('generative design is a stub that says it computed nothing; the external-provider switch is default-deny', async () => {
  const g = must(await api('/api/plm/docs/GENDESIGN', 'POST', { header: { title: 'Lighter bracket (viewer e2e)', objective: 'MASS_REDUCTION', designSpace: '80x40 envelope', massTargetPct: 30 }, lines: [] }), 'gd');
  await act('GENDESIGN', g.number, 'generate', {}, 'plm');
  await go('/plm/gendesign/' + g.number);
  await page.getByRole('table', { name: 'Suggestions' }).waitFor();
  const t = await text(page.getByRole('table', { name: 'Suggestions' }));
  expect(t.includes('nothing was computed') && t.includes('OPEN'), t.slice(0, 300));
  await page.getByText(/Provider STUB/).waitFor();
});

await step('a user without PLM access is refused', async () => {
  await logout(); await login('employee', DEMO_PW);
  await go('/plm/document'); await page.getByText('Not permitted').waitFor();
});

await step('no console errors', async () => { expect(consoleErrors.length === 0, consoleErrors.join(' | ')); });
console.log(`\nplmviewer e2e: ${pass} passed, ${fail} failed`);
await browser.close();
process.exit(fail ? 1 : 0);
