import { useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { http, invalidate, qs, useQuery } from '../api.js';
import { downloadCsv, downloadXlsx } from './csvDownload.js';
import { settings } from './docApi.js';
import { Async, Badge, Card, Empty, Errors, PageHeader } from '../components/ui.jsx';
import DocumentFlow from '../components/DocumentFlow.jsx';
import { useAuth } from '../platform/Auth.jsx';
import { Feedback, useAction } from '../admin/common.jsx';
import { BASES, docs, records } from './docApi.js';
import { FieldInput } from './Inputs.jsx';
import { AmberState, amberOf, reasonOf } from '../components/amber.jsx';
import { availableActions, blankRow, buildBody, canEdit, extraEntries, findType, humanize, showValue, stateFromDoc, statusTone } from './fields.js';

export const useMeta = (module) => useQuery(() => records.meta(module), [module]);

const COMMON = new Set(['companyCode', 'docDate', 'currency']);

/** List of one document type: filter by status and text, columns from the type's fields. */
export function DocList({ module, route, actions }) {
  const { kind: seg } = useParams();
  const { can } = useAuth();
  const meta = useMeta(module);
  const [status, setStatus] = useState('');
  const [q, setQ] = useState('');
  const type = findType(meta.data, seg);
  const api = docs(BASES[module]);
  const list = useQuery(() => (type ? api.list(type.kind, { status, q }) : Promise.resolve(null)), [module, type?.kind, status, q]);
  const views = useQuery(() => settings.list('VIEW'), [module, seg]);
  const myViews = (views.data ?? []).filter((v) => v.data?.screen === `${module}/${seg}`);
  const [viewErr, setViewErr] = useState('');
  const saveView = async () => {
    const name = window.prompt('Name of this view (status and search as they are now):');
    if (!name) return;
    setViewErr('');
    try { await settings.save('VIEW', name.trim(), { screen: `${module}/${seg}`, status, q }, false); } catch (e) { setViewErr(e.errors?.[0] ?? String(e)); }
  };
  const applyView = (id) => { const v = myViews.find((x) => String(x.id) === id); if (v) { setStatus(v.data.status ?? ''); setQ(v.data.q ?? ''); } };
  const removeView = async (id) => { try { await settings.remove(Number(id)); } catch (e) { setViewErr(e.errors?.[0] ?? String(e)); } };
  const exportOn = useQuery(() => http('GET', '/api/records/export-status'), []);
  const [exportErr, setExportErr] = useState('');
  const exportCsv = async () => {
    setExportErr('');
    try { const r = await http('GET', `/api/records/export/${module}/${type.kind}${qs({ status, q })}`); downloadCsv(r.filename, r.csv); }
    catch (e) { setExportErr(e.errors?.[0] ?? String(e)); }
  };
  const exportXlsx = async () => {
    setExportErr('');
    try { const r = await http('GET', `/api/records/export/${module}/${type.kind}${qs({ status, q, format: 'xlsx' })}`); downloadXlsx(r.filename, r.xlsxBase64); }
    catch (e) { setExportErr(e.errors?.[0] ?? String(e)); }
  };
  if (!meta.data) return <Async q={meta}>{() => null}</Async>;
  if (!type) return <Errors title="Unknown document type" errors={[`There is no document type '${seg}' in this module.`]} />;
  const cols = type.fields.filter((f) => !COMMON.has(f.name) && ['PARTNER', 'MATERIAL', 'PLANT', 'ENUM', 'TEXT', 'DOC'].includes(f.type)).slice(0, 3);
  return (
    <>
      <PageHeader title={type.label} subtitle={`${type.statuses.length} statuses: ${type.statuses.join(', ')}`}
        actions={<>{actions?.(type)}{can(type.createPermission) && <Link className="btn primary" to={`${route}/${type.kind.toLowerCase()}/new`}>New {type.label.toLowerCase()}</Link>}</>} />
      <Card>
        <div className="actions">
          <label className="inline"><span className="muted">Status</span>
            <select value={status} onChange={(e) => setStatus(e.target.value)} aria-label="Status filter"><option value="">All</option>{type.statuses.map((s) => <option key={s} value={s}>{s}</option>)}</select></label>
          <label className="inline"><span className="muted">Search</span><input value={q} onChange={(e) => setQ(e.target.value)} aria-label="Search" /></label>
          <label className="inline"><span className="muted">View</span>
            <select value="" onChange={(e) => applyView(e.target.value)} aria-label="Saved views"><option value="">{myViews.length ? 'Choose a saved view' : 'No saved views'}</option>{myViews.map((v) => <option key={v.id} value={v.id}>{v.name}{v.mine ? '' : ' (shared)'}</option>)}</select></label>
          <button className="btn" onClick={saveView}>Save view</button>
          {myViews.some((v) => v.mine) && <button className="btn ghost" onClick={() => { const mine = myViews.filter((v) => v.mine); const id = window.prompt(`Remove which view? ${mine.map((v) => `${v.id}=${v.name}`).join(', ')}`); if (id) removeView(id); }}>Remove view</button>}
          {exportOn.data?.enabled && module !== 'hcm' && <button className="btn" onClick={exportCsv}>Export CSV</button>}
          {exportOn.data?.enabled && module !== 'hcm' && <button className="btn" onClick={exportXlsx}>Export Excel</button>}
        </div>
        {(exportErr || viewErr) && <div className="alert err" role="alert">{exportErr || viewErr}</div>}
        <Async q={list}>{(rows) => rows.length === 0 ? <Empty>No {type.label.toLowerCase()} yet.</Empty> : (
          <table className="tbl compact" aria-label={`${type.label} list`}>
            <thead><tr><th>Number</th><th>Status</th><th>Company</th>{cols.map((c) => <th key={c.name}>{c.label.replace(/\s*\(.*\)/, '')}</th>)}<th>Date</th><th className="r">Amount</th></tr></thead>
            <tbody>{rows.map((d) => (
              <tr key={d.number}>
                <td><Link className="mono" to={`${route}/${type.kind.toLowerCase()}/${encodeURIComponent(d.number)}`}>{d.number}</Link></td>
                <td><Badge tone={statusTone(d.status)}>{d.status}</Badge></td><td>{d.companyCode ?? ''}</td>
                {cols.map((c) => <td key={c.name}>{showValue(c, d.data?.[c.name])}</td>)}
                <td>{d.docDate ?? ''}</td><td className="r num">{d.amount ? `${showValue({ type: 'MONEY' }, d.amount)} ${d.currency ?? ''}` : ''}</td>
              </tr>
            ))}</tbody>
          </table>
        )}</Async>
      </Card>
    </>
  );
}

function FieldGrid({ fields, values, set, moduleId, disabled }) {
  return (
    <div className="form-grid">
      {fields.map((f) => (
        <label key={f.name} className={f.type === 'TEXTAREA' ? 'wide' : ''}>{f.label}{f.required ? ' *' : ''}
          <FieldInput field={f} value={values[f.name]} onChange={(v) => set(f.name, v)} moduleId={moduleId} disabled={disabled} />
        </label>
      ))}
    </div>
  );
}

/** Create or edit a document of any type from its metadata: header fields and (when the type has them) a table of lines. */
export function DocForm({ module, route, defaults }) {
  const { kind: seg, number } = useParams();
  const nav = useNavigate();
  const meta = useMeta(module);
  const type = findType(meta.data, seg);
  const api = docs(BASES[module]);
  const existing = useQuery(() => (type && number ? api.get(type.kind, number) : Promise.resolve(null)), [module, type?.kind, number]);
  const [run, st] = useAction();
  const [form, setForm] = useState(null);
  if (!meta.data) return <Async q={meta}>{() => null}</Async>;
  if (!type) return <Errors title="Unknown document type" errors={[`There is no document type '${seg}' in this module.`]} />;
  if (number && !existing.data) return <Async q={existing}>{() => null}</Async>;
  const state = form ?? (existing.data ? stateFromDoc(type, existing.data) : { header: { ...Object.fromEntries(type.fields.map((f) => [f.name, f.type === 'BOOL' ? false : ''])), ...(defaults?.(type) ?? {}) }, lines: type.lineFields.length ? [blankRow(type.lineFields)] : [] });
  const setH = (k, v) => setForm({ ...state, header: { ...state.header, [k]: v } });
  const setL = (i, k, v) => setForm({ ...state, lines: state.lines.map((r, j) => (j === i ? { ...r, [k]: v } : r)) });
  const save = async (e) => {
    e.preventDefault();
    const body = buildBody(type, state.header, state.lines);
    if (body.errors.length) return run(async () => { throw { errors: body.errors }; });
    const payload = { header: body.header, lines: body.lines, version: existing.data?.version };
    const saved = await run(() => (number ? api.update(type.kind, number, payload) : api.create(type.kind, payload)), `${type.label} saved.`);
    if (saved) nav(`${route}/${type.kind.toLowerCase()}/${encodeURIComponent(saved.number)}`);
  };
  return (
    <>
      <PageHeader title={number ? `Edit ${type.label.toLowerCase()} ${number}` : `New ${type.label.toLowerCase()}`} />
      <Feedback state={st} />
      <form onSubmit={save} aria-label={`${type.label} form`}>
        <Card title="Header"><FieldGrid fields={type.fields} values={state.header} set={setH} moduleId={module} /></Card>
        {type.lineFields.length > 0 && (
          <Card title="Lines" right={<button type="button" className="btn" onClick={() => setForm({ ...state, lines: [...state.lines, blankRow(type.lineFields)] })}>Add line</button>}>
            <table className="tbl compact" aria-label="Lines">
              <thead><tr><th>#</th>{type.lineFields.map((f) => <th key={f.name}>{f.label}{f.required ? ' *' : ''}</th>)}<th /></tr></thead>
              <tbody>{state.lines.map((r, i) => (
                <tr key={i}>
                  <td>{i + 1}</td>
                  {type.lineFields.map((f) => <td key={f.name}><FieldInput field={f} value={r[f.name]} onChange={(v) => setL(i, f.name, v)} moduleId={module} /></td>)}
                  <td><button type="button" className="btn ghost" onClick={() => setForm({ ...state, lines: state.lines.filter((_, j) => j !== i) })} aria-label={`Remove line ${i + 1}`}>Remove</button></td>
                </tr>
              ))}</tbody>
            </table>
          </Card>
        )}
        <div className="actions"><button className="btn primary" disabled={st.busy}>Save</button> <Link className="btn ghost" to={`${route}/${type.kind.toLowerCase()}`}>Cancel</Link></div>
      </form>
    </>
  );
}

const MONEYISH = /(amount|value|price|total|variance|net|tax|gross|cost|clearing|paid)$/i;

/** Header value; an explained amber state (WP-16) when the value is NOT_CONFIGURED / NO_ADAPTER / NOT_TRANSMITTED, with the reason the adapter recorded in `result` when there is one. */
function HeaderValue({ f, doc }) {
  const v = doc.data[f.name], state = amberOf(v);
  if (!state) return showValue(f, v);
  const own = reasonOf(v);
  return <AmberState state={state} reason={own || (typeof doc.data.result === 'string' ? reasonOf(doc.data.result).replace(/^[A-Z_]+:\s*/, '') : '')} />;
}

function ExtraValue({ k, v }) {
  if (amberOf(v)) return <AmberState state={amberOf(v)} reason={reasonOf(v)} />;
  if (typeof v === 'object') return <details><summary className="muted small">{Array.isArray(v) ? `${v.length} entries` : 'details'}</summary><pre className="small">{JSON.stringify(v, null, 2)}</pre></details>;
  if (typeof v === 'number' && MONEYISH.test(k)) return <span className="num">{showValue({ type: 'MONEY' }, v)}</span>;
  return <span>{String(v)}</span>;
}

/** One document: header, lines, results stored by the engine, actions allowed for the user, document flow. `extras(doc, reload)` adds module-specific panels. */
export function DocDetail({ module, route, extras, hideActions = [] }) {
  const { kind: seg, number } = useParams();
  const { can } = useAuth();
  const meta = useMeta(module);
  const type = findType(meta.data, seg);
  const api = docs(BASES[module]);
  const q = useQuery(() => (type ? api.get(type.kind, number) : Promise.resolve(null)), [module, type?.kind, number]);
  const [run, st] = useAction();
  const [open, setOpen] = useState(null);
  const [params, setParams] = useState({});
  if (!meta.data) return <Async q={meta}>{() => null}</Async>;
  if (!type) return <Errors title="Unknown document type" errors={[`There is no document type '${seg}' in this module.`]} />;
  return (
    <Async q={q}>{(doc) => {
      const acts = availableActions(type, doc, can).filter((t) => !hideActions.includes(`${type.kind}.${t.action}`));
      const go = async (t) => {
        const missing = t.params.filter((p) => p.required && !String(params[p.name] ?? '').trim());
        if (missing.length) return run(async () => { throw { errors: missing.map((p) => `${p.label} is required.`) }; });
        const body = buildBody({ fields: t.params, lineFields: [] }, params, []);
        if (body.errors.length) return run(async () => { throw { errors: body.errors }; });
        const r = await run(() => api.act(type.kind, doc.number, t.action, body.header), `${t.label}: done.`);
        if (r) { setOpen(null); setParams({}); }
      };
      return (
        <>
          <PageHeader title={`${type.label} ${doc.number}`} subtitle={<><Badge tone={statusTone(doc.status)}>{doc.status}</Badge> {doc.companyCode && <>company {doc.companyCode} </>}{doc.amount ? <>· <span className="num">{showValue({ type: 'MONEY' }, doc.amount)}</span> {doc.currency}</> : null}</>}
            actions={<>{canEdit(type, doc, can) && <Link className="btn" to={`${route}/${type.kind.toLowerCase()}/${encodeURIComponent(doc.number)}/edit`}>Edit</Link>}<Link className="btn ghost" to={`${route}/${type.kind.toLowerCase()}`}>Back to list</Link></>} />
          <Feedback state={st} />
          {doc.status === 'IN_APPROVAL' && <div className="alert ok" role="status">Waiting for approval. The approver finds it in Approvals; the action runs when the last level approves.</div>}
          {acts.length > 0 && (
            <Card title="Actions">
              <div className="actions">{acts.map((t) => (
                <button key={t.action} className={`btn${open === t.action ? ' primary' : ''}`} disabled={st.busy}
                  onClick={() => (t.params.length ? setOpen(open === t.action ? null : t.action) : go(t))}>{t.label}{t.approval ? ' (needs approval if a chain is set up)' : ''}</button>
              ))}</div>
              {acts.filter((t) => open === t.action).map((t) => (
                <form key={t.action} className="form-grid" aria-label={`${t.label} parameters`} onSubmit={(e) => { e.preventDefault(); go(t); }}>
                  {t.params.map((p) => (
                    <label key={p.name}>{p.label}{p.required ? ' *' : ''}
                      <FieldInput field={p} value={params[p.name] ?? ''} onChange={(v) => setParams({ ...params, [p.name]: v })} moduleId={module} />
                    </label>
                  ))}
                  <div className="self-end"><button className="btn primary" disabled={st.busy}>{t.label}</button></div>
                </form>
              ))}
            </Card>
          )}
          {extras?.(doc, type)}
          <Card title="Header">
            <dl className="kv">{type.fields.filter((f) => doc.data?.[f.name] !== undefined && doc.data?.[f.name] !== '').map((f) => (
              <div key={f.name}><dt>{f.label.replace(/\s*\(.*\)/, '')}</dt><dd><HeaderValue f={f} doc={doc} /></dd></div>
            ))}</dl>
          </Card>
          {type.lineFields.length > 0 && (
            <Card title="Lines">
              <table className="tbl compact" aria-label="Document lines">
                <thead><tr><th>#</th>{type.lineFields.map((f) => <th key={f.name}>{f.label.replace(/\s*\(.*\)/, '')}</th>)}<th className="r">Received</th><th className="r">Invoiced</th></tr></thead>
                <tbody>{(doc.data.lines ?? []).map((l) => (
                  <tr key={l.lineNo}><td>{l.lineNo}</td>{type.lineFields.map((f) => <td key={f.name} className={['MONEY', 'QTY', 'NUMBER'].includes(f.type) ? 'r num' : ''}>{showValue(f, l[f.name])}</td>)}
                    <td className="r num">{l.receivedMilli !== undefined ? l.receivedMilli / 1000 : ''}</td><td className="r num">{l.invoicedMilli !== undefined ? l.invoicedMilli / 1000 : ''}</td></tr>
                ))}</tbody>
              </table>
            </Card>
          )}
          {extraEntries(type, doc).length > 0 && (
            <Card title="Results and references">
              <dl className="kv">{extraEntries(type, doc).map(([k, v]) => <div key={k}><dt>{humanize(k)}</dt><dd><ExtraValue k={k} v={v} /></dd></div>)}</dl>
            </Card>
          )}
          <Card title="Document flow"><DocumentFlow type={type.documentFlowType} id={doc.number} /></Card>
        </>
      );
    }}</Async>
  );
}
