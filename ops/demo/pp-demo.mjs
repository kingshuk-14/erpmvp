#!/usr/bin/env node
// AlphaVyne PRODUCTION demo set (fictional "Demo Pumps" product line), loaded through the public REST API like a planner would do it by hand.
// Separate from demo-data.mjs (the consulting-firm set) so that a sandbox can have either or both. Every name carries "(fictional demo)".
//
//   AV_ADMIN_PASSWORD=... node ops/demo/pp-demo.mjs load [--base http://localhost:8080] [--plant 1010] [--company 1000] [--sloc 0001] [--wc WC-ASSEMBLY]
//
// Needs: the plant, company code and storage location configured, and the work centre active in the configuration lists (Admin Console, WORK_CENTRE).
// Creates: 2 materials (casing, pump), a released BOM and routing, a released work instruction with a measured step, 1 released and scheduled production
// order and 1 order still in CREATED. Re-running creates another set (numbers are global); there is no delete (see docs/DEMO_DATA.md for the baseline restore).
// Flags are NOT switched on here: ask the administrator to enable pp.terminal.enabled etc. (docs/wave9b/PP_NOTES.md) to try the terminal and exceptions.
import { client } from './demo-data.mjs';

const arg = (n, d) => { const i = process.argv.indexOf('--' + n); return i > 0 ? process.argv[i + 1] : d; };
const base = arg('base', 'http://localhost:8080'), plant = arg('plant', '1010'), company = arg('company', '1000'), sloc = arg('sloc', '0001'), wc = arg('wc', 'WC-ASSEMBLY');
if (process.argv[2] !== 'load') { console.error('usage: pp-demo.mjs load [--base ..] [--plant ..] [--company ..] [--sloc ..] [--wc ..]'); process.exit(2); }
const pw = process.env.AV_ADMIN_PASSWORD;
if (!pw) { console.error('AV_ADMIN_PASSWORD is required'); process.exit(2); }

const api = await client(base, arg('user', 'admin'), pw);
const today = new Date().toISOString().slice(0, 10);
const act = (mod, kind, n, a, params = {}) => api.post(`/api/${mod}/docs/${kind}/${n}/actions/${a}`, { params });
const mat = async (d) => (await api.post('/api/masterdata/materials', { description: d + ' (fictional demo)', materialType: 'RAW', baseUom: 'EA' })).number;

const casing = await mat('Pump casing'), pump = await mat('Centrifugal pump');
const bom = await api.post('/api/plm/docs/BOM', { header: { material: pump, plant, version: '1', validFrom: '2026-01-01', baseQty: 1, uom: 'EA' }, lines: [{ component: casing, qty: 1, uom: 'EA' }] });
await act('plm', 'BOM', bom.number, 'release');
const rt = await api.post('/api/plm/docs/ROUTING', { header: { material: pump, plant, version: '1', validFrom: '2026-01-01' }, lines: [{ operation: 10, workCentre: wc, description: 'Assemble and test (fictional demo)', setupMinutes: 20, runMinutes: 6 }] });
await act('plm', 'ROUTING', rt.number, 'release');
const wi = await api.post('/api/pp/docs/WORKINSTR', { header: { material: pump, plant, title: 'Assemble the pump (fictional demo)' }, lines: [
  { operation: 10, step: 1, text: 'Fit the seal', type: 'CHECK', required: true },
  { operation: 10, step: 2, text: 'Torque of the cover bolts (Nm)', type: 'MEASURE', required: true, min: 18, max: 22 }] });
await act('pp', 'WORKINSTR', wi.number, 'release');
const order = (qty) => api.post('/api/pp/docs/PRODORDER', { header: { material: pump, plant, companyCode: company, storageLocation: sloc, qty, docDate: today, currency: 'INR', dueDate: today }, lines: [] });
const a = await order(10); await act('pp', 'PRODORDER', a.number, 'release'); await api.post(`/api/pp/orders/${a.number}/schedule`, {});
const b = await order(4);
console.log(`PP demo loaded: pump ${pump}, casing ${casing}, BOM ${bom.number}, routing ${rt.number}, work instruction ${wi.number}, released order ${a.number}, open order ${b.number}.`);
console.log(`Traveller code for the terminal: ${a.number}/10`);
