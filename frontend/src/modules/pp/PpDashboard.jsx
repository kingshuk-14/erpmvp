import { Card, Empty, TileGrid } from '../../components/ui.jsx';
import { KpiTile } from '../../components/Kpi.jsx';
import { BarChart, LineChart } from '../../charts/index.js';

const pct = (bp) => Math.round((bp ?? 0) / 100);

/** Plant OEE of the period: the average OEE of the work centres that have capacity (null when there are none). */
export function plantOee(d) {
  const rows = (d?.workCentres ?? []).filter((w) => w.capacityMilli > 0);
  return rows.length === 0 ? null : Math.round(rows.reduce((a, w) => a + w.oeeBp, 0) / rows.length);
}

/**
 * OEE and bottleneck dashboard (PP-010) on the design-system charts: KPI tiles (plant OEE, bottleneck, unplanned downtime), OEE and its three factors per work centre,
 * the downtime Pareto and the OEE trend per period. Performance and quality are marked as assumed where no confirmation carried a quantity (the table below says which).
 */
export function OeeCharts({ d, trend }) {
  const wcs = d.workCentres ?? [];
  const oee = plantOee(d);
  const bottleneck = wcs.find((w) => w.bottleneck);
  const down = (d.downtimePareto ?? []).reduce((a, x) => a + x.minutesMilli, 0) / 1000;
  const buckets = trend?.buckets ?? [];
  const names = [...new Set(buckets.flatMap((b) => b.workCentres.map((w) => w.workCentre)))].slice(0, 6);
  const labels = buckets.map((b) => b.from.slice(5));
  return (
    <>
      <TileGrid kind="stat">
        <KpiTile label="Plant OEE" value={oee == null ? null : pct(oee)} unit="%" hint="average of the work centres" spark={buckets.map((b) => (b.plantOeeBp == null ? 0 : pct(b.plantOeeBp)))} />
        <KpiTile label="Bottleneck" value={bottleneck ? bottleneck.workCentre : 'None'} hint={bottleneck ? `${pct(bottleneck.utilisationBp)}% booked` : 'no booked load in the period'} tone={bottleneck && bottleneck.utilisationBp > 10000 ? 'error' : undefined} />
        <KpiTile label="Unplanned downtime" value={Math.round(down)} unit="min" hint="in the period" />
      </TileGrid>
      {wcs.length > 0 && (
        <Card title="OEE and its factors by work centre">
          <BarChart title="OEE, availability, performance and quality by work centre" labels={wcs.map((w) => w.workCentre)} kind="pct"
            series={[{ key: 'oee', label: 'OEE', values: wcs.map((w) => pct(w.oeeBp)) }, { key: 'av', label: 'Availability', values: wcs.map((w) => pct(w.availabilityBp)) }, { key: 'pf', label: 'Performance', values: wcs.map((w) => pct(w.performanceBp)) }, { key: 'ql', label: 'Quality', values: wcs.map((w) => pct(w.qualityBp)) }]} />
          <BarChart title="Booked utilisation by work centre (the highest is the bottleneck)" orientation="horizontal" labels={wcs.map((w) => w.workCentre)} kind="pct" series={[{ key: 'u', label: 'Utilisation', values: wcs.map((w) => pct(w.utilisationBp)) }]} height={160} />
        </Card>
      )}
      <Card title="Downtime by reason">
        {(d.downtimePareto ?? []).length === 0 ? <Empty>No unplanned downtime recorded in the period.</Empty> : (
          <BarChart title="Unplanned downtime by reason (minutes), largest first" labels={d.downtimePareto.map((x) => x.reason)} series={[{ key: 'm', label: 'Minutes', values: d.downtimePareto.map((x) => x.minutesMilli / 1000) }]} />
        )}
      </Card>
      <Card title="OEE trend">
        {buckets.length === 0 ? <Empty>No trend for this period.</Empty> : (
          <LineChart title="OEE per period by work centre (percent)" labels={labels} kind="pct" yMin={0}
            series={[...names.map((n) => ({ key: n, label: n, values: buckets.map((b) => { const w = b.workCentres.find((x) => x.workCentre === n); return w && w.confirmedMilli > 0 ? pct(w.oeeBp) : null; }) })),
              { key: 'plant', label: 'Plant average', dashed: true, values: buckets.map((b) => (b.plantOeeBp == null ? null : pct(b.plantOeeBp))) }]} />
        )}
        <p className="muted small">A period with nothing confirmed is left as a gap: there is no measurement to chart. Weeks start on the date shown.</p>
      </Card>
    </>
  );
}
