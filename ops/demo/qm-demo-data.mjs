#!/usr/bin/env node
// AlphaVyne QM DEMO data (fictional): one supplier, one material, an inspection plan with a demo sample-size table and a demo dynamic-modification rule.
// The values are INVENTED for demonstration; they are not taken from any quality standard. A customer replaces them with the tables its quality authority chose.
//   AV_ADMIN_PASSWORD=... node ops/demo/qm-demo-data.mjs load [--base http://localhost:8080] [--user admin] [--plant DM10]   (the plant must exist: load demo-data.mjs first)
// Repeatable: skipped once the marker plan (standard "QM DEMO v1 (fictional)") exists.
import { client, DEMO } from './demo-data.mjs';

const MARK = 'QM DEMO v1 (fictional)';
const arg = (n, d) => { const i = process.argv.indexOf(n); return i > 0 ? process.argv[i + 1] : d; };

export async function loadQm(api, plant = DEMO.plant) {
  const plans = (await api.get('/api/qm/docs/INSPPLAN')) ?? [];
  if (plans.some((p) => p.data?.standard === MARK)) { console.log('QM demo data exists (marker plan found); nothing loaded.'); return null; }
  const supplier = (await api.post('/api/masterdata/business-partners', { kind: 'ORGANISATION', name: 'Demo Castings Ltd (fictional)', country: 'IN', roles: ['VENDOR'] })).number;
  const material = (await api.post('/api/masterdata/materials', { description: 'Demo shaft (fictional)', materialType: 'RAW', baseUom: 'EA' })).number;
  const table = await api.post('/api/qm/docs/SAMPLETABLE', { header: { name: 'Demo sample table (invented values)', source: 'INVENTED for demonstration only. Not from any standard.' },
    lines: [{ lotFrom: 1, lotTo: 100, sampleSize: 8, acceptNumber: 0, rejectNumber: 1 }, { lotFrom: 101, lotTo: 1000, sampleSize: 32, acceptNumber: 1, rejectNumber: 2 }] });
  await api.post(`/api/qm/docs/SAMPLETABLE/${table.number}/actions/activate`, { params: {} });
  const rule = await api.post('/api/qm/docs/DYNMOD', { header: { name: 'Demo dynamic modification (invented bands)', supplier, minLots: 5 },
    lines: [{ scoreFromBp: 0, scoreToBp: 8999, level: 'TIGHTENED', sampleFactorBp: 20000 }, { scoreFromBp: 9000, scoreToBp: 10000, level: 'NORMAL', sampleFactorBp: 10000 }] });
  await api.post(`/api/qm/docs/DYNMOD/${rule.number}/actions/activate`, { params: {} });
  const plan = await api.post('/api/qm/docs/INSPPLAN', { header: { material, plant, origin: 'GOODS_RECEIPT', sampleType: 'TABLE', sampleTable: table.number, standard: MARK },
    lines: [{ characteristic: 'Diameter', type: 'QUANTITATIVE', lower: 9, upper: 11, unit: 'mm' }, { characteristic: 'Surface', type: 'QUALITATIVE' }] });
  await api.post(`/api/qm/docs/INSPPLAN/${plan.number}/actions/activate`, { params: {} });
  console.log(`QM demo data loaded: supplier ${supplier}, material ${material}, table ${table.number}, rule ${rule.number}, plan ${plan.number}.`);
  return { supplier, material, table: table.number, rule: rule.number, plan: plan.number };
}

if (process.argv[1] && process.argv[1].endsWith('qm-demo-data.mjs') && process.argv[2] === 'load') {
  const api = await client(arg('--base', 'http://localhost:8080'), arg('--user', 'admin'), process.env.AV_ADMIN_PASSWORD ?? '');
  await loadQm(api, arg('--plant', DEMO.plant));
}
