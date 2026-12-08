import { useState } from 'react';
import { Async, Badge, Card, Empty, PageHeader } from '../components/ui.jsx';
import { useQuery } from '../api.js';
import { useAuth } from '../platform/Auth.jsx';
import { reference } from '../docs/docApi.js';
import { FieldInput } from '../docs/Inputs.jsx';
import { buildBody, stateFromDoc } from '../docs/fields.js';
import { Feedback, useAction } from './common.jsx';

/** Maintains the records of one configuration kind (asset classes, valuation classes, storage types, ...) from its field definitions. */
export function RefEditor({ module, kind, kinds }) {
  const { can } = useAuth();
  const k = kinds.find((x) => x.module === module && x.kind === kind);
  const q = useQuery(() => reference.list(module, kind), [module, kind]);
  const [run, st] = useAction();
  const [code, setCode] = useState('');
  const [editing, setEditing] = useState(null);
  const [form, setForm] = useState({});
  if (!k) return null;
  // WP-11: `demo` is set by the demo seed only; it is shown as a DEMO badge and is not edited by hand
  const shown = k.fields.filter((f) => f.name !== 'demo');
  const fieldsAsType = { fields: k.fields, lineFields: [] };
  const begin = (row) => {
    setEditing(row ? row.number : '');
    setCode(row ? row.number : '');
    setForm(row ? stateFromDoc(fieldsAsType, row).header : Object.fromEntries(k.fields.map((f) => [f.name, ''])));
  };
  const save = async (e) => {
    e.preventDefault();
    const b = buildBody(fieldsAsType, form, []);
    if (b.errors.length) return run(async () => { throw { errors: b.errors }; });
    const ok = await run(() => (editing ? reference.update(module, kind, editing, { fields: b.header }) : reference.create(module, kind, { code, active: true, fields: b.header })), `${k.label}: saved.`);
    if (ok) setEditing(null);
  };
  const toggle = (row) => run(() => reference.update(module, kind, row.number, { active: row.status !== 'ACTIVE' }), `${row.number} ${row.status === 'ACTIVE' ? 'switched off' : 'switched on'}.`);
  return (
    <Card title={k.label} right={k.canUpdate && editing === null && <button className="btn" onClick={() => begin(null)}>New</button>}>
      <Feedback state={st} />
      <Async q={q}>{(rows) => rows.length === 0 ? <Empty>No records yet.</Empty> : (
        <table className="tbl compact" aria-label={`${k.label} records`}>
          <thead><tr><th>Code</th>{shown.map((f) => <th key={f.name}>{f.label.replace(/\s*\(.*\)/, '')}</th>)}<th>Status</th><th /></tr></thead>
          <tbody>{rows.map((r) => (
            <tr key={r.number}><td className="mono">{r.number}</td>{shown.map((f) => <td key={f.name}>{String(r.data[f.name] ?? '')}</td>)}
              <td><Badge tone={r.status === 'ACTIVE' ? 'green' : 'gray'}>{r.status}</Badge>{r.data.demo === true && <> <Badge tone="orange" title="Demo record: excluded from statutory reports">DEMO</Badge></>}</td>
              <td className="r">{k.canUpdate && <><button className="btn ghost" onClick={() => begin(r)}>Edit</button><button className="btn ghost" onClick={() => toggle(r)}>{r.status === 'ACTIVE' ? 'Switch off' : 'Switch on'}</button></>}</td></tr>
          ))}</tbody>
        </table>
      )}</Async>
      {editing !== null && (
        <form onSubmit={save} className="form-grid" aria-label={`${k.label} form`}>
          <label>Code *<input value={code} disabled={!!editing} onChange={(e) => setCode(e.target.value.toUpperCase())} /></label>
          {shown.map((f) => <label key={f.name}>{f.label}{f.required ? ' *' : ''}<FieldInput field={f} value={form[f.name] ?? ''} onChange={(v) => setForm({ ...form, [f.name]: v })} moduleId={module} /></label>)}
          <div className="self-end"><button className="btn primary" disabled={st.busy}>Save</button> <button type="button" className="btn ghost" onClick={() => setEditing(null)}>Cancel</button></div>
        </form>
      )}
    </Card>
  );
}

/** Admin Console: every configuration kind the user may read, grouped by module. */
export default function ModuleConfig() {
  const q = useQuery(reference.kinds, []);
  return (
    <>
      <PageHeader title="Module configuration" subtitle="Reference data each module needs: valuation classes, storage types, asset classes, sourcing categories. Every change is audited." />
      <Async q={q}>{(kinds) => kinds.length === 0 ? <Empty>No configuration is available to your roles.</Empty> : kinds.map((k) => <RefEditor key={`${k.module}.${k.kind}`} module={k.module} kind={k.kind} kinds={kinds} />)}</Async>
    </>
  );
}

/** One configuration kind as a page of its own (for example asset classes inside Finance). */
export function RefPage({ module, kind, title, subtitle }) {
  const q = useQuery(reference.kinds, []);
  return (
    <>
      <PageHeader title={title} subtitle={subtitle} />
      <Async q={q}>{(kinds) => <RefEditor module={module} kind={kind} kinds={kinds} />}</Async>
    </>
  );
}
