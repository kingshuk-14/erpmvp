import { useState } from 'react';
import { Badge, Button, Card, DataTable, PageHeader } from '../components/ui.jsx';
import { useQuery } from '../api.js';
import { useAuth } from '../platform/Auth.jsx';
import { w2 } from '../docs/w2Api.js';
import { Feedback, useAction } from './common.jsx';
import { folderTree, sizeText } from './w2Logic.js';
import { stamp } from './systemLogic.js';

const readFile = (file) => new Promise((resolve, reject) => {
  const r = new FileReader();
  r.onload = () => resolve(String(r.result).split(',').pop());
  r.onerror = () => reject(new Error('The file could not be read.'));
  r.readAsDataURL(file);
});

function saveBlob(file) {
  const bytes = Uint8Array.from(atob(file.base64), (c) => c.charCodeAt(0));
  const url = URL.createObjectURL(new Blob([bytes], { type: file.contentType || 'application/octet-stream' }));
  const a = document.createElement('a');
  a.href = url; a.download = file.filename; a.click();
  URL.revokeObjectURL(url);
}

/** Documents (PLATFORM-096): folders, files with versions, check-out and check-in. Files travel as base64 in JSON. */
export default function DocumentsPage() {
  const { can } = useAuth();
  const [run, st] = useAction();
  const [folder, setFolder] = useState('');
  const [q, setQ] = useState('');
  const [name, setName] = useState('');
  const [perm, setPerm] = useState('');
  const [sel, setSel] = useState(null);
  const status = useQuery(() => w2.dmsStatus(), []);
  const on = status.data?.enabled;
  const folders = useQuery(() => (on ? w2.folders() : Promise.resolve([])), [on, st.done]);
  const docs = useQuery(() => (on ? w2.documents(folder || undefined, q || undefined) : Promise.resolve([])), [on, folder, q, st.done]);
  const versions = useQuery(() => (sel ? w2.versions(sel) : Promise.resolve([])), [sel, st.done]);
  const tree = folderTree(folders.data);
  const upload = (e) => {
    const file = e.target.files?.[0]; e.target.value = '';
    if (!file) return;
    run(async () => { await w2.upload({ folder, name: file.name, filename: file.name, contentType: file.type || 'application/octet-stream', base64: await readFile(file), note: '' }); }, `${file.name} uploaded.`);
  };
  const newVersion = (n) => (e) => {
    const file = e.target.files?.[0]; e.target.value = '';
    if (!file) return;
    run(async () => { await w2.checkIn(n, { filename: file.name, contentType: file.type || 'application/octet-stream', base64: await readFile(file), note: '' }); }, 'New version saved and checked in.');
  };
  const columns = [
    { key: 'name', header: 'Document', render: (r) => <button type="button" className="link" aria-label={`Show versions of ${r.name}`} onClick={() => setSel(r.number)}>{r.name}</button>, accessor: (r) => r.name },
    { key: 'number', header: 'Number', accessor: (r) => r.number },
    { key: 'version', header: 'Version', align: 'right', accessor: (r) => r.version },
    { key: 'size', header: 'Size', align: 'right', accessor: (r) => sizeText(r.size) },
    { key: 'checkedOutBy', header: 'Checked out by', render: (r) => (r.checkedOutBy ? <Badge tone="orange">{r.checkedOutBy}</Badge> : null), accessor: (r) => r.checkedOutBy ?? '' },
    { key: 'updatedAt', header: 'Changed', accessor: (r) => stamp(r.updatedAt) },
    { key: 'action', header: 'Action', sortable: false, filter: false, render: (r) => (
      <>
        <Button size="sm" aria-label={`Download ${r.name}`} onClick={() => run(async () => saveBlob(await w2.download(r.number)), 'Downloaded.')}>Download</Button>{' '}
        {can('documents.dms.write') && (r.checkedOutBy ? (
          <>
            <Button size="sm" aria-label={`Cancel check-out of ${r.name}`} onClick={() => run(() => w2.cancelCheckOut(r.number), 'Check-out cancelled.')}>Cancel check-out</Button>{' '}
            <label className="btn sm">Check in a new version<input type="file" aria-label={`Check in ${r.name}`} style={{ display: 'none' }} onChange={newVersion(r.number)} /></label>
          </>
        ) : <Button size="sm" aria-label={`Check out ${r.name}`} onClick={() => run(() => w2.checkOut(r.number), 'Checked out: nobody else can add a version until you check it in.')}>Check out</Button>)}
      </>) },
  ];
  const vcolumns = [
    { key: 'version', header: 'Version', align: 'right', accessor: (r) => r.version },
    { key: 'filename', header: 'File', accessor: (r) => r.filename },
    { key: 'size', header: 'Size', align: 'right', accessor: (r) => sizeText(r.size) },
    { key: 'createdBy', header: 'By', accessor: (r) => r.createdBy },
    { key: 'createdAt', header: 'When', accessor: (r) => stamp(r.createdAt) },
    { key: 'note', header: 'Note', accessor: (r) => r.note ?? '' },
    { key: 'action', header: 'Action', sortable: false, filter: false, render: (r) => <Button size="sm" aria-label={`Download version ${r.version}`} onClick={() => run(async () => saveBlob(await w2.download(sel, r.version)), 'Downloaded.')}>Download</Button> },
  ];
  return (
    <>
      <PageHeader title="Documents" subtitle="Files in folders. Every change adds a version; earlier versions are kept. Check a file out to stop others adding a version while you work." />
      <Feedback state={st} />
      {status.data && !on && <div className="alert" role="status">The document store is switched off (configuration item documents.dms.enabled).</div>}
      {on && (
        <>
          <Card title="Folders">
            <div role="list" aria-label="Folder list">
              <div role="listitem"><button type="button" className="link" aria-label="All documents" aria-pressed={folder === ''} onClick={() => setFolder('')}>All folders</button></div>
              {tree.map((f) => <div role="listitem" key={f.path} style={{ paddingLeft: f.depth * 18 }}><button type="button" className="link" aria-label={`Folder ${f.path}`} aria-pressed={folder === f.path} onClick={() => setFolder(f.path)}>{f.label}</button>{f.accessPermission ? <span className="muted"> (needs {f.accessPermission})</span> : null}</div>)}
            </div>
            {can('documents.dms.manage') && (
              <form onSubmit={(e) => { e.preventDefault(); run(async () => { await w2.createFolder({ parent: folder, name: name.trim(), accessPermission: perm.trim() || null, description: '' }); setName(''); setPerm(''); }, 'Folder created.'); }}>
                <div className="form-grid">
                  <label>New folder below the selected one <input aria-label="Folder name" value={name} onChange={(e) => setName(e.target.value)} required /></label>
                  <label>Extra permission needed (optional) <input aria-label="Folder permission" value={perm} onChange={(e) => setPerm(e.target.value)} /></label>
                </div>
                <Button type="submit" busy={st.busy}>Create folder</Button>
              </form>
            )}
          </Card>
          <Card title={folder ? `Documents in ${folder}` : 'Documents'} right={<>
            <label>Search <input aria-label="Document search" value={q} onChange={(e) => setQ(e.target.value)} /></label>{' '}
            {can('documents.dms.write') && folder && <label className="btn">Upload a file<input type="file" aria-label="Upload file" style={{ display: 'none' }} onChange={upload} /></label>}</>}>
            {!folder && <p className="muted">Pick a folder to upload into it.</p>}
            <DataTable columns={columns} rows={docs.data} loading={!docs.data && !docs.error} label="Documents" empty="No documents." paginated pageSize={15} />
          </Card>
          {sel && <Card title={`Versions of ${sel}`}><DataTable columns={vcolumns} rows={versions.data} loading={!versions.data && !versions.error} label="Versions" empty="No versions." /></Card>}
        </>
      )}
    </>
  );
}
