import { useEffect, useState } from 'react';
import { Async, Badge, Card, PageHeader } from '../components/ui.jsx';
import { useQuery } from '../api.js';
import { useAuth } from '../platform/Auth.jsx';
import { iam } from '../platform/platformApi.js';
import { Feedback, useAction } from './common.jsx';

export default function SecurityPolicy() {
  const { can } = useAuth();
  const q = useQuery(iam.securityPolicy, []);
  const [run, st] = useAction();
  const [vals, setVals] = useState({});
  useEffect(() => { if (q.data) setVals(Object.fromEntries(q.data.items.map((i) => [i.key, i.value]))); }, [q.data]);
  const editable = can('iam.policy.update');
  const save = async () => { if ((await run(() => iam.saveSecurityPolicy(vals), 'Security policy saved.')) !== undefined) q.reload?.(); };
  return (
    <>
      <PageHeader title="Security policy" subtitle="Multi-factor authentication and password rules for local accounts. Values marked default are product starting points, not a compliance statement: review them against your own policy." />
      <Feedback state={st} />
      <Async q={q}>{(p) => (
        <Card title="Policy">
          <div className="alert ok" role="note">{p.adminRule} Single-sign-on installations also require the identity provider to assert MFA (amr or acr claim).</div>
          <table className="tbl compact" aria-label="Security policy">
            <thead><tr><th>Setting</th><th>Value</th><th>Product default</th><th /></tr></thead>
            <tbody>{p.items.map((i) => (
              <tr key={i.key}>
                <td><div className="mono">{i.key}</div><div className="small">{i.description}</div></td>
                <td>{i.type === 'boolean'
                  ? <select aria-label={i.key} value={vals[i.key] ?? i.value} disabled={!editable} onChange={(e) => setVals({ ...vals, [i.key]: e.target.value })}><option value="true">On (required for everyone)</option><option value="false">Off (administrators still required)</option></select>
                  : <input aria-label={i.key} type="number" value={vals[i.key] ?? i.value} disabled={!editable} onChange={(e) => setVals({ ...vals, [i.key]: e.target.value })} />}</td>
                <td className="mono">{i.defaultValue}</td>
                <td>{i.isDefault ? <Badge tone="gray">default</Badge> : <Badge tone="maroon">changed</Badge>}</td>
              </tr>
            ))}</tbody>
          </table>
          {editable && <div className="actions"><button className="btn primary" disabled={st.busy} onClick={save}>Save policy</button></div>}
        </Card>
      )}</Async>
    </>
  );
}
