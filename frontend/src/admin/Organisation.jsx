import { useState } from 'react';
import { org } from '../platform/platformApi.js';
import { useQuery } from '../api.js';
import { Async, Badge, Card, PageHeader } from '../components/ui.jsx';
import { useAuth } from '../platform/Auth.jsx';
import { Feedback, Field, useAction } from './common.jsx';

const TYPES = [
  ['COMPANY_CODE', 'Company codes', { parent: null, country: true, currency: true }],
  ['PLANT', 'Plants', { parent: 'Company code', country: true }],
  ['STORAGE_LOCATION', 'Storage locations', { parent: 'Plant' }],
  ['COST_CENTRE', 'Cost centres', { parent: 'Company code' }],
  ['PROFIT_CENTRE', 'Profit centres', { parent: 'Company code' }],
];

export default function Organisation() {
  const [type, setType] = useState('COMPANY_CODE');
  const { can } = useAuth();
  const meta = TYPES.find((t) => t[0] === type)[2];
  const q = useQuery(() => org.units(type), [type]);
  const [run, st] = useAction();
  const blank = { code: '', name: '', parentCode: '', country: '', currency: '' };
  const [f, setF] = useState(blank);
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });

  const add = async (e) => {
    e.preventDefault();
    const body = { type, code: f.code.trim().toUpperCase(), name: f.name.trim(), parentCode: meta.parent ? f.parentCode.trim().toUpperCase() : null,
      country: meta.country ? f.country.trim().toUpperCase() : null, currency: meta.currency ? f.currency.trim().toUpperCase() : null };
    if (await run(() => org.create(body), `${body.code} created.`)) setF(blank);
  };
  const toggle = (u) => run(() => org.update(u.type, u.key, { name: u.name, country: u.country, active: !u.active }), `${u.code} ${u.active ? 'deactivated' : 'activated'}.`);

  return (
    <>
      <PageHeader title="Organisation" subtitle="Company codes, plants, storage locations, cost and profit centres. Other modules reference these; they never copy them." />
      <div className="tabs" role="tablist">
        {TYPES.map(([t, label]) => <button key={t} role="tab" aria-selected={type === t} className={type === t ? 'on' : ''} onClick={() => { setType(t); setF(blank); }}>{label}</button>)}
      </div>
      <Feedback state={st} />
      <Card title={TYPES.find((t) => t[0] === type)[1]}>
        <Async q={q}>{(rows) => (
          <table className="tbl compact">
            <thead><tr><th>Code</th><th>Name</th>{meta.parent && <th>{meta.parent}</th>}{meta.country && <th>Country</th>}{meta.currency && <th>Currency</th>}<th>Status</th><th /></tr></thead>
            <tbody>
              {rows.map((u) => (
                <tr key={u.key}>
                  <td className="mono">{u.code}</td><td>{u.name}</td>
                  {meta.parent && <td className="mono">{u.parentCode}</td>}{meta.country && <td>{u.country}</td>}{meta.currency && <td>{u.currency}</td>}
                  <td><Badge tone={u.active ? 'green' : 'gray'}>{u.active ? 'Active' : 'Inactive'}</Badge></td>
                  <td className="r">{can('org.unit.update') && <button className="btn ghost" onClick={() => toggle(u)}>{u.active ? 'Deactivate' : 'Activate'}</button>}</td>
                </tr>
              ))}
              {rows.length === 0 && <tr><td colSpan="7" className="muted">None yet (or none within your organisational scope).</td></tr>}
            </tbody>
          </table>
        )}</Async>
      </Card>
      {can('org.unit.create') && (
        <Card title="Add">
          <form onSubmit={add} className="form-grid" aria-label="Add organisation unit">
            <Field label="Code"><input value={f.code} onChange={set('code')} /></Field>
            <Field label="Name"><input value={f.name} onChange={set('name')} /></Field>
            {meta.parent && <Field label={meta.parent}><input value={f.parentCode} onChange={set('parentCode')} /></Field>}
            {meta.country && <Field label="Country (ISO-2)"><input value={f.country} onChange={set('country')} maxLength={2} /></Field>}
            {meta.currency && <Field label="Currency (ISO-4217)"><input value={f.currency} onChange={set('currency')} maxLength={3} /></Field>}
            <div className="self-end"><button className="btn primary" disabled={st.busy || !f.code || !f.name}>Add</button></div>
          </form>
        </Card>
      )}
    </>
  );
}
