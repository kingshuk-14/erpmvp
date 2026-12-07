import { useState } from 'react';
import { Async, Badge, Card, Empty, PageHeader } from '../components/ui.jsx';
import { useQuery } from '../api.js';
import { useAuth } from '../platform/Auth.jsx';
import { iam } from '../platform/platformApi.js';
import { workflow } from '../docs/docApi.js';
import { parseAmount } from '../modules/finance/money.js';
import { Feedback, useAction } from './common.jsx';

/** Approval document types come from the permission catalogue's workflow-enabled documents; the Admin types them as "module.KIND". */
const DOC_TYPES = ['mm.PO', 'mm.PR', 'mm.IV', 'src.RFQ', 'src.CONTRACT', 'fi.PAYRUN'];

export const chainBody = (f) => {
  const min = parseAmount(f.min || '0'), max = f.max === '' ? null : parseAmount(f.max);
  if (Number.isNaN(min) || (max !== null && Number.isNaN(max))) throw new Error('Amounts must look like 1000.00.');
  const steps = f.steps.filter((s) => s.permission).map((s, i) => ({ level: i + 1, permission: s.permission, label: s.label || `Level ${i + 1}` }));
  if (steps.length === 0) throw new Error('Add at least one approval step.');
  return { docType: f.docType.trim(), company: f.company.trim() || '*', currency: f.currency.trim() || '*', minAmount: min, maxAmount: max, steps, description: f.description, active: true };
};

export default function ApprovalChains() {
  const { can } = useAuth();
  const q = useQuery(workflow.chains, []);
  const perms = useQuery(iam.permissions, []);
  const [run, st] = useAction();
  const blank = { docType: 'mm.PO', company: '*', currency: '*', min: '0', max: '', description: '', steps: [{ permission: '', label: '' }] };
  const [f, setF] = useState(blank);
  const save = async (e) => {
    e.preventDefault();
    let body;
    try { body = chainBody(f); } catch (err) { return run(async () => { throw { errors: [err.message] }; }); }
    if (await run(() => workflow.createChain(body), 'Chain created.')) setF(blank);
  };
  const toggle = (c) => run(() => workflow.updateChain(c.number, { ...chainIn(c), active: c.status !== 'ACTIVE' }), `${c.number} ${c.status === 'ACTIVE' ? 'switched off' : 'switched on'}.`);
  return (
    <>
      <PageHeader title="Approval chains" subtitle="Which documents need approval, from which amount, and by whom. With no chain for a document type and amount, its action runs at once. The maker can never approve their own request, and one person cannot approve two levels." />
      <Feedback state={st} />
      <Card title="Chains">
        <Async q={q}>{(rows) => rows.length === 0 ? <Empty>No chains. Everything runs without approval.</Empty> : (
          <table className="tbl compact" aria-label="Approval chains">
            <thead><tr><th>Chain</th><th>Document type</th><th>Company</th><th>Currency</th><th className="r">From</th><th className="r">Up to</th><th>Steps</th><th>Status</th><th /></tr></thead>
            <tbody>{rows.map((c) => (
              <tr key={c.number}><td className="mono">{c.number}</td><td className="mono">{c.data.docType}</td><td>{c.data.company}</td><td>{c.data.currency}</td>
                <td className="r num">{(c.data.minAmount / 100).toFixed(2)}</td><td className="r num">{c.data.maxAmount == null ? 'no limit' : (c.data.maxAmount / 100).toFixed(2)}</td>
                <td>{c.data.steps.map((s) => <div key={s.level} className="small">{s.level}. <span className="mono">{s.permission}</span> {s.label}</div>)}</td>
                <td><Badge tone={c.status === 'ACTIVE' ? 'green' : 'gray'}>{c.status}</Badge></td>
                <td className="r">{can('workflow.chain.update') && <button className="btn ghost" onClick={() => toggle(c)}>{c.status === 'ACTIVE' ? 'Switch off' : 'Switch on'}</button>}</td></tr>
            ))}</tbody>
          </table>
        )}</Async>
      </Card>
      {can('workflow.chain.update') && (
        <Card title="New chain">
          <form onSubmit={save} className="form-grid" aria-label="New approval chain">
            <label>Document type<input list="chain-doc-types" value={f.docType} onChange={(e) => setF({ ...f, docType: e.target.value })} /><datalist id="chain-doc-types">{DOC_TYPES.map((d) => <option key={d} value={d} />)}</datalist></label>
            <label>Company code (* = any)<input value={f.company} onChange={(e) => setF({ ...f, company: e.target.value })} /></label>
            <label>Currency (* = any)<input value={f.currency} onChange={(e) => setF({ ...f, currency: e.target.value })} /></label>
            <label>Amount from<input className="amt" value={f.min} onChange={(e) => setF({ ...f, min: e.target.value })} /></label>
            <label>Amount up to (blank = no limit)<input className="amt" value={f.max} onChange={(e) => setF({ ...f, max: e.target.value })} /></label>
            <label className="span2">Description<input value={f.description} onChange={(e) => setF({ ...f, description: e.target.value })} /></label>
            <div className="wide">
              <strong>Steps</strong>
              {f.steps.map((s, i) => (
                <div key={i} className="actions">
                  <span>Level {i + 1}</span>
                  <select aria-label={`Permission of level ${i + 1}`} value={s.permission} onChange={(e) => setF({ ...f, steps: f.steps.map((x, j) => (j === i ? { ...x, permission: e.target.value } : x)) })}>
                    <option value="">Select the permission that may approve…</option>
                    {(perms.data ?? []).map((p) => <option key={p.code} value={p.code}>{p.code}</option>)}
                  </select>
                  <input aria-label={`Label of level ${i + 1}`} placeholder="Label" value={s.label} onChange={(e) => setF({ ...f, steps: f.steps.map((x, j) => (j === i ? { ...x, label: e.target.value } : x)) })} />
                </div>
              ))}
              <button type="button" className="btn ghost" onClick={() => setF({ ...f, steps: [...f.steps, { permission: '', label: '' }] })}>Add level</button>
            </div>
            <div className="self-end"><button className="btn primary" disabled={st.busy}>Create chain</button></div>
          </form>
        </Card>
      )}
    </>
  );
}

function chainIn(c) {
  return { docType: c.data.docType, company: c.data.company, currency: c.data.currency, minAmount: c.data.minAmount, maxAmount: c.data.maxAmount ?? null,
    steps: c.data.steps.map((s) => ({ level: s.level, permission: s.permission, label: s.label })), description: c.data.description };
}
