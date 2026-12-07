import { useState } from 'react';
import { numbering } from '../platform/platformApi.js';
import { useQuery } from '../api.js';
import { Async, Badge, Card, PageHeader } from '../components/ui.jsx';
import { useAuth } from '../platform/Auth.jsx';
import { Feedback, Field, useAction } from './common.jsx';

export default function NumberRanges() {
  const { can } = useAuth();
  const q = useQuery(numbering.ranges, []);
  const [run, st] = useAction();
  const blank = { objectKey: '', scope: '*', fiscalYear: 0, prefix: '', padLength: 6, nextValue: 1 };
  const [f, setF] = useState(blank);
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  const add = async (e) => {
    e.preventDefault();
    const body = { ...f, objectKey: f.objectKey.trim().toUpperCase(), fiscalYear: Number(f.fiscalYear), padLength: Number(f.padLength), nextValue: Number(f.nextValue), active: true };
    if (await run(() => numbering.create(body), `${body.objectKey} created.`)) setF(blank);
  };
  const toggle = (r) => run(() => numbering.update(r.id, { ...r, active: !r.active }), `${r.objectKey} ${r.active ? 'deactivated' : 'activated'}.`);

  return (
    <>
      <PageHeader title="Number ranges" subtitle="Document and master-data numbers are drawn from these ranges (gapless, concurrency-safe in the database). Nothing is hard-coded." />
      <Feedback state={st} />
      <Card title="Ranges">
        <Async q={q}>{(rows) => (
          <table className="tbl compact">
            <thead><tr><th>Object</th><th>Scope</th><th>FY</th><th>Prefix</th><th>Width</th><th className="r">Next</th><th className="r">Max</th><th>Next number</th><th>Status</th><th /></tr></thead>
            <tbody>
              {rows.map((r) => (
                <tr key={r.id}>
                  <td className="mono">{r.objectKey}</td><td>{r.scope}</td><td>{r.fiscalYear || '–'}</td><td className="mono">{r.prefix}</td><td>{r.padLength}</td>
                  <td className="r num">{r.nextValue}</td><td className="r num">{r.maxValue}</td><td className="mono">{r.nextExample}</td>
                  <td><Badge tone={r.active ? 'green' : 'gray'}>{r.active ? 'Active' : 'Inactive'}</Badge></td>
                  <td className="r">{can('numbering.range.update') && <button className="btn ghost" onClick={() => toggle(r)}>{r.active ? 'Deactivate' : 'Activate'}</button>}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}</Async>
      </Card>
      {can('numbering.range.create') && (
        <Card title="New range">
          <form onSubmit={add} className="form-grid" aria-label="New number range">
            <Field label="Object key"><input value={f.objectKey} onChange={set('objectKey')} placeholder="e.g. PURCHASE_ORDER" /></Field>
            <Field label="Scope (company code or *)"><input value={f.scope} onChange={set('scope')} /></Field>
            <Field label="Fiscal year (0 = none)"><input type="number" value={f.fiscalYear} onChange={set('fiscalYear')} /></Field>
            <Field label="Prefix"><input value={f.prefix} onChange={set('prefix')} /></Field>
            <Field label="Digits"><input type="number" min="1" max="18" value={f.padLength} onChange={set('padLength')} /></Field>
            <Field label="Start at"><input type="number" min="1" value={f.nextValue} onChange={set('nextValue')} /></Field>
            <div className="self-end"><button className="btn primary" disabled={st.busy || !f.objectKey}>Create range</button></div>
          </form>
        </Card>
      )}
    </>
  );
}
