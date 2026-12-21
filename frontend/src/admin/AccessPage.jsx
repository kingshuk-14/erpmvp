import { useState } from 'react';
import { Badge, Button, Card, DataTable, KpiTile, PageHeader } from '../components/ui.jsx';
import { TileGrid } from '../components/Tile.jsx';
import { useQuery } from '../api.js';
import { useAuth } from '../platform/Auth.jsx';
import { w1 } from '../docs/docApi.js';
import { Feedback, useAction } from './common.jsx';
import { SESSION_TONE, campaignProgress, parseCodes } from './w1Logic.js';
import { stamp } from './systemLogic.js';

/** Admin Console > Access tools (PLATFORM-002/011/013/019/022/023): sign-in activity, why a permission is missing, composite roles, group mapping, sessions and access reviews. */
export default function AccessPage() {
  const { can } = useAuth();
  const [run, st] = useAction();
  const [exUser, setExUser] = useState('');
  const [exPerm, setExPerm] = useState('');
  const [ex, setEx] = useState(null);
  const [role, setRole] = useState('');
  const [inc, setInc] = useState('');
  const [grp, setGrp] = useState('');
  const [grpRoles, setGrpRoles] = useState('');
  const [name, setName] = useState('');
  const activity = useQuery(() => (can('iam.useractivity.read') ? w1.activity() : Promise.resolve(null)), [st.done]);
  const comps = useQuery(() => (can('iam.composite.read') ? w1.composites() : Promise.resolve([])), [st.done]);
  const groups = useQuery(() => (can('iam.groupmap.read') ? w1.groups() : Promise.resolve([])), [st.done]);
  const sessions = useQuery(() => (can('iam.session.read') ? w1.sessions(false) : Promise.resolve(null)), [st.done]);
  const camps = useQuery(() => (can('iam.recert.read') ? w1.campaigns() : Promise.resolve([])), [st.done]);
  const mine = useQuery(() => (can('iam.recert.review') ? w1.myReviews() : Promise.resolve([])), [st.done]);
  const a = activity.data;
  const actColumns = [
    { key: 'username', header: 'User', accessor: (r) => r.username },
    { key: 'state', header: 'State', render: (r) => <Badge tone={r.locked ? 'red' : r.inactive ? 'orange' : r.active ? 'green' : 'neutral'}>{r.locked ? 'Locked' : !r.active ? 'Switched off' : r.inactive ? 'Inactive' : 'Active'}</Badge>, accessor: (r) => (r.locked ? 'Locked' : r.inactive ? 'Inactive' : 'Active') },
    { key: 'lastLoginAt', header: 'Last sign-in', accessor: (r) => stamp(r.lastLoginAt) || 'never' },
    { key: 'loginCount', header: 'Sign-ins', align: 'right', accessor: (r) => r.loginCount },
    { key: 'lastFailedAt', header: 'Last failed', accessor: (r) => stamp(r.lastFailedAt) },
  ];
  const compColumns = [
    { key: 'role', header: 'Role', accessor: (r) => r.role },
    { key: 'includes', header: 'Includes', accessor: (r) => r.includes.join(', ') },
    { key: 'n', header: 'Permissions (all)', align: 'right', accessor: (r) => r.effectivePermissions.length },
  ];
  const grpColumns = [{ key: 'group', header: 'Identity-provider group', accessor: (r) => r.group }, { key: 'roles', header: 'Roles', accessor: (r) => r.roles.join(', ') }];
  const sesColumns = [
    { key: 'username', header: 'User', accessor: (r) => r.username },
    { key: 'state', header: 'State', render: (r) => <Badge tone={SESSION_TONE[r.state]}>{r.state}</Badge>, accessor: (r) => r.state },
    { key: 'createdAt', header: 'Signed in', accessor: (r) => stamp(r.createdAt) },
    { key: 'lastSeenAt', header: 'Last seen', accessor: (r) => stamp(r.lastSeenAt) },
    { key: 'reason', header: 'Ended by', accessor: (r) => (r.revokedBy ? `${r.revokedBy} (${r.reason})` : '') },
    { key: 'action', header: 'Action', sortable: false, filter: false, render: (r) => (can('iam.session.revoke') && r.state === 'OPEN' ? <Button size="sm" busy={st.busy} onClick={() => run(() => w1.revokeSessions({ sessionId: r.id }), 'Session ended.')} aria-label={`End session of ${r.username}`}>End session</Button> : null) },
  ];
  const campColumns = [
    { key: 'name', header: 'Campaign', accessor: (r) => r.name },
    { key: 'status', header: 'State', accessor: (r) => r.status },
    { key: 'p', header: 'Decided', align: 'right', accessor: (r) => `${campaignProgress(r)} %` },
    { key: 'revoked', header: 'Revoked', align: 'right', accessor: (r) => r.revoked },
    { key: 'action', header: 'Action', sortable: false, filter: false, render: (r) => (can('iam.recert.manage') && r.status === 'OPEN' ? <Button size="sm" busy={st.busy} onClick={() => run(() => w1.closeCampaign(r.id, true), 'Campaign closed; revoked access removed.')} aria-label={`Close ${r.name}`}>Close and apply</Button> : null) },
  ];
  const mineColumns = [
    { key: 'campaign', header: 'Campaign', accessor: (r) => r.campaign },
    { key: 'username', header: 'User', accessor: (r) => r.username },
    { key: 'roles', header: 'Roles now', accessor: (r) => (r.snapshot?.roles ?? []).join(', ') },
    { key: 'action', header: 'Decision', sortable: false, filter: false, render: (r) => <>
      <Button size="sm" busy={st.busy} onClick={() => run(() => w1.decide(r.id, 'CONFIRMED'), 'Confirmed.')} aria-label={`Confirm access of ${r.username}`}>Confirm</Button>{' '}
      <Button size="sm" busy={st.busy} onClick={() => { const why = window.prompt(`Why is the access of ${r.username} revoked?`); if (why) run(() => w1.decide(r.id, 'REVOKED', why), 'Revoked.'); }} aria-label={`Revoke access of ${r.username}`}>Revoke</Button></> },
  ];
  return (
    <>
      <PageHeader title="Access tools" subtitle="Who signed in, why a permission is missing, roles that include other roles, identity-provider groups, live sessions and access reviews." />
      <Feedback state={st} />
      {a && (
        <Card title="Sign-in activity">
          <TileGrid kind="stat" role="group" aria-label="Activity summary">
            <KpiTile label="Locked" value={a.locked} tone={a.locked ? 'orange' : 'green'} />
            <KpiTile label={`Inactive (${a.inactiveAfterDays} days)`} value={a.inactive} tone={a.inactive ? 'orange' : 'green'} />
            <KpiTile label="Never signed in" value={a.neverSignedIn} />
          </TileGrid>
          <DataTable columns={actColumns} rows={a.users} label="Sign-in activity" empty="No users." paginated pageSize={15} />
        </Card>
      )}
      {can('iam.explain.read') && (
        <Card title="Why does this user lack a permission?">
          <form onSubmit={(e) => { e.preventDefault(); run(async () => setEx(await w1.explain(exUser.trim(), exPerm.trim())), 'Answer ready.'); }}>
            <label>Login name <input aria-label="User to explain" value={exUser} onChange={(e) => setExUser(e.target.value)} /></label>{' '}
            <label>Permission <input aria-label="Permission to explain" value={exPerm} onChange={(e) => setExPerm(e.target.value)} placeholder="module.object.action" /></label>{' '}
            <Button type="submit" busy={st.busy}>Explain</Button>
          </form>
          {ex && <p role="status">{ex.granted ? 'Granted.' : 'Not granted.'} {ex.hint}</p>}
        </Card>
      )}
      {can('iam.composite.read') && (
        <Card title="Composite roles">
          <DataTable columns={compColumns} rows={comps.data} loading={comps.data == null && !comps.error} label="Composite roles" empty="No role includes another role." />
          {can('iam.composite.update') && (
            <form onSubmit={(e) => { e.preventDefault(); run(() => w1.setIncludes(role.trim().toUpperCase(), parseCodes(inc)), 'Composite role saved.'); }}>
              <label>Role <input aria-label="Composite role" value={role} onChange={(e) => setRole(e.target.value)} /></label>{' '}
              <label>Includes (codes, comma separated) <input aria-label="Included roles" value={inc} onChange={(e) => setInc(e.target.value)} /></label>{' '}
              <Button type="submit" busy={st.busy}>Save includes</Button>
            </form>
          )}
        </Card>
      )}
      {can('iam.groupmap.read') && (
        <Card title="Identity-provider group mapping">
          <DataTable columns={grpColumns} rows={groups.data} loading={groups.data == null && !groups.error} label="Group mapping" empty="No groups mapped." />
          {can('iam.groupmap.update') && (
            <form onSubmit={(e) => { e.preventDefault(); run(() => w1.setGroup(grp.trim(), parseCodes(grpRoles)), 'Mapping saved.'); }}>
              <label>Group <input aria-label="Group name" value={grp} onChange={(e) => setGrp(e.target.value)} /></label>{' '}
              <label>Roles <input aria-label="Group roles" value={grpRoles} onChange={(e) => setGrpRoles(e.target.value)} /></label>{' '}
              <Button type="submit" busy={st.busy}>Save mapping</Button>
            </form>
          )}
        </Card>
      )}
      {sessions.data && (
        <Card title="Sessions">
          {!sessions.data.tracking && <div className="alert" role="status">Session tracking is switched off (iam.session.tracking_enabled). Tokens stay valid until they expire.</div>}
          <DataTable columns={sesColumns} rows={sessions.data.sessions} label="Sessions" empty="No sessions recorded." paginated pageSize={15} />
        </Card>
      )}
      {can('iam.recert.read') && (
        <Card title="Access reviews">
          <DataTable columns={campColumns} rows={camps.data} loading={camps.data == null && !camps.error} label="Access reviews" empty="No review has been started." />
          {can('iam.recert.manage') && (
            <form onSubmit={(e) => { e.preventDefault(); run(async () => { await w1.startCampaign({ name: name.trim() }); setName(''); }, 'Review started.'); }}>
              <label>Name <input aria-label="Review name" value={name} onChange={(e) => setName(e.target.value)} /></label> <Button type="submit" busy={st.busy}>Start review</Button>
            </form>
          )}
        </Card>
      )}
      {can('iam.recert.review') && (
        <Card title="Reviews assigned to me">
          <DataTable columns={mineColumns} rows={mine.data} loading={mine.data == null && !mine.error} label="My reviews" empty="Nothing waits for your decision." />
        </Card>
      )}
    </>
  );
}
