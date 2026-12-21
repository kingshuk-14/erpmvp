import { Async, Card, Empty, PageHeader } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { useAuth } from '../../platform/Auth.jsx';
import { ps } from '../../docs/docApi.js';

const cell = (v) => (v === null || v === undefined ? '-' : typeof v === 'object' ? JSON.stringify(v) : String(v));

export function DataTable({ rows, label }) {
  if (!rows || rows.length === 0) return <Empty>No rows.</Empty>;
  const cols = Object.keys(rows[0]);
  return (
    <table className="tbl compact" aria-label={label}>
      <thead><tr>{cols.map((c) => <th key={c}>{c}</th>)}</tr></thead>
      <tbody>{rows.map((r, i) => <tr key={i}>{cols.map((c) => <td key={c}>{cell(r[c])}</td>)}</tr>)}</tbody>
    </table>
  );
}

/** Close checks, commitments and milestone trend of one project (wave A1). */
export function ProjectA1Extras({ doc }) {
  const { can } = useAuth();
  const checks = useQuery(() => (can('ps.project.close_check') ? ps.closeChecks(doc.number) : Promise.resolve(null)), [doc.number, doc.version]);
  const commit = useQuery(() => (can('ps.commitment.read') ? ps.commitments(doc.number) : Promise.resolve(null)), [doc.number, doc.version]);
  const trend = useQuery(() => (can('ps.milestone.trend') ? ps.milestoneTrend(doc.number) : Promise.resolve(null)), [doc.number, doc.version]);
  return (
    <>
      <Async q={checks}>{(r) => !r ? null : (
        <Card title="Close checks">
          <DataTable rows={r.checks ?? r.items ?? []} label="Close checks" />
        </Card>
      )}</Async>
      <Async q={commit}>{(r) => !r ? null : (
        <Card title="Open purchasing commitments">
          <p role="status">Total open value {r.total} {r.currency}. {r.note}</p>
          <DataTable rows={r.rows} label="Commitments" />
        </Card>
      )}</Async>
      <Async q={trend}>{(r) => !r ? null : (
        <Card title="Milestone trend">
          <DataTable rows={r.milestones ?? r.rows ?? []} label="Milestone trend" />
        </Card>
      )}</Async>
    </>
  );
}

export function MarginReport() {
  const q = useQuery(() => ps.margin({}), []);
  return (
    <>
      <PageHeader title="Project margin" subtitle="Margin by project characteristics for the projects you may see." />
      <Async q={q}>{(r) => <Card><DataTable rows={r.rows ?? r.groups ?? []} label="Margin" /></Card>}</Async>
    </>
  );
}
