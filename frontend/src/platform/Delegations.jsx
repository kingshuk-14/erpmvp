import { useState } from 'react';
import { Async, Badge, Card, Empty } from '../components/ui.jsx';
import { useQuery } from '../api.js';
import { Feedback, useAction } from '../admin/common.jsx';
import { workflow } from '../docs/docApi.js';
import { delegationState, validateDelegation } from './delegationLogic.js';

const today = () => new Date().toISOString().slice(0, 10);

/** Substitutes: name somebody to decide your approvals while you are away (PLATFORM-024, 050). Takes effect only when the administrator has switched workflow.delegation.enabled on. */
export default function Delegations() {
  const [delegate, setDelegate] = useState('');
  const [fromDate, setFrom] = useState(today());
  const [toDate, setTo] = useState(today());
  const [docType, setDocType] = useState('');
  const [reason, setReason] = useState('');
  const [problems, setProblems] = useState([]);
  const [run, st] = useAction();
  const q = useQuery(workflow.delegations, [st.done]);
  const add = () => {
    const p = validateDelegation({ delegate, fromDate, toDate, docType });
    setProblems(p);
    if (p.length === 0) run(() => workflow.createDelegation({ delegate, fromDate, toDate, docType, reason }), 'Substitute saved.');
  };
  return (
    <Card title="My substitutes">
      <p className="muted small">While a substitute is active they can decide what you could decide, but never their own requests, and never two levels of one request. Every decision records who decided and for whom.</p>
      <div className="form-grid" role="group" aria-label="New substitute">
        <label>Substitute (login)<input value={delegate} onChange={(e) => setDelegate(e.target.value)} aria-label="Substitute" /></label>
        <label>From<input type="date" value={fromDate} onChange={(e) => setFrom(e.target.value)} aria-label="From" /></label>
        <label>To<input type="date" value={toDate} onChange={(e) => setTo(e.target.value)} aria-label="To" /></label>
        <label>Document type (blank = all)<input value={docType} onChange={(e) => setDocType(e.target.value)} aria-label="Document type" placeholder="hcm.LEAVEREQUEST" /></label>
        <label className="span2">Reason<input value={reason} onChange={(e) => setReason(e.target.value)} aria-label="Reason" /></label>
        <div className="self-end"><button className="btn primary" disabled={st.busy} onClick={add}>Add substitute</button></div>
      </div>
      {problems.length > 0 && <div className="alert err" role="alert">{problems.join(' ')}</div>}
      <Feedback state={st} />
      <Async q={q}>{(rows) => rows.length === 0 ? <Empty>No substitutes.</Empty> : (
        <table className="tbl compact" aria-label="Substitutes"><thead><tr><th>Number</th><th>For</th><th>Substitute</th><th>From</th><th>To</th><th>Document type</th><th>State</th><th /></tr></thead>
          <tbody>{rows.map((d) => { const s = delegationState(d, today()); return (
            <tr key={d.number}><td className="mono">{d.number}</td><td>{d.data.delegator}</td><td>{d.data.delegate}</td><td>{d.data.fromDate}</td><td>{d.data.toDate}</td><td className="mono">{d.data.docType}</td>
              <td><Badge tone={s === 'Active' ? 'green' : 'neutral'}>{s}</Badge></td>
              <td className="r">{d.status === 'ACTIVE' && <button className="btn ghost" disabled={st.busy} onClick={() => run(() => workflow.revokeDelegation(d.number), 'Substitute revoked.')}>Revoke</button>}</td></tr>); })}</tbody></table>
      )}</Async>
    </Card>
  );
}
