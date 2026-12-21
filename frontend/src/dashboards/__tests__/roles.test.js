import { describe, expect, it } from 'vitest';
import { ROLE_VIEWS, drillPath, layoutSource, roleBySlug, wbsTree, widgetsFor } from '../roles.js';
import { DASHBOARDS } from '../registry.js';

const layouts = { roles: [{ role: 'PMO', source: 'PUBLISHED', widgets: ['a', 'unknown', 'b'] }, { role: 'PM', source: 'DEFAULT', widgets: ['a'] }] };
describe('role dashboards', () => {
  it('has the four fixed views, each registered once with its own path', () => {
    expect(ROLE_VIEWS.map((r) => r.code)).toEqual(['PMO', 'DELIVERY_HEAD', 'PM', 'FINANCE']);
    for (const r of ROLE_VIEWS) expect(DASHBOARDS.filter((d) => d.path === `/dashboards/role/${r.slug}`).length).toBe(1);
    expect(roleBySlug('nope')).toBeNull();
  });
  it('maps layout ids to known widgets and skips unknown ones', () => {
    expect(widgetsFor(layouts, 'PMO', { a: 1, b: 2 })).toEqual([1, 2]);
    expect(widgetsFor(layouts, 'FINANCE', { a: 1 })).toEqual([]);
    expect(widgetsFor(null, 'PMO', { a: 1 })).toEqual([]);
    expect(layoutSource(layouts, 'PMO')).toBe('PUBLISHED'); expect(layoutSource(layouts, 'X')).toBe('DEFAULT');
  });
  it('builds the drill-down paths and orders the WBS tree', () => {
    expect(drillPath()).toBe('/dashboards/drill'); expect(drillPath('PJ-1')).toBe('/dashboards/drill/PJ-1'); expect(drillPath('PJ-1', '1.1')).toBe('/dashboards/drill/PJ-1/1.1');
    const t = wbsTree([{ wbs: '1.1', parent: '1' }, { wbs: '1', parent: '' }, { wbs: '2', parent: '' }, { wbs: '1.2', parent: '1' }]);
    expect(t.map((x) => `${x.depth}:${x.wbs}`)).toEqual(['0:1', '1:1.1', '1:1.2', '0:2']);
  });
});
