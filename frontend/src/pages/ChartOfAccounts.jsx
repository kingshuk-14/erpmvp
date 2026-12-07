import { useState } from 'react';
import { api, useQuery } from '../api.js';
import { useView } from '../modules/finance/hooks.jsx';
import { useAuth } from '../platform/Auth.jsx';
import { TYPE_LABELS, accountTypeOf, normalSide } from '../modules/finance/meta.js';
import { FRAMEWORK_IDS, FRAMEWORKS, lineLabel, lineOptionsForType } from '../modules/finance/frameworks.js';
import { PageHeader, Card, Badge, Errors, Async } from '../components/ui.jsx';

export default function ChartOfAccounts() {
  const { company } = useView();
  const { can } = useAuth();
  const q = useQuery(() => api.accounts(company), [company]);
  const [open, setOpen] = useState(false);
  const [form, setForm] = useState({ code: '', name: '', IND_AS: '', US_GAAP: '', reconType: '' });
  const [errors, setErrors] = useState([]);
  const [search, setSearch] = useState('');

  const type = /^[1-5]/.test(form.code) ? accountTypeOf(form.code) : null;
  const match = (a) => !search || `${a.code} ${a.name}`.toLowerCase().includes(search.toLowerCase());

  const submit = async (e) => {
    e.preventDefault();
    try {
      await api.addAccount({ code: form.code, name: form.name, map: { IND_AS: form.IND_AS, US_GAAP: form.US_GAAP }, reconType: form.reconType || null, companyCode: company });
      setForm({ code: '', name: '', IND_AS: '', US_GAAP: '', reconType: '' });
      setErrors([]); setOpen(false);
    } catch (err) { setErrors(err.errors ?? [String(err)]); }
  };

  return (
    <>
      <PageHeader title="Chart of accounts" subtitle="One shared account master; each company code posts only to the accounts assigned to it. Every account maps to a reporting line in both Ind AS (Schedule III) and US GAAP."
        actions={<button className="btn" onClick={() => setOpen(!open)}>{open ? 'Cancel' : 'Add account'}</button>} />
      {open && (
        <Card title="New account">
          <form onSubmit={submit} className="form-grid">
            <label>Code (6 digits)<input value={form.code} onChange={(e) => setForm({ ...form, code: e.target.value })} inputMode="numeric" maxLength={6} /></label>
            <label>Name<input value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} /></label>
            <div className="muted small self-end">{type ? `${TYPE_LABELS[type]} · normal ${normalSide(type) === 'D' ? 'debit' : 'credit'}` : 'Type derives from the first digit'}</div>
            {FRAMEWORK_IDS.map((fw) => (
              <label key={fw}>{FRAMEWORKS[fw].name} reporting line
                <select value={form[fw]} onChange={(e) => setForm({ ...form, [fw]: e.target.value })} disabled={!type}>
                  <option value="">Select…</option>
                  {type && lineOptionsForType(fw, type).map((o) => <option key={o.key} value={o.key}>{o.label}</option>)}
                </select>
              </label>
            ))}
            <label>Reconciliation account
              <select value={form.reconType} onChange={(e) => setForm({ ...form, reconType: e.target.value })} disabled={!type}>
                <option value="">No (normal GL account)</option>
                {type === 'ASSET' && <option value="AR">Yes - customer receivables (AR)</option>}
                {type === 'LIABILITY' && <option value="AP">Yes - vendor payables (AP)</option>}
              </select>
            </label>
            <div className="self-end"><button className="btn primary" type="submit">Create account</button></div>
          </form>
          <Errors errors={errors} />
        </Card>
      )}
      <Async q={q}>
        {(rows) => (
          <Card right={<input className="search" placeholder="Search code or name" value={search} onChange={(e) => setSearch(e.target.value)} aria-label="Search accounts" />}>
            <table className="tbl">
              <thead><tr><th>Code</th><th>Account</th><th>Type</th><th>Normal</th><th>Ind AS line</th><th>US GAAP line</th><th>Company {company}</th></tr></thead>
              <tbody>
                {rows.map((a) => a.group ? (
                  (!search || rows.some((k) => k.parent === a.code && match(k))) && <tr key={a.code} className="group-row"><td className="mono">{a.code}</td><td colSpan={6}>{a.name}</td></tr>
                ) : match(a) && (
                  <tr key={a.code}>
                    <td className="mono">{a.code}</td><td className="indent">{a.name}{!a.active && ' (inactive)'}{a.reconType && <> <Badge tone="brown">{a.reconType} recon</Badge></>}</td>
                    <td><Badge tone="gray">{TYPE_LABELS[a.type]}</Badge></td><td>{normalSide(a.type) === 'D' ? 'Dr' : 'Cr'}</td>
                    <td className="small">{lineLabel('IND_AS', a.map.IND_AS).split(' — ').pop()}</td>
                    <td className="small">{lineLabel('US_GAAP', a.map.US_GAAP).split(' — ').pop()}</td>
                    <td className="small">{a.assigned ? <Badge tone="green">Assigned</Badge> : <Badge tone="gray">Not in this company</Badge>}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </Card>
        )}
      </Async>
    </>
  );
}
