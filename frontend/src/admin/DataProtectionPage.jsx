import { useState } from 'react';
import { Badge, Button, Card, DataTable, PageHeader, KpiTile } from '../components/ui.jsx';
import { TileGrid } from '../components/Tile.jsx';
import { useQuery } from '../api.js';
import { useAuth } from '../platform/Auth.jsx';
import { w1 } from '../docs/docApi.js';
import { Feedback, useAction } from './common.jsx';
import { INVENTORY_TONE, inventoryCounts } from './w1Logic.js';

/** Admin Console > Data protection (PLATFORM-122/124/125): retention preview and run, the personal-data inventory, and subject access and erasure. */
export default function DataProtectionPage() {
  const { can } = useAuth();
  const [run, st] = useAction();
  const [subject, setSubject] = useState('');
  const [report, setReport] = useState(null);
  const ret = useQuery(() => w1.retention(), [st.done]);
  const inv = useQuery(() => (can('privacy.inventory.read') ? w1.inventory() : Promise.resolve([])), []);
  const counts = inventoryCounts(inv.data);
  const retColumns = [
    { key: 'description', header: 'Data', accessor: (r) => r.description },
    { key: 'days', header: 'Keep (days)', align: 'right', accessor: (r) => (r.days > 0 ? r.days : 'for ever') },
    { key: 'eligible', header: 'Due for deletion', align: 'right', accessor: (r) => r.eligible },
    { key: 'purged', header: 'Deleted by last run', align: 'right', accessor: (r) => r.purged },
  ];
  const invColumns = [
    { key: 'status', header: 'State', render: (r) => <Badge tone={INVENTORY_TONE[r.status] ?? 'neutral'}>{r.status}</Badge>, accessor: (r) => r.status },
    { key: 'module', header: 'Module', accessor: (r) => r.module },
    { key: 'kind', header: 'Document', accessor: (r) => r.kind },
    { key: 'label', header: 'Field', accessor: (r) => r.label },
    { key: 'dataClass', header: 'Class', accessor: (r) => r.dataClass ?? '' },
    { key: 'legalBasis', header: 'Legal basis', accessor: (r) => r.legalBasis ?? '' },
  ];
  const lines = ret.data?.lines;
  const hits = report?.places ?? [];
  return (
    <>
      <PageHeader title="Data protection" subtitle="Retention of logs and notifications, where personal data is kept, and what the system holds about one person. Deleting is off until the retention switch is on." />
      <Feedback state={st} />
      <Card title="Retention" right={can('privacy.retention.run') && <Button size="sm" busy={st.busy} disabled={!ret.data?.enabled} onClick={() => run(async () => { await w1.runRetention(); }, 'Retention run finished.')}>Run retention now</Button>}>
        {ret.data && !ret.data.enabled && <div className="alert" role="status">The retention run is switched off (privacy.retention.enabled). The table shows what would be deleted; nothing is deleted.</div>}
        <DataTable columns={retColumns} rows={lines} loading={!lines && !ret.error} label="Retention" empty="No data classes." />
      </Card>
      {can('privacy.inventory.read') && (
        <Card title="Personal-data inventory">
          <TileGrid kind="stat" role="group" aria-label="Inventory summary">
            <KpiTile label="Tagged" value={counts.TAGGED} tone="green" />
            <KpiTile label="Undecided" value={counts.UNDECIDED} tone={counts.UNDECIDED ? 'orange' : 'green'} />
            <KpiTile label="Suspect" value={counts.SUSPECT} tone={counts.SUSPECT ? 'red' : 'green'} hint="Fields that look personal but are not tagged" />
            <KpiTile label="Stale" value={counts.STALE} tone={counts.STALE ? 'orange' : 'green'} />
          </TileGrid>
          <DataTable columns={invColumns} rows={inv.data} loading={inv.data == null && !inv.error} label="Personal-data inventory" empty="Nothing to show." paginated pageSize={20} />
        </Card>
      )}
      {can('privacy.subject.read') && (
        <Card title="Data about one person">
          <form onSubmit={(e) => { e.preventDefault(); run(async () => setReport(await w1.subject(subject.trim())), 'Report ready.'); }}>
            <label>Login name <input aria-label="Subject" value={subject} onChange={(e) => setSubject(e.target.value)} /></label> <Button type="submit" busy={st.busy}>Find</Button>
            {can('privacy.subject.erase') && report?.eraseEnabled && <> <Button busy={st.busy} onClick={() => run(async () => { const r = await w1.eraseSubject(subject.trim()); setReport(await w1.subject(subject.trim())); return r; }, 'Erasure done where permitted.')}>Erase where permitted</Button></>}
          </form>
          {report && <ul aria-label="Findings">{hits.map((h) => <li key={h.locator + h.store}>{h.description}: {h.items} item(s){h.erasable ? ' (erasable)' : ' (kept: legal or account data)'}</li>)}</ul>}
        </Card>
      )}
    </>
  );
}
