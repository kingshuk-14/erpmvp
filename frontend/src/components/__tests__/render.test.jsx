import { describe, expect, it } from 'vitest';
import { renderToStaticMarkup as html } from 'react-dom/server';
import { MemoryRouter } from 'react-router-dom';
import Icon, { ICON_NAMES } from '../Icon.jsx';
import { Button, IconButton } from '../Button.jsx';
import { KpiTile, ObjectHeader, StatusChip } from '../Kpi.jsx';
import { Breadcrumbs, Pagination, Tabs } from '../Nav.jsx';
import { EmptyState, ErrorState, NotConfigured, SkeletonTable } from '../States.jsx';
import { FormField } from '../Form.jsx';
import DataTable from '../DataTable.jsx';
import { Badge, Errors } from '../ui.jsx';
import BarChart, { barPath } from '../../charts/BarChart.jsx';
import LineChart from '../../charts/LineChart.jsx';
import Donut from '../../charts/Donut.jsx';
import Funnel from '../../charts/Funnel.jsx';
import HeatGrid from '../../charts/HeatGrid.jsx';
import { BulletChart, Gauge } from '../../charts/Gauge.jsx';
import { Sparkline } from '../../charts/Sparkline.jsx';

const r = (el) => html(<MemoryRouter>{el}</MemoryRouter>);

describe('buttons and icons', () => {
  it('icon-only buttons carry an accessible name; icons are decorative by default', () => {
    expect(r(<IconButton icon="search" label="Search" />)).toContain('aria-label="Search"');
    expect(r(<Icon name="home" />)).toContain('aria-hidden="true"');
    expect(r(<Icon name="home" label="Home" />)).toContain('role="img"');
    expect(ICON_NAMES.length).toBeGreaterThan(60);
  });
  it('buttons default to type=button and busy disables', () => {
    const m = r(<Button busy>Save</Button>); expect(m).toContain('type="button"'); expect(m).toContain('disabled'); expect(m).toContain('aria-busy="true"');
    expect(r(<Button variant="primary" type="submit">Go</Button>)).toContain('btn primary');
  });
});
describe('status and states', () => {
  it('chips map semantic and legacy tones', () => {
    expect(r(<StatusChip tone="success">Posted</StatusChip>)).toContain('badge green'); expect(r(<Badge tone="orange">Open</Badge>)).toContain('badge orange'); expect(r(<StatusChip>x</StatusChip>)).toContain('badge gray');
  });
  it('error list, empty, error and amber not-configured states', () => {
    expect(r(<Errors errors={['Bad']} />)).toContain('role="alert"'); expect(r(<Errors errors={[]} />)).toBe('');
    expect(r(<EmptyState title="None">x</EmptyState>)).toContain('None'); expect(r(<ErrorState errors={['Boom']} />)).toContain('role="alert"');
    const nc = r(<NotConfigured title="Not transmitted">Adapter off</NotConfigured>); expect(nc).toContain('notconfigured'); expect(nc).toContain('role="status"');
    expect(r(<SkeletonTable />)).toContain('aria-busy="true"');
  });
});
describe('KpiTile', () => {
  it('shows delta with text and links the drill-down', () => {
    const up = r(<KpiTile label="Revenue" value="₹1 L" delta="+5%" direction="up" to="/x" />);
    expect(up).toContain('href="/x"'); expect(up).toContain('tile-delta fav'); expect(up).toContain('Up: ');
    expect(r(<KpiTile label="Cost" value="1" delta="+5%" direction="up" good="down" />)).toContain('tile-delta unfav');
  });
  it('loading, error and not-configured never show the number', () => {
    expect(r(<KpiTile label="A" loading />)).toContain('skeleton'); expect(r(<KpiTile label="A" value="9" error="Nope" />)).not.toContain('>9<');
    const nc = r(<KpiTile label="A" value="9" notConfigured="Quota missing" />); expect(nc).toContain('tile-state warn'); expect(nc).toContain('Quota missing');
  });
});
describe('navigation parts', () => {
  it('breadcrumbs', () => {
    const m = r(<Breadcrumbs items={[{ label: 'Home', to: '/' }, { label: 'Finance', to: '/finance' }, { label: 'Ledger' }]} />);
    expect(m).toContain('aria-label="Breadcrumb"'); expect(m).toContain('aria-current="page"'); expect(m.match(/<a /g).length).toBe(2);
  });
  it('pagination', () => {
    const m = r(<Pagination page={1} pageSize={10} total={25} onPage={() => {}} onPageSize={() => {}} />);
    expect(m).toContain('1–10 of 25'); expect(m).toContain('Page 1 of 3'); expect(r(<Pagination page={1} pageSize={10} total={0} onPage={() => {}} />)).toContain('0–0 of 0');
  });
  it('tabs', () => {
    const m = r(<Tabs tabs={[{ id: 'a', label: 'A' }, { id: 'b', label: 'B' }]} value="b" onChange={() => {}} />);
    expect(m).toContain('role="tablist"'); expect(m.match(/aria-selected="true"/g).length).toBe(1); expect(m).toContain('tabindex="-1"');
  });
  it('object header lists only attributes with a value', () => {
    const m = r(<ObjectHeader title="PO-1" status={<StatusChip tone="info">Open</StatusChip>} attributes={[{ label: 'Vendor', value: 'ACME' }, { label: 'Note', value: '' }]} />);
    expect(m).toContain('<h1>PO-1</h1>'); expect(m).toContain('Vendor'); expect(m).not.toContain('Note');
  });
});
describe('FormField', () => {
  it('wires label, hint and error to the control', () => {
    const m = r(<FormField label="Name" hint="As on the ID" error="Required" required><input /></FormField>);
    expect(m).toContain('aria-invalid="true"'); expect(m).toMatch(/aria-describedby="[^"]+-hint [^"]+-err"/); expect(m).toContain('for="'); expect(m).toContain('Required');
  });
});
describe('DataTable', () => {
  const columns = [{ key: 'n', header: 'Number', mono: true }, { key: 'amt', header: 'Amount', align: 'right' }];
  it('header sort, aria-sort, drill-down link, pagination', () => {
    const m = r(<DataTable label="Orders" columns={columns} rows={[{ n: 'PO-1', amt: 5 }, { n: 'PO-2', amt: 9 }]} rowKey={(x) => x.n} to={(x) => `/po/${x.n}`} />);
    expect(m).toContain('aria-label="Orders"'); expect(m).toContain('aria-sort="none"'); expect(m).toContain('href="/po/PO-1"'); expect(m).toContain('1–2 of 2');
  });
  it('loading, error and empty states', () => {
    expect(r(<DataTable columns={columns} rows={null} loading />)).toContain('aria-busy="true"');
    expect(r(<DataTable columns={columns} rows={[]} error={{ errors: ['No access'] }} />)).toContain('No access');
    expect(r(<DataTable columns={columns} rows={[]} empty="No orders yet." />)).toContain('No orders yet.');
  });
  it('selection column and filter row', () => {
    const m = r(<DataTable columns={columns} rows={[{ n: 'A', amt: 1 }]} rowKey={(x) => x.n} selectable filterRow />);
    expect(m).toContain('Select all rows on this page'); expect(m).toContain('Filter Number');
  });
});
describe('charts render accessible markup', () => {
  const labels = ['Apr', 'May', 'Jun'];
  const series = [{ key: 'a', label: 'Revenue', values: [100000000, 250000000, 120000000] }, { key: 'b', label: 'Cost', values: [50000000, 60000000, 70000000] }];
  it('bar chart: legend, labelled bars, summary, table toggle', () => {
    const m = r(<BarChart title="Revenue vs cost" labels={labels} series={series} kind="money" />);
    expect(m).toContain('aria-label="Legend"'); expect(m).toContain('aria-label="Apr, Revenue: ₹10,00,000.00"'); expect(m).toContain('tabindex="0"'); expect(m).toContain('View as table'); expect(m).toContain('Revenue peaks at');
  });
  it('stacked and horizontal bars render', () => {
    expect(r(<BarChart title="S" labels={labels} series={series} mode="stacked" />)).toContain('<path');
    expect(r(<BarChart title="H" labels={labels} series={series} orientation="horizontal" />)).toContain('role="img"');
  });
  it('empty data shows the message, not a plot', () => {
    const m = r(<BarChart title="E" labels={[]} series={[]} emptyText="Nothing here" />); expect(m).toContain('Nothing here'); expect(m).not.toContain('<svg');
    expect(r(<LineChart title="E" labels={['a']} series={[{ key: 'x', label: 'x', values: [null] }]} />)).toContain('No data for this period.');
  });
  it('line chart has one keyboard stop and instructions', () => {
    const m = r(<LineChart title="Trend" labels={labels} series={series} />); expect(m).toContain('arrow keys'); expect(m).toContain('tabindex="0"'); expect(m).toContain('aria-live="polite"');
  });
  it('donut legend, funnel conversions, heat grid values', () => {
    expect(r(<Donut title="D" items={[{ label: 'A', value: 3 }, { label: 'B', value: 1 }]} />)).toContain('A · 3 (75%)');
    expect(r(<Funnel title="F" stages={[{ label: 'Lead', value: 10 }, { label: 'Won', value: 4 }]} />)).toContain('40% of the previous stage');
    expect(r(<HeatGrid title="H" rows={['r1']} cols={['c1', 'c2']} values={[[1, 5]]} />)).toContain('aria-label="r1, c2: 5"');
  });
  it('gauge, bullet, sparkline', () => {
    expect(r(<Gauge label="Util" value={72} bands={[{ to: 50, tone: 'error' }, { to: 100, tone: 'success' }]} />)).toContain('72%');
    expect(r(<BulletChart title="B" rows={[{ label: 'Q1', value: 50, target: 80, max: 100 }]} />)).toContain('Q1: 50% against 80%');
    expect(r(<Sparkline data={[1, 2, 3]} label="Rev" />)).toContain('Rev: rising, 3 points'); expect(r(<Sparkline data={[1]} />)).toBe('');
  });
  it('bar path rounds only the data end', () => { expect(barPath(0, 10, 20, 30, 4, true)).toContain('Q'); expect(barPath(0, 0, 0, 5, 4)).toBe(''); });
});
