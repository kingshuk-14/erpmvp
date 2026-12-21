import { useState } from 'react';
import { Link, Navigate, Route, Routes, useNavigate } from 'react-router-dom';
import { Async, Badge, Card, Empty, PageHeader, StatTile, TileGrid } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { RequireAuth, useAuth } from '../../platform/Auth.jsx';
import { Feedback, useAction } from '../../admin/common.jsx';
import ModuleShell from '../../docs/ModuleShell.jsx';
import { DocDetail, DocForm, DocList } from '../../docs/DocPages.jsx';
import { BASES, docs, plm } from '../../docs/docApi.js';
import { FieldInput } from '../../docs/Inputs.jsx';
import ModelViewer from '../../components/ModelViewer.jsx';

import { W4_NAV, W4_KIND_NAV, W4_ACTION_NAV } from '../w4/specs.js';
import { w4Routes } from '../w4/pages.jsx';
const W4_ROUTES = w4Routes('plm');

const NAV = [
  ['/plm/bom', 'Bills of material', 'plm.bom.read'],
  ['/plm/routing', 'Routings', 'plm.routing.read'],
  ['/plm/change', 'Engineering changes', 'plm.change.read'],
  ['/plm/changereq', 'Change requests', 'plm.changereq.read'],
  ['/plm/baseline', 'Design baselines', 'plm.baseline.read'],
  ['/plm/varfamily', 'Product families', 'plm.varfamily.read'],
  ['/plm/effectivity', 'Effectivity', 'plm.effectivity.read'],
  ['/plm/where-used', 'Where-used', 'plm.whereused.read'],
  ['/plm/document', 'Documents and models', 'plm.document.read'],
  ['/plm/mbomxform', 'EBOM to MBOM', 'plm.mbomxform.read'],
  ['/plm/stdpart', 'Standard parts', 'plm.stdpart.read'],
  ['/plm/requirement', 'Requirements', 'plm.requirement.read'],
  ['/plm/tracelink', 'Traceability links', 'plm.tracelink.read'],
  ['/plm/traceability', 'Traceability matrix', 'plm.requirement.read'],
  ['/plm/bomxtract', 'BOM extractions', 'plm.bomxtract.read'],
  ['/plm/gendesign', 'Generative design', 'plm.gendesign.read'],
  ['/plm/asbuilt', 'As-built records', 'plm.asbuilt.read'],
  ['/plm/asbuilt-capture', 'Capture as-built', 'plm.asbuilt.capture'],
  ['/plm/product-record', 'Product record', 'plm.asbuilt.read'],
  ...W4_NAV.plm.map(([p, l, perm]) => [p, l, perm]),
  ...(W4_ACTION_NAV.plm ?? []).map(([p, l, perm]) => [p, l, perm]),
  ...W4_KIND_NAV.plm,
];
const R = '/plm';
const dapi = docs(BASES.plm);

function WhereUsed() {
  const [component, setComponent] = useState('');
  const [rows, setRows] = useState(null);
  const [run, st] = useAction();
  const f = { name: 'component', label: 'Component', type: 'MATERIAL', required: true, options: [] };
  return (
    <>
      <PageHeader title="Where-used" subtitle="Every bill of material version that contains a component, released or not." />
      <Feedback state={st} />
      <Card>
        <form className="form-grid" aria-label="Where-used lookup" onSubmit={async (e) => { e.preventDefault(); setRows(await run(() => plm.whereUsed(component), 'Loaded.')); }}>
          <label>Component *<FieldInput field={f} value={component} onChange={setComponent} moduleId="plm" /></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy || !component}>Show</button></div>
        </form>
      </Card>
      {rows && <Card title={`${rows.length} bill(s) of material`}>{rows.length === 0 ? <Empty>This material is not used in any bill of material.</Empty> : (
        <table className="tbl compact" aria-label="Where-used result"><thead><tr><th>BOM</th><th>Product</th><th>Plant</th><th>Version</th><th>Status</th><th>Valid from</th></tr></thead>
          <tbody>{rows.map((r) => <tr key={r.bom}><td><Link className="mono" to={`${R}/bom/${r.bom}`}>{r.bom}</Link></td><td className="mono">{r.product}</td><td>{r.plant}</td><td>{r.version}</td><td>{r.status}</td><td className="mono">{r.validFrom}</td></tr>)}</tbody></table>
      )}</Card>}
    </>
  );
}

function ChangeExtras({ doc }) {
  const { can } = useAuth();
  const nav = useNavigate();
  const [run, st] = useAction();
  const q = useQuery(() => (can('plm.impact.read') ? plm.impact(doc.number) : Promise.resolve(null)), [doc.number, doc.version]);
  return (
    <>
      {can('plm.impact.read') && (
        <Card title="Impact analysis">
          <p className="muted small">Open documents that use the product or the components of the new bill of material. A section that is not available to you is reported, not hidden.</p>
          <Async q={q}>{(r) => r && r.sections.map((s) => (
            <div key={s.title}>
              <h4>{s.title}</h4>
              {s.unavailable ? <p className="muted small">{s.unavailable}</p> : s.rows.length === 0 ? <p className="muted small">None.</p> : (
                <table className="tbl compact" aria-label={s.title}><thead><tr><th>Document</th><th>Status</th><th>Material</th></tr></thead><tbody>{s.rows.map((x) => <tr key={x.number}><td className="mono">{x.number}</td><td>{x.status}</td><td className="mono">{x.material}</td></tr>)}</tbody></table>
              )}
            </div>
          ))}</Async>
        </Card>
      )}
      {can('plm.flow.create') && doc.status === 'APPROVED' && (
        <Card title="Implement the change">
          <Feedback state={st} />
          <p className="muted small">Releases the new BOM and/or routing this change names (the previous version becomes obsolete the day before) and marks the change implemented.</p>
          <button className="btn primary" disabled={st.busy} onClick={async () => { const r = await run(() => plm.implement(doc.number), 'Change implemented.'); if (r) nav(`${R}/change/${r.number}`); }}>Implement</button>
        </Card>
      )}
    </>
  );
}

function ChangeRequestExtras({ doc }) {
  const { can } = useAuth();
  const nav = useNavigate();
  const [run, st] = useAction();
  if (doc.status === 'CONVERTED' && doc.data.change) return <Card title="Engineering change"><p>Converted to <Link to={`${R}/change/${doc.data.change}`}>{doc.data.change}</Link>.</p></Card>;
  if (doc.status !== 'ACCEPTED' || !can('plm.changereq.convert')) return null;
  return (
    <Card title="Convert to an engineering change">
      <Feedback state={st} />
      <p className="muted small">Creates the engineering change from this request. Name the new BOM or routing on the change before submitting it.</p>
      <button className="btn primary" disabled={st.busy} onClick={async () => { const r = await run(() => plm.convertRequest(doc.number), 'Engineering change created.'); if (r) nav(`${R}/change/${r.number}`); }}>Convert</button>
    </Card>
  );
}

function BaselineExtras({ doc }) {
  const { can } = useAuth();
  const [against, setAgainst] = useState('CURRENT');
  const [run, st] = useAction();
  const [diff, setDiff] = useState(null);
  const snap = doc.data.snapshot ?? {};
  const comps = snap.bom?.components ?? [];
  const rows = (title, items, cols) => items.length === 0 ? null : (
    <table className="tbl compact" aria-label={title}><caption>{title}</caption><tbody>{items.map((x, i) => <tr key={i}>{cols(x).map((c, j) => <td key={j}>{c}</td>)}</tr>)}</tbody></table>
  );
  return (
    <>
      <Card title="Frozen structure">
        <p className="muted small">Frozen on {doc.data.frozenOn}. BOM {snap.bom?.number} version {snap.bom?.version}{snap.routing ? `, routing ${snap.routing.number} version ${snap.routing.version}` : ', no routing'}.</p>
        <table className="tbl compact" aria-label="Frozen components"><thead><tr><th>Component</th><th className="r">Quantity</th><th>Unit</th></tr></thead><tbody>{comps.map((c) => <tr key={c.component}><td className="mono">{c.component}</td><td className="r num">{c.qtyMilli / 1000}</td><td>{c.uom}</td></tr>)}</tbody></table>
        {doc.data.supersededBy && <p className="muted small">Superseded by change {doc.data.supersededBy}.</p>}
      </Card>
      {can('plm.baseline.compare') && (
        <Card title="Compare">
          <Feedback state={st} />
          <label className="inline"><span className="muted">With baseline number, or CURRENT for the structure released today</span><input aria-label="Compare with" value={against} onChange={(e) => setAgainst(e.target.value)} /></label>{' '}
          <button className="btn" disabled={st.busy} onClick={async () => { const r = await run(() => plm.compareBaseline(doc.number, against), 'Compared.'); if (r) setDiff(r); }}>Compare</button>
          {diff && (
            <div aria-label="Baseline comparison">
              <p role="status">{diff.identical ? `Identical to ${diff.against}.` : `Differences against ${diff.against}.`}</p>
              {rows('Components added', diff.componentsAdded, (x) => [x.component, x.qtyMilli / 1000])}
              {rows('Components removed', diff.componentsRemoved, (x) => [x.component, x.qtyMilli / 1000])}
              {rows('Components changed', diff.componentsChanged, (x) => [x.component, `${x.fromQtyMilli / 1000} to ${x.toQtyMilli / 1000}`])}
              {rows('Operations added', diff.operationsAdded, (x) => [x.no, x.workCentre])}
              {rows('Operations removed', diff.operationsRemoved, (x) => [x.no])}
              {rows('Operations changed', diff.operationsChanged, (x) => [x.no, `${x.fromWorkCentre} to ${x.toWorkCentre}`, `${x.fromRunMinutesMilli / 1000} to ${x.toRunMinutesMilli / 1000} min`])}
            </div>
          )}
        </Card>
      )}
    </>
  );
}

function FamilyExtras({ doc }) {
  const { can } = useAuth();
  const [run, st] = useAction();
  const [sel, setSel] = useState({});
  const [result, setResult] = useState(null);
  const [v, setV] = useState({ material: '', version: '1', validFrom: new Date().toISOString().slice(0, 10) });
  const opts = useQuery(() => (doc.status === 'ACTIVE' && can('plm.varfamily.configure') ? plm.familyOptions(doc.number) : Promise.resolve(null)), [doc.number, doc.status]);
  const vars = useQuery(() => (can('plm.varfamily.configure') ? plm.variants(doc.number) : Promise.resolve([])), [doc.number, result?.created]);
  if (!can('plm.varfamily.configure')) return null;
  return (
    <Card title="Configure a variant">
      <Feedback state={st} />
      {doc.status !== 'ACTIVE' ? <p className="muted small">Activate the family to configure variants.</p> : (
        <Async q={opts}>{(o) => o && (
          <>
            {Object.entries(o.options).map(([ch, values]) => (
              <label key={ch} className="inline"><span className="muted">{ch}</span>
                <select aria-label={ch} value={sel[ch] ?? ''} onChange={(e) => setSel({ ...sel, [ch]: e.target.value })}><option value="">Choose</option>{values.map((x) => <option key={x} value={x}>{x}</option>)}</select>{' '}
              </label>
            ))}
            <p><button className="btn" disabled={st.busy} onClick={async () => { const r = await run(() => plm.resolveFamily(doc.number, { selections: sel }), 'Configuration resolved.'); if (r) setResult(r); }}>Resolve the bill of material</button></p>
            {result && result.components && (
              <>
                <table className="tbl compact" aria-label="Resolved components"><thead><tr><th>Component</th><th className="r">Quantity</th><th>Unit</th></tr></thead><tbody>{result.components.map((c) => <tr key={c.component}><td className="mono">{c.component}</td><td className="r num">{String(c.qty)}</td><td>{c.uom}</td></tr>)}</tbody></table>
                <p className="muted small">Base BOM {result.baseBom} (version {result.baseVersion}); applied: {result.applied.join(', ') || 'no changes'}.</p>
                <div className="form-grid">
                  <label>Variant material *<input aria-label="Variant material" value={v.material} onChange={(e) => setV({ ...v, material: e.target.value })} /></label>
                  <label>Version *<input aria-label="Variant version" value={v.version} onChange={(e) => setV({ ...v, version: e.target.value })} /></label>
                  <label>Valid from *<input type="date" aria-label="Variant valid from" value={v.validFrom} onChange={(e) => setV({ ...v, validFrom: e.target.value })} /></label>
                  <div className="self-end"><button className="btn primary" disabled={st.busy} onClick={async () => { const r = await run(() => plm.variantBom(doc.number, { selections: sel, ...v }), 'Draft BOM created.'); if (r) setResult({ ...result, created: r.number }); }}>Create the draft BOM</button></div>
                </div>
              </>
            )}
          </>
        )}</Async>
      )}
      <Async q={vars}>{(rows) => rows.length === 0 ? null : (
        <table className="tbl compact" aria-label="Variants"><caption>Variants created</caption><thead><tr><th>BOM</th><th>Material</th><th>Version</th><th>Status</th></tr></thead><tbody>{rows.map((x) => <tr key={x.bom}><td><Link to={`${R}/bom/${x.bom}`}>{x.bom}</Link></td><td className="mono">{x.material}</td><td>{x.version}</td><td>{x.status}</td></tr>)}</tbody></table>
      )}</Async>
    </Card>
  );
}

function Effectivity() {
  const [f, setF] = useState({ material: '', plant: '1010', serial: '', lot: '', date: new Date().toISOString().slice(0, 10) });
  const [run, st] = useAction();
  const [r, setR] = useState(null);
  const mat = { name: 'material', label: 'Product', type: 'MATERIAL', required: true, options: [] };
  return (
    <>
      <PageHeader title="Effectivity" subtitle="Which bill of material version applies to one unit: by date, serial number or lot. Planning keeps using the version valid by date." />
      <Feedback state={st} />
      <Card>
        <form className="form-grid" aria-label="Effectivity lookup" onSubmit={async (e) => { e.preventDefault(); const x = await run(() => plm.effectivity(f), 'Found.'); if (x) setR(x); }}>
          <label>Product *<FieldInput field={mat} value={f.material} onChange={(v) => setF({ ...f, material: v })} moduleId="plm" /></label>
          <label>Plant *<input aria-label="Plant" value={f.plant} onChange={(e) => setF({ ...f, plant: e.target.value })} /></label>
          <label>Serial number<input aria-label="Serial number" value={f.serial} onChange={(e) => setF({ ...f, serial: e.target.value })} /></label>
          <label>Lot or batch<input aria-label="Lot" value={f.lot} onChange={(e) => setF({ ...f, lot: e.target.value })} /></label>
          <label>Date<input type="date" aria-label="Date" value={f.date} onChange={(e) => setF({ ...f, date: e.target.value })} /></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy}>Look up</button></div>
        </form>
        {r && <p role="status">BOM <Link to={`${R}/bom/${r.bom}`}>{r.bom}</Link> version <strong>{r.version}</strong>. {r.reason}</p>}
      </Card>
    </>
  );
}

const toB64 = (buf) => { let s = ''; const b = new Uint8Array(buf); for (let i = 0; i < b.length; i += 0x8000) s += String.fromCharCode(...b.subarray(i, i + 0x8000)); return btoa(s); };
const short = (h) => (h ? `${h.slice(0, 12)}…` : '');
const list = (v) => (Array.isArray(v) ? v : []);
const stateTone = (s) => ({ VERIFIED: 'green', IN_VERIFICATION: 'amber', DESIGNED: 'amber', UNCOVERED: 'red', WITHDRAWN: 'gray' }[s] ?? 'gray');

function DocumentExtras({ doc }) {
  const { can } = useAuth();
  const [viewing, setViewing] = useState(null);
  const [run, st] = useAction();
  const [file, setFile] = useState(null);
  const [note, setNote] = useState('');
  const [verify, setVerify] = useState(null);
  const [cmp, setCmp] = useState(null);
  const [pair, setPair] = useState({ from: 'A', to: 'B' });
  const revs = list(doc.data.revisions), marks = list(doc.data.markups), sigs = list(doc.data.signatures);
  const upload = async () => {
    const buf = await file.arrayBuffer();
    await run(() => dapi.act('DOCUMENT', doc.number, 'add_revision', { fileName: file.name, encoding: 'BASE64', content: toB64(buf), note }), `Revision added from ${file.name}.`);
    setFile(null); setNote('');
  };
  const download = async (rev) => {
    const c = await run(() => plm.docContent(doc.number, rev), `Revision ${rev} read back with its hash checked.`);
    if (!c) return;
    const bytes = Uint8Array.from(atob(c.content), (ch) => ch.charCodeAt(0));
    const a = document.createElement('a'); a.href = URL.createObjectURL(new Blob([bytes])); a.download = c.fileName; a.click();
  };
  return (
    <>
      <Feedback state={st} />
      <Card title={`Revisions (${revs.length}); effective: ${doc.data.effectiveRev ?? 'none yet'}`}>
        {revs.length === 0 ? <Empty>No file yet. Add the first revision below.</Empty> : (
          <table className="tbl compact" aria-label="Revisions"><thead><tr><th>Rev</th><th>File</th><th>Format</th><th className="r">Bytes</th><th>SHA-256</th><th>Status</th><th>Viewer</th><th>By</th><th>Metadata</th><th /></tr></thead>
            <tbody>{revs.map((r) => (
              <tr key={r.rev}><td className="mono">{r.rev}</td><td>{r.fileName}{r.note ? <div className="muted small">{r.note}</div> : null}</td><td>{r.format}</td><td className="r num">{r.size}</td><td className="mono" title={r.sha256}>{short(r.sha256)}</td>
                <td><Badge tone={r.status === 'EFFECTIVE' ? 'green' : r.status === 'WORKING' ? 'amber' : 'gray'}>{r.status}</Badge></td><td title={r.previewMessage}>{r.preview}</td><td>{r.author}</td>
                <td><details><summary className="muted small">{Object.keys(r.metadata ?? {}).length} entries</summary><pre className="small">{JSON.stringify(r.metadata, null, 2)}</pre></details></td>
                <td><button className="btn ghost" aria-label={`View revision ${r.rev}`} onClick={() => setViewing(r.rev)}>View</button> <button className="btn ghost" disabled={st.busy} aria-label={`Download revision ${r.rev}`} onClick={() => download(r.rev)}>Download</button></td></tr>
            ))}</tbody></table>
        )}
        {viewing && <ModelViewer document={doc.number} rev={viewing} onClose={() => setViewing(null)} />}
        {revs.length > 1 && (
          <form className="form-grid" aria-label="Compare revisions" onSubmit={async (e) => { e.preventDefault(); setCmp(await run(() => plm.docCompare(doc.number, pair.from, pair.to), 'Compared.')); }}>
            <label>From revision<select value={pair.from} onChange={(e) => setPair({ ...pair, from: e.target.value })}>{revs.map((r) => <option key={r.rev}>{r.rev}</option>)}</select></label>
            <label>To revision<select value={pair.to} onChange={(e) => setPair({ ...pair, to: e.target.value })}>{revs.map((r) => <option key={r.rev}>{r.rev}</option>)}</select></label>
            <div className="self-end"><button className="btn">Compare</button></div>
          </form>
        )}
        {cmp && <div role="status" aria-label="Comparison result" className="small">Revision {cmp.from} to {cmp.to}: {cmp.sameContent ? 'same content' : `size ${cmp.sizeFrom} to ${cmp.sizeTo} bytes`}{cmp.linesAdded !== undefined ? `; ${cmp.linesAdded} lines added, ${cmp.linesRemoved} removed` : ''}; {cmp.metadataChanges.length} metadata change(s){cmp.metadataChanges.length ? `: ${cmp.metadataChanges.map((c) => `${c.field} ${c.from} to ${c.to}`).join('; ')}` : ''}.</div>}
      </Card>
      {doc.status === 'DRAFT' && can('plm.document.revise') && (
        <Card title="Add a revision">
          <p className="muted small">Neutral formats (STEP, IGES, DXF, PDF) are checked and their metadata read; native CAD files are stored unread. The file is hashed and kept in the vault.</p>
          <form className="form-grid" aria-label="Add revision" onSubmit={(e) => { e.preventDefault(); upload(); }}>
            <label>File *<input type="file" aria-label="File to upload" onChange={(e) => setFile(e.target.files?.[0] ?? null)} /></label>
            <label>What changed<input value={note} onChange={(e) => setNote(e.target.value)} /></label>
            <div className="self-end"><button className="btn primary" disabled={st.busy || !file}>Add revision</button></div>
          </form>
        </Card>
      )}
      {revs.length > 0 && can('plm.bomxtract.extract') && <ExtractCard doc={doc} />}
      <Card title={`Markups and redlines (${marks.length})`}>
        {marks.length === 0 ? <Empty>No markups.</Empty> : (
          <table className="tbl compact" aria-label="Markups"><thead><tr><th>#</th><th>Rev</th><th>Kind</th><th>Where</th><th>Text</th><th>By</th><th>Status</th><th>Resolution</th></tr></thead>
            <tbody>{marks.map((m) => <tr key={m.no}><td>{m.no}</td><td>{m.rev}</td><td>{m.kind}</td><td>{m.page ? `p.${m.page} ` : ''}{m.region}</td><td>{m.text}</td><td>{m.by}</td><td><Badge tone={m.status === 'OPEN' ? 'amber' : m.status === 'ACCEPTED' ? 'green' : 'gray'}>{m.status}</Badge></td><td>{m.resolution}</td></tr>)}</tbody></table>
        )}
      </Card>
      <Card title={`E-signatures (${sigs.length})`} right={sigs.length > 0 && <button className="btn" disabled={st.busy} onClick={async () => setVerify(await run(() => plm.docVerify(doc.number), 'Signatures verified.'))}>Verify signatures</button>}>
        <p className="muted small">A signature is a click-to-sign record bound to a SHA-256 digest of the revision. It is not a qualified electronic signature (approvals A-22, A-26).</p>
        {sigs.length === 0 ? <Empty>Not signed yet.</Empty> : (
          <table className="tbl compact" aria-label="Signatures"><thead><tr><th>Rev</th><th>Meaning</th><th>Signer</th><th>Typed name</th><th>When</th><th>Digest</th></tr></thead>
            <tbody>{sigs.map((s, i) => <tr key={i}><td>{s.rev}</td><td>{s.meaning}</td><td>{s.by}</td><td>{s.typedName}</td><td className="mono">{String(s.at).slice(0, 19)}</td><td className="mono" title={s.digest}>{short(s.digest)}</td></tr>)}</tbody></table>
        )}
        {verify && <div role="status" aria-label="Signature check" className={`alert ${verify.allValid ? 'ok' : 'err'}`}>{verify.allValid ? 'Every signature is valid: the stored file and the signed digest match.' : `A signature is no longer valid: ${verify.signatures.filter((x) => !x.valid).map((x) => `revision ${x.rev} (${x.reason})`).join('; ')}.`}</div>}
      </Card>
      <Card title="History"><ul className="small">{list(doc.data.history).map((h, i) => <li key={i}><span className="mono">{String(h.at).slice(0, 19)}</span> {h.event} by {h.by} {h.text}</li>)}</ul></Card>
    </>
  );
}

function MbomExtras({ doc }) {
  const { can } = useAuth();
  const nav = useNavigate();
  const [run, st] = useAction();
  const [comment, setComment] = useState('');
  const gates = list(doc.data.gates), devs = list(doc.data.deviations);
  const next = gates.find((g) => g.status === 'PENDING');
  const allOk = gates.length > 0 && gates.every((g) => g.status === 'APPROVED');
  const decide = async (action) => { await run(() => dapi.act('MBOMXFORM', doc.number, action, { gate: next.gate, comment }), action === 'approve_gate' ? `Gate ${next.gate} approved.` : `Gate ${next.gate} rejected.`); setComment(''); };
  return (
    <>
      <Feedback state={st} />
      <Card title={`Deviations from the EBOM (${devs.length})`}>
        {devs.length === 0 ? <Empty>The manufacturing BOM is identical to the engineering BOM.</Empty> : (
          <table className="tbl compact" aria-label="Deviations"><thead><tr><th>Component</th><th>Deviation</th><th>Reason</th></tr></thead>
            <tbody>{devs.map((d) => <tr key={`${d.component}${d.type}`}><td className="mono">{d.component}</td><td><Badge tone={d.type === 'REMOVED' ? 'red' : 'amber'}>{d.type}</Badge></td><td>{d.reason || <span className="muted">missing</span>}</td></tr>)}</tbody></table>
        )}
      </Card>
      {gates.length > 0 && (
        <Card title="Review gates (in order)">
          <table className="tbl compact" aria-label="Review gates"><thead><tr><th>Gate</th><th>Status</th><th>Reviewer</th><th>Comment</th></tr></thead>
            <tbody>{gates.map((g) => <tr key={g.gate}><td>{g.gate}</td><td><Badge tone={g.status === 'APPROVED' ? 'green' : g.status === 'REJECTED' ? 'red' : 'amber'}>{g.status}</Badge></td><td>{g.by}</td><td>{g.comment}</td></tr>)}</tbody></table>
          {doc.status === 'IN_REVIEW' && next && can('plm.mbomxform.review') && (
            <form className="form-grid" aria-label="Decide gate" onSubmit={(e) => e.preventDefault()}>
              <label>Comment for gate {next.gate}<input value={comment} onChange={(e) => setComment(e.target.value)} /></label>
              <div className="self-end"><button className="btn primary" disabled={st.busy} onClick={() => decide('approve_gate')}>Approve gate {next.gate}</button> <button className="btn" disabled={st.busy || !comment} onClick={() => decide('reject_gate')}>Reject gate</button></div>
            </form>
          )}
        </Card>
      )}
      {doc.status === 'IN_REVIEW' && allOk && can('plm.mbomxform.publish') && (
        <Card title="Publish"><p className="muted small">Every gate is approved. This creates the manufacturing BOM as a draft; it is released through the normal BOM release.</p>
          <button className="btn primary" disabled={st.busy} onClick={async () => { const r = await run(() => plm.publishMbom(doc.number), 'Manufacturing BOM created and transformation published.'); if (r) nav(`${R}/mbomxform/${r.number}`); }}>Create and publish the manufacturing BOM</button></Card>
      )}
      {doc.data.mbom && <p>Manufacturing BOM: <Link className="mono" to={`${R}/bom/${doc.data.mbom}`}>{doc.data.mbom}</Link></p>}
    </>
  );
}

function StdPartExtras({ doc }) {
  const q = useQuery(() => plm.stdUsage(doc.number), [doc.number, doc.version]);
  return (
    <Card title="Where this part is used">
      <Async q={q}>{(u) => (
        <>
          <p className="small" role="status">{u.bomCount} BOM(s) of {u.productCount} product(s). Permitted families: {u.permittedFamilies.length ? u.permittedFamilies.join(', ') : 'all'}. By family: {Object.entries(u.byFamily).map(([f, n]) => `${f} ${n}`).join(', ') || 'none'}.</p>
          {u.boms.length > 0 && <table className="tbl compact" aria-label="Part usage"><thead><tr><th>BOM</th><th>Product</th><th>Family</th><th>Status</th></tr></thead><tbody>{u.boms.map((b) => <tr key={b.bom}><td><Link className="mono" to={`${R}/bom/${b.bom}`}>{b.bom}</Link></td><td className="mono">{b.product}</td><td>{b.family}</td><td>{b.status}</td></tr>)}</tbody></table>}
        </>
      )}</Async>
    </Card>
  );
}

function RequirementExtras({ doc }) {
  const { can } = useAuth();
  const [run, st] = useAction();
  const [f, setF] = useState({ role: 'DESIGN', module: 'plm', docKind: 'BOM', docNumber: '', note: '' });
  if (!can('plm.tracelink.create') || doc.status === 'WITHDRAWN') return null;
  return (
    <Card title="Trace this requirement">
      <Feedback state={st} />
      <form className="form-grid" aria-label="Add trace link" onSubmit={async (e) => { e.preventDefault(); await run(() => dapi.create('TRACELINK', { header: { requirement: doc.number, ...f }, lines: [] }), 'Link added.'); setF({ ...f, docNumber: '' }); }}>
        <label>Links to<select value={f.role} onChange={(e) => setF({ ...f, role: e.target.value })}><option>DESIGN</option><option>EVIDENCE</option></select></label>
        <label>Module<select value={f.module} onChange={(e) => setF({ ...f, module: e.target.value })}>{['plm', 'pp', 'qm', 'mm', 'sd', 'wm'].map((m) => <option key={m}>{m}</option>)}</select></label>
        <label>Document type *<input value={f.docKind} onChange={(e) => setF({ ...f, docKind: e.target.value })} /></label>
        <label>Document number *<input value={f.docNumber} onChange={(e) => setF({ ...f, docNumber: e.target.value })} /></label>
        <div className="self-end"><button className="btn primary" disabled={st.busy || !f.docNumber}>Add link</button></div>
      </form>
    </Card>
  );
}

function AsBuiltExtras({ doc }) {
  const [run, st] = useAction();
  const [chk, setChk] = useState(null);
  const devs = list(doc.data.deviations), att = list(doc.data.attachments);
  return (
    <>
      <Feedback state={st} />
      <Card title={`Deviations from the as-designed BOM (${devs.length})`}>
        {devs.length === 0 ? <Empty>No deviation: the components match the BOM.</Empty> : (
          <table className="tbl compact" aria-label="As-built deviations"><thead><tr><th>Component</th><th>Type</th><th className="r">Designed</th><th className="r">Actual</th><th>Disposition</th><th>Reason</th></tr></thead>
            <tbody>{devs.map((d) => <tr key={`${d.component}${d.type}`}><td className="mono">{d.component}</td><td>{d.type}</td><td className="r num">{d.designQtyMilli / 1000}</td><td className="r num">{d.actualQtyMilli / 1000}</td><td>{d.disposition || <Badge tone="amber">open</Badge>}</td><td>{d.reason}</td></tr>)}</tbody></table>
        )}
      </Card>
      <Card title={`Attached documents (${att.length})`}>
        {att.length === 0 ? <Empty>None.</Empty> : <ul className="small">{att.map((a, i) => <li key={i}><span className="mono">{a.module} {a.kind} {a.number}</span> {a.note}</li>)}</ul>}
      </Card>
      {doc.data.seal && (
        <Card title="Seal" right={<button className="btn" disabled={st.busy} onClick={async () => setChk(await run(() => plm.asBuiltVerify(doc.number), 'Seal checked.'))}>Verify seal</button>}>
          <p className="small">Sealed by {doc.data.seal.by} at <span className="mono">{String(doc.data.seal.at).slice(0, 19)}</span>; hash <span className="mono" title={doc.data.seal.hash}>{short(doc.data.seal.hash)}</span>.</p>
          {chk && <div role="status" aria-label="Seal check" className={`alert ${chk.valid ? 'ok' : 'err'}`}>{chk.valid ? 'The record still matches its seal.' : `The record no longer matches its seal: ${chk.reason}.`}</div>}
        </Card>
      )}
    </>
  );
}

function Traceability() {
  const [source, setSource] = useState('');
  const q = useQuery(() => plm.traceability({ source, status: 'APPROVED' }), [source]);
  return (
    <>
      <PageHeader title="Requirements traceability matrix" subtitle="Approved requirements, the design elements that satisfy them and the test evidence that proves them. Status is read live from the linked documents." />
      <Card><label>Source<select value={source} onChange={(e) => setSource(e.target.value)} aria-label="Source filter"><option value="">All</option><option>CUSTOMER</option><option>REGULATORY</option><option>INTERNAL</option></select></label></Card>
      <Async q={q}>{(m) => (
        <>
          <TileGrid kind="stat" role="group" aria-label="Key figures"><StatTile label="Requirements" value={m.activeRequirements} /><StatTile label="Design coverage" value={`${m.designCoveragePct}%`} /><StatTile label="Verified" value={`${m.verifiedPct}%`} /></TileGrid>
          <Card title="Matrix">{m.rows.length === 0 ? <Empty>No approved requirement.</Empty> : (
            <table className="tbl compact" aria-label="Traceability matrix"><thead><tr><th>Requirement</th><th>Source</th><th>Priority</th><th>State</th><th>Design elements</th><th>Test evidence</th><th>Gaps</th></tr></thead>
              <tbody>{m.rows.map((r) => (
                <tr key={r.requirement}><td><Link className="mono" to={`${R}/requirement/${r.requirement}`}>{r.requirement}</Link><div>{r.title}</div></td><td>{r.source}</td><td>{r.priority}</td><td><Badge tone={stateTone(r.state)}>{r.state}</Badge></td>
                  <td>{r.design.map((d) => <div key={d.link} className="small"><span className="mono">{d.kind} {d.number}</span> {d.status}</div>)}</td>
                  <td>{r.evidence.map((d) => <div key={d.link} className="small"><span className="mono">{d.kind} {d.number}</span> {d.status} {d.passing ? '(passing)' : ''}</div>)}</td>
                  <td className="small">{r.gaps.join(' ')}</td></tr>
              ))}</tbody></table>
          )}</Card>
        </>
      )}</Async>
    </>
  );
}

function CaptureAsBuilt() {
  const nav = useNavigate();
  const [run, st] = useAction();
  const [f, setF] = useState({ order: '', serial: '', batch: '', qty: '' });
  return (
    <>
      <PageHeader title="Capture an as-built record" subtitle="Starts from the components issued to a production order and compares them with the BOM the order used." />
      <Feedback state={st} />
      <Card>
        <form className="form-grid" aria-label="Capture as-built" onSubmit={async (e) => { e.preventDefault(); const r = await run(() => plm.asBuiltFromOrder(f), 'As-built record created.'); if (r) nav(`${R}/asbuilt/${r.number}`); }}>
          <label>Production order *<input value={f.order} onChange={(e) => setF({ ...f, order: e.target.value })} /></label>
          <label>Serial number<input value={f.serial} onChange={(e) => setF({ ...f, serial: e.target.value })} /></label>
          <label>Batch<input value={f.batch} onChange={(e) => setF({ ...f, batch: e.target.value })} /></label>
          <label>Quantity covered (blank = whole order, or 1 for a serial)<input value={f.qty} onChange={(e) => setF({ ...f, qty: e.target.value })} /></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy || !f.order}>Create</button></div>
        </form>
      </Card>
    </>
  );
}

function ProductRecord() {
  const [f, setF] = useState({ material: '', serial: '', batch: '' });
  const [rec, setRec] = useState(null);
  const [run, st] = useAction();
  const mf = { name: 'material', label: 'Product', type: 'MATERIAL', required: true, options: [] };
  return (
    <>
      <PageHeader title="Digital product record" subtitle="Everything recorded about one built unit or batch: as-built components, seals, production order, attached inspection documents and the engineering changes of its BOM." />
      <Feedback state={st} />
      <Card>
        <form className="form-grid" aria-label="Product record lookup" onSubmit={async (e) => { e.preventDefault(); setRec(await run(() => plm.productRecord(f), 'Loaded.')); }}>
          <label>Product *<FieldInput field={mf} value={f.material} onChange={(v) => setF({ ...f, material: v })} moduleId="plm" /></label>
          <label>Serial number<input value={f.serial} onChange={(e) => setF({ ...f, serial: e.target.value })} /></label>
          <label>Batch<input value={f.batch} onChange={(e) => setF({ ...f, batch: e.target.value })} /></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy || !f.material}>Show</button></div>
        </form>
      </Card>
      {rec && (rec.records.length === 0 ? <Card><Empty>No as-built record for this product, serial number or batch.</Empty></Card> : rec.records.map((r) => (
        <Card key={r.record} title={`${r.record} (${r.status})`}>
          <p className="small">Serial {r.serial || '-'} · batch {r.batch || '-'} · built {r.builtOn || '-'} · production order {r.productionOrder ? `${r.productionOrder.number} (${r.productionOrder.status})` : '-'} · BOM {r.bom ?? '-'} · seal {r.sealValid === null ? 'none' : r.sealValid ? 'valid' : 'INVALID'}</p>
          <table className="tbl compact" aria-label={`Components of ${r.record}`}><thead><tr><th>Component</th><th className="r">Qty</th><th>Batch</th><th>Serial</th><th>Supplier lot</th></tr></thead>
            <tbody>{r.components.map((c, i) => <tr key={i}><td className="mono">{c.component}</td><td className="r num">{c.qtyMilli / 1000}</td><td>{c.batch}</td><td>{c.serial}</td><td>{c.supplierLot}</td></tr>)}</tbody></table>
          {r.attachments.length > 0 && <p className="small">Documents: {r.attachments.map((a) => `${a.kind} ${a.number} (${a.status})`).join('; ')}</p>}
          {list(r.changes).length > 0 && <p className="small">Engineering changes: {r.changes.map((c) => `${c.change} ${c.status}`).join('; ')}</p>}
          <Link to={`${R}/asbuilt/${r.record}`}>Open the record</Link>
        </Card>
      )))}
    </>
  );
}

function ExtractCard({ doc }) {
  const [run, st] = useAction();
  const nav = useNavigate();
  const [f, setF] = useState({ material: '', plant: '', rev: '' });
  return (
    <Card title="Read the product structure into a BOM extraction">
      <Feedback state={st} />
      <p className="muted small">Reads parts and quantities from a STEP, glTF or OBJ revision. Nothing is created in the bill of material until a person reviews the lines and confirms. Identifiers are matched to materials only when they are exact.</p>
      <form className="form-grid" aria-label="Extract BOM" onSubmit={async (e) => { e.preventDefault(); const r = await run(() => plm.bomExtract({ document: doc.number, rev: f.rev || null, material: f.material, plant: f.plant }), 'Extraction created.'); if (r) nav(`/plm/bomxtract/${r.number}`); }}>
        <label>Revision<input value={f.rev} placeholder="latest" onChange={(e) => setF({ ...f, rev: e.target.value })} /></label>
        <label>Finished material *<input value={f.material} onChange={(e) => setF({ ...f, material: e.target.value })} /></label>
        <label>Plant *<input value={f.plant} onChange={(e) => setF({ ...f, plant: e.target.value })} /></label>
        <div className="self-end"><button className="btn" disabled={st.busy || !f.material || !f.plant}>Extract</button></div>
      </form>
    </Card>
  );
}

function BomExtractExtras({ doc }) {
  const { can } = useAuth();
  const [run, st] = useAction();
  const lines = list(doc.data.lines);
  const unmapped = lines.filter((l) => l.level > 0 && !l.material).length;
  return (
    <>
      <Feedback state={st} />
      <p className="muted small" role="note">Candidates read by provider {doc.data.provider}. {unmapped} component line(s) still need a material. Low-confidence lines carry a note for the reviewer.</p>
      {doc.status === 'DRAFT' && can('plm.bomxtract.confirm') && (
        <button className="btn primary" disabled={st.busy || unmapped > 0} onClick={() => run(() => plm.bomCreate(doc.number), 'Draft engineering BOM created.')}>Create draft BOM</button>
      )}
      {doc.data.bom && <p>Draft BOM: <Link to={`/plm/bom/${doc.data.bom}`}>{doc.data.bom}</Link></p>}
    </>
  );
}

function GenDesignExtras({ doc }) {
  const ss = list(doc.data.suggestions);
  return (
    <Card title={`Suggestions (${ss.length})`}>
      <p className="muted small">Provider {doc.data.provider}. Suggestions are starting points for an engineer; none of them is a computed or validated design. Each needs an accept or reject decision before the brief is closed.</p>
      {ss.length === 0 ? <Empty>Nothing generated yet.</Empty> : (
        <table className="tbl compact" aria-label="Suggestions"><thead><tr><th>#</th><th>Concept</th><th>Description</th><th>Caveat</th><th>Status</th><th>Comment</th></tr></thead>
          <tbody>{ss.map((s) => <tr key={s.no}><td>{s.no}</td><td>{s.title}</td><td>{s.description}</td><td>{s.caveat}</td><td><Badge tone={s.status === 'ACCEPTED' ? 'green' : s.status === 'REJECTED' ? 'gray' : 'amber'}>{s.status}</Badge></td><td>{s.comment}</td></tr>)}</tbody></table>
      )}
    </Card>
  );
}

const extras = (doc, type) => {
  switch (type.kind) {
    case 'CHANGE': return <ChangeExtras doc={doc} />;
    case 'CHANGEREQ': return <ChangeRequestExtras doc={doc} />;
    case 'BASELINE': return <BaselineExtras doc={doc} />;
    case 'VARFAMILY': return <FamilyExtras doc={doc} />;
    case 'DOCUMENT': return <DocumentExtras doc={doc} />;
    case 'MBOMXFORM': return <MbomExtras doc={doc} />;
    case 'STDPART': return <StdPartExtras doc={doc} />;
    case 'REQUIREMENT': return <RequirementExtras doc={doc} />;
    case 'ASBUILT': return <AsBuiltExtras doc={doc} />;
    case 'BOMXTRACT': return <BomExtractExtras doc={doc} />;
    case 'GENDESIGN': return <GenDesignExtras doc={doc} />;
    default: return null;
  }
};

export default function PlmApp() {
  return (
    <RequireAuth permission="plm.module.access">
      <Routes>
        <Route element={<ModuleShell title="Product Lifecycle (PLM)" tag="Product structures, versions, engineering change" module="plm" nav={NAV} />}>
          <Route index element={<Navigate to="bom" replace />} />
          <Route path="where-used" element={<WhereUsed />} />
          <Route path="effectivity" element={<Effectivity />} />
          <Route path="traceability" element={<Traceability />} />
          <Route path="asbuilt-capture" element={<CaptureAsBuilt />} />
          <Route path="product-record" element={<ProductRecord />} />
          {W4_ROUTES.map(([p, Page]) => <Route key={p} path={p} element={<Page />} />)}
          <Route path=":kind" element={<DocList module="plm" route={R} />} />
          <Route path=":kind/new" element={<DocForm module="plm" route={R} />} />
          <Route path=":kind/:number" element={<DocDetail module="plm" route={R} extras={extras} hideActions={['CHANGE.implement', 'CHANGEREQ.convert', 'DOCUMENT.add_revision', 'MBOMXFORM.approve_gate', 'MBOMXFORM.reject_gate', 'MBOMXFORM.publish', 'BOMXTRACT.confirm']} />} />
          <Route path=":kind/:number/edit" element={<DocForm module="plm" route={R} />} />
        </Route>
      </Routes>
    </RequireAuth>
  );
}
