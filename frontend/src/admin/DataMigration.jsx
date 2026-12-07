import { useEffect, useMemo, useRef, useState } from 'react';
import { Badge, Card, Empty, PageHeader } from '../components/ui.jsx';
import { migration } from '../docs/docApi.js';
import { Feedback, useAction } from './common.jsx';
import { STATUS_TONE, autoMap, batchActions, countsLine, csvHeaders, download, groupImporters, mappingBody, missingRequired } from './migrationLogic.js';

export default function DataMigration() {
  const [importers, setImporters] = useState([]);
  const [code, setCode] = useState('');
  const [text, setText] = useState('');
  const [fileName, setFileName] = useState('');
  const [label, setLabel] = useState('');
  const [onExisting, setOnExisting] = useState('SKIP');
  const [mapping, setMapping] = useState({});
  const [batch, setBatch] = useState(null);
  const [problems, setProblems] = useState([]);
  const [notes, setNotes] = useState([]);
  const [history, setHistory] = useState([]);
  const [mode, setMode] = useState('ALL');
  const [chunk, setChunk] = useState('500');
  const [run, st] = useAction();
  const prevCode = useRef('');

  const imp = importers.find((i) => i.code === code);
  const headers = useMemo(() => csvHeaders(text), [text]);
  const missing = imp ? missingRequired(imp.columns, mapping) : [];

  // the history refreshes quietly: it must not clear the success message of the action that triggered it
  const refresh = async () => { try { setHistory(await migration.batches({ limit: 30 })); } catch { /* the list stays as it was */ } };
  useEffect(() => {
    run(() => migration.importers(), '').then((r) => { if (r) { setImporters(r); const first = groupImporters(r)[0]?.[1][0]; if (first) setCode(first.code); } });
    refresh();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);
  // re-suggest only when the importer or the file's header row changes; choices made by hand survive while their column is still in the file
  const headerKey = headers.join('\u0001');
  useEffect(() => {
    if (!imp) return;
    const suggested = autoMap(imp.columns, headers);
    setMapping((prev) => Object.fromEntries(imp.columns.map((c) => [c.name, prev[c.name] && headers.includes(prev[c.name]) && prevCode.current === code ? prev[c.name] : suggested[c.name]])));
    prevCode.current = code;
  }, [code, headerKey, importers]); // eslint-disable-line react-hooks/exhaustive-deps

  const pick = async (e) => {
    const f = e.target.files?.[0];
    if (!f) return;
    setFileName(f.name);
    setText(await f.text());
  };
  const template = async (examples) => { const f = await run(() => migration.template(code, examples), 'Template downloaded.'); if (f) download(f.filename, f.csv); };
  const show = (r) => { setBatch(r.batch); setProblems(r.problems ?? []); setNotes(r.notes ?? []); };
  const stage = async () => {
    const r = await run(() => migration.stage({ importer: code, csv: text, fileName, label, mapping: mappingBody(mapping), onExisting }), 'File checked. Nothing has been written yet.');
    if (r) { show(r); refresh(); }
  };
  const open = async (id) => {
    const b = await run(() => migration.batch(id), '');
    if (!b) return;
    setCode(b.importer); setBatch(b);
    const rows = await run(() => migration.rows(id, b.invalid > 0 ? 'INVALID' : undefined, 200), '');
    setProblems((rows ?? []).filter((x) => x.errors?.length || b.invalid === 0).slice(0, 200)); setNotes([]);
  };
  const act = async (fn, msg) => { const b = await run(fn, msg); if (b) { setBatch(b.batch ?? b); if (b.problems) setProblems(b.problems); refresh(); } };
  const revalidate = () => act(() => migration.validate(batch.id), 'Checked again.');
  const commit = () => act(() => migration.commit(batch.id, mode, Number(chunk) || 500), 'Committed.');
  const rollback = () => { if (window.confirm(`Roll back batch ${batch.id}? ${imp?.rollback === 'REVERSE' ? 'Posted documents are reversed (the originals stay in the ledger).' : 'The imported records are switched off.'}`)) act(() => migration.rollback(batch.id), 'Rolled back.'); };
  const discard = () => act(() => migration.discard(batch.id), 'Batch discarded.');
  const file = async (kind) => { const f = await run(() => migration[kind](batch.id), ''); if (f) download(f.filename, f.csv); };
  const can = batch ? batchActions(batch, importers.find((i) => i.code === batch.importer)) : {};

  return (
    <>
      <PageHeader title="Data migration" subtitle="Upload a CSV, map its columns, check it, then commit. The check never writes. Importers are listed in the order you should load them." />
      <Feedback state={st} />
      <Card title="1. Choose the data and the file">
        <div className="form-grid">
          <label>Importer
            <select value={code} onChange={(e) => setCode(e.target.value)} aria-label="Importer">
              {groupImporters(importers).map(([module, list]) => (
                <optgroup key={module} label={module.toUpperCase()}>{list.map((i) => <option key={i.code} value={i.code} disabled={!i.allowed}>{i.title}{i.allowed ? '' : ' (no permission)'}</option>)}</optgroup>
              ))}
            </select>
          </label>
          <label>Batch label (optional)<input value={label} onChange={(e) => setLabel(e.target.value)} placeholder="e.g. vendors wave 1" aria-label="Batch label" /></label>
          {imp && <p className="muted small span2">{imp.description}<br />Identifies a row: <span className="mono">{imp.keyColumns.join(' + ')}</span>. Commit: {imp.atomicBatch ? 'one transaction' : 'one transaction or chunks'}. Rollback: {imp.rollback === 'NONE' ? 'not possible' : imp.rollback === 'REVERSE' ? 'by reversal' : 'switches records off'}. Needs <span className="mono">{imp.permission}</span>.</p>}
          <label>CSV file<input type="file" accept=".csv,text/csv,text/plain" onChange={pick} aria-label="CSV file" /></label>
          <label>When a row was already imported
            <select value={onExisting} onChange={(e) => setOnExisting(e.target.value)} aria-label="Existing rows">
              <option value="SKIP">Skip it (safe to re-run)</option><option value="ERROR">Report it as an error</option>
            </select>
          </label>
          <label className="wide">or paste the CSV<textarea rows={6} className="mono" value={text} onChange={(e) => { setText(e.target.value); setFileName('pasted.csv'); }} aria-label="CSV text" /></label>
        </div>
        <div className="actions">
          <button className="btn" disabled={!imp} onClick={() => template(false)}>Download template</button>
          <button className="btn" disabled={!imp} onClick={() => template(true)}>Template with example row</button>
        </div>
      </Card>

      {imp && headers.length > 0 && (
        <Card title="2. Map the columns" right={missing.length ? <Badge tone="red">{missing.length} required column(s) not mapped</Badge> : <Badge tone="green">All required columns mapped</Badge>}>
          <table className="tbl compact" aria-label="Column mapping">
            <thead><tr><th>Importer column</th><th>Required</th><th>Column in your file</th><th>Notes</th></tr></thead>
            <tbody>{imp.columns.map((c) => (
              <tr key={c.name}>
                <td>{c.label} <span className="mono muted">{c.name}</span></td>
                <td>{c.required ? 'Yes' : 'No'}</td>
                <td><select value={mapping[c.name] ?? ''} onChange={(e) => setMapping({ ...mapping, [c.name]: e.target.value })} aria-label={`File column for ${c.name}`}>
                  <option value="">(not in the file)</option>{headers.map((h) => <option key={h} value={h}>{h}</option>)}</select></td>
                <td className="muted small">{c.description}</td>
              </tr>))}</tbody>
          </table>
          <div className="actions"><button className="btn primary" disabled={st.busy || !text.trim() || missing.length > 0} onClick={stage}>Check file (writes nothing)</button></div>
        </Card>
      )}

      {batch && (
        <Card title={`3. Check result: batch ${batch.id}`} right={<Badge tone={STATUS_TONE[batch.status] ?? 'gray'}>{batch.status}</Badge>}>
          <p aria-label="Batch counts">{countsLine(batch)}{batch.label ? ` · ${batch.label}` : ''}</p>
          {batch.lastError && <div className="alert err" role="alert">Last commit attempt failed: {batch.lastError}</div>}
          {notes.map((n) => <p key={n} className="muted small">{n}</p>)}
          {problems.length > 0 ? (
            <table className="tbl compact" aria-label="Problems">
              <thead><tr><th>Row</th><th>Status</th><th>Problems</th><th>Warnings</th></tr></thead>
              <tbody>{problems.map((r) => <tr key={r.row}><td>{r.row}</td><td><Badge tone={r.status === 'INVALID' ? 'red' : 'gray'}>{r.status}</Badge></td><td>{(r.errors ?? []).join('; ')}</td><td>{(r.warnings ?? []).join('; ')}</td></tr>)}</tbody>
            </table>
          ) : <Empty>No problems found in the rows shown.</Empty>}
          <div className="actions">
            <button className="btn" onClick={() => file('errors')}>Download error report</button>
            <button className="btn" onClick={() => file('result')}>Download result file</button>
            {can.canRevalidate && <button className="btn" disabled={st.busy} onClick={revalidate}>Check again</button>}
            {can.canDiscard && <button className="btn" disabled={st.busy} onClick={discard}>Discard batch</button>}
          </div>
          {can.canCommit && (
            <div className="form-grid">
              <label>Commit mode<select value={mode} onChange={(e) => setMode(e.target.value)} aria-label="Commit mode" disabled={imp?.atomicBatch}>
                <option value="ALL">All rows in one transaction</option>{!imp?.atomicBatch && <option value="CHUNK">In chunks (large files)</option>}</select></label>
              {mode === 'CHUNK' && <label>Chunk size<input value={chunk} onChange={(e) => setChunk(e.target.value)} inputMode="numeric" aria-label="Chunk size" /></label>}
              <div className="actions"><button className="btn primary" disabled={st.busy} onClick={commit}>Commit {batch.valid} row(s)</button></div>
            </div>
          )}
          {batch.invalid > 0 && batch.status === 'STAGED' && <p className="muted small">A batch with invalid rows cannot be committed. Correct the file and upload it again, then discard this batch.</p>}
          {can.canRollback && <div className="actions"><button className="btn danger" disabled={st.busy} onClick={rollback}>Roll back this batch</button></div>}
          {can.rollbackBlocked && <p className="muted small">This importer's data cannot be rolled back (see the importer description). Correct it in the owning module.</p>}
        </Card>
      )}

      <Card title="Recent batches" right={<button className="btn" onClick={refresh}>Refresh</button>}>
        {history.length === 0 ? <Empty>No import batches yet.</Empty> : (
          <table className="tbl compact" aria-label="Batches">
            <thead><tr><th>Batch</th><th>Importer</th><th>Status</th><th>Counts</th><th>By</th><th /></tr></thead>
            <tbody>{history.map((b) => (
              <tr key={b.id}><td>{b.id}{b.demo ? ' (demo)' : ''}</td><td>{b.importerTitle}</td><td><Badge tone={STATUS_TONE[b.status] ?? 'gray'}>{b.status}</Badge></td><td>{countsLine(b)}</td><td>{b.createdBy}</td>
                <td><button className="btn small" onClick={() => open(b.id)}>Open</button></td></tr>))}</tbody>
          </table>
        )}
      </Card>
    </>
  );
}
