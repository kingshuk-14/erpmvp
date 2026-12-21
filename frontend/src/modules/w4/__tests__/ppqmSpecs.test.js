import { describe, expect, it } from 'vitest';
import { A1_SPECS, resolve } from '../../a1/A1Reports.jsx';
import { W4P_SPECS, W4Q_SPECS } from '../ppqmSpecs.js';

describe('wave W4 production planning and quality report specs', () => {
  it('are registered with the generic report page and name every path segment as a field', () => {
    for (const [k, s] of Object.entries({ ...W4P_SPECS, ...W4Q_SPECS })) {
      expect(A1_SPECS[k]).toBe(s);
      expect(s.title.length).toBeGreaterThan(3);
      expect(/^\/api\/(pp|qm)\/w4\//.test(s.path)).toBe(true);
      for (const m of s.path.matchAll(/:(\w+)/g)) expect(s.fields.map((f) => f[0])).toContain(m[1]);
    }
  });
  it('fill the path and leave blank filters out of the query', () => {
    expect(resolve(W4Q_SPECS['qm-batch-status'].path, { batch: 'B-1', material: '' })).toBe('/api/qm/w4/batches/B-1');
    expect(resolve(W4P_SPECS['pp-stock-requirements'].path, { material: 'FG', plant: '1010' })).toBe('/api/pp/w4/stock-requirements?material=FG&plant=1010');
  });
});
