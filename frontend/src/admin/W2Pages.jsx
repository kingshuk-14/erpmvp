import { useState } from 'react';
import { Badge, Button, Card, DataTable, PageHeader, KpiTile } from '../components/ui.jsx';
import { TileGrid } from '../components/Tile.jsx';
import { useQuery } from '../api.js';
import { useAuth } from '../platform/Auth.jsx';
import { w2 } from '../docs/w2Api.js';
import { Feedback, useAction } from './common.jsx';
import { DELIVERY_TONE, GRANT_TONE, INBOUND_TONE, splitList } from './w2Logic.js';
import { stamp } from './systemLogic.js';

const Off = ({ on, switchName, what }) => (on === false ? <div className="alert" role="status">{what} is switched off (configuration item {switchName}). Nothing is done until it is switched on.</div> : null);

/** Admin Console > Service accounts (PLATFORM-019): machine users with a secret shown once. */
export function ServiceAccountsPage() {
  const [run, st] = useAction();
  const [f, setF] = useState({ id: '', name: '', roles: '', expiresAt: '' });
  const [secret, setSecret] = useState(null);
  const q = useQuery(() => w2.accounts(), [st.done]);
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  const columns = [
    { key: 'id', header: 'Account', accessor: (r) => r.id },
    { key: 'name', header: 'Name', accessor: (r) => r.name },
    { key: 'roles', header: 'Roles', accessor: (r) => (r.roles ?? []).join(', ') },
    { key: 'active', header: 'State', render: (r) => <Badge tone={r.active && !r.expired ? 'green' : 'neutral'}>{r.expired ? 'Expired' : r.active ? 'Active' : 'Inactive'}</Badge>, accessor: (r) => (r.active ? 'Active' : 'Inactive') },
    { key: 'expiresAt', header: 'Expires', accessor: (r) => (r.expiresAt ? stamp(r.expiresAt) : '') },
    { key: 'lastUsedAt', header: 'Last used', accessor: (r) => (r.lastUsedAt ? stamp(r.lastUsedAt) : 'never') },
    { key: 'action', header: 'Action', sortable: false, filter: false, render: (r) => (
      <>
        <Button size="sm" busy={st.busy} aria-label={`Rotate secret of ${r.id}`} onClick={() => run(async () => setSecret(await w2.rotateAccount(r.id)), 'New secret created. Copy it now.')}>Rotate secret</Button>{' '}
        <Button size="sm" busy={st.busy} aria-label={`${r.active ? 'Deactivate' : 'Activate'} ${r.id}`} onClick={() => run(() => w2.setAccountActive(r.id, !r.active), 'Saved.')}>{r.active ? 'Deactivate' : 'Activate'}</Button>
      </>) },
  ];
  return (
    <>
      <PageHeader title="Service accounts" subtitle="Machine users for integrations. The secret is shown once, never stored in clear and never available again. A service account never gets administrator rights." />
      <Feedback state={st} />
      <Off on={q.data?.enabled} switchName="iam.svcaccount.enabled" what="Service accounts" />
      {secret && <div className="alert ok" role="status">Client secret for {secret.account.id}: <code aria-label="Client secret">{secret.clientSecret}</code>. Copy it now; it cannot be shown again.</div>}
      <Card title="New service account">
        <form onSubmit={(e) => { e.preventDefault(); run(async () => { setSecret(await w2.createAccount({ id: f.id.trim(), name: f.name.trim(), roles: splitList(f.roles), ...(f.expiresAt ? { expiresAt: f.expiresAt } : {}) })); setF({ id: '', name: '', roles: '', expiresAt: '' }); }, 'Service account created. Copy the secret now.'); }}>
          <div className="form-grid">
            <label>Account id <input aria-label="Account id" value={f.id} onChange={set('id')} required /></label>
            <label>Name <input aria-label="Account name" value={f.name} onChange={set('name')} required /></label>
            <label>Roles (comma separated) <input aria-label="Account roles" value={f.roles} onChange={set('roles')} /></label>
            <label>Expires (date and time, optional) <input aria-label="Account expires" value={f.expiresAt} onChange={set('expiresAt')} placeholder="2027-06-30T00:00:00Z" /></label>
          </div>
          <Button type="submit" busy={st.busy}>Create account</Button>
        </form>
      </Card>
      <Card title="Accounts"><DataTable columns={columns} rows={q.data?.accounts} loading={!q.data && !q.error} label="Service accounts" empty="No service accounts." /></Card>
    </>
  );
}

/** Admin Console > Emergency access (PLATFORM-010): request, approve by another person, review afterwards. */
export function EmergencyAccessPage() {
  const { can } = useAuth();
  const [run, st] = useAction();
  const [f, setF] = useState({ role: '', minutes: '30', reason: '' });
  const [act, setAct] = useState(null);
  const all = useQuery(() => (can('iam.firefighter.read') ? w2.grants() : Promise.resolve(null)), [st.done]);
  const mine = useQuery(() => (can('iam.firefighter.request') ? w2.myGrants() : Promise.resolve([])), [st.done]);
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  const doit = (r, action, msg, body) => run(() => w2.grantAction(r.id, action, body), msg);
  const columns = [
    { key: 'id', header: 'Grant', accessor: (r) => r.id },
    { key: 'requester', header: 'Requested by', accessor: (r) => r.requester },
    { key: 'role', header: 'Role', accessor: (r) => r.role },
    { key: 'status', header: 'State', render: (r) => <Badge tone={GRANT_TONE[r.status] ?? 'neutral'}>{r.status}</Badge>, accessor: (r) => r.status },
    { key: 'reason', header: 'Reason', accessor: (r) => r.reason },
    { key: 'expiresAt', header: 'Valid until', accessor: (r) => (r.expiresAt ? stamp(r.expiresAt) : '') },
    { key: 'action', header: 'Action', sortable: false, filter: false, render: (r) => (
      <>
        {r.status === 'REQUESTED' && can('iam.firefighter.approve') && <><Button size="sm" aria-label={`Approve ${r.id}`} onClick={() => doit(r, 'approve', 'Approved. The access starts now.')}>Approve</Button>{' '}<Button size="sm" aria-label={`Reject ${r.id}`} onClick={() => doit(r, 'reject', 'Rejected.')}>Reject</Button>{' '}</>}
        {r.status === 'ACTIVE' && <Button size="sm" aria-label={`End ${r.id}`} onClick={() => doit(r, 'end', 'Access ended.')}>End now</Button>}
        {r.status === 'EXPIRED' || r.status === 'ENDED' ? (can('iam.firefighter.review') && <><Button size="sm" aria-label={`Show activity of ${r.id}`} onClick={() => run(async () => setAct({ id: r.id, rows: await w2.grantActivity(r.id) }), 'Activity loaded.')}>Activity</Button>{' '}<Button size="sm" aria-label={`Confirm review of ${r.id}`} onClick={() => doit(r, 'review', 'Review recorded.', { ok: true, note: 'Reviewed' })}>Mark reviewed</Button></>) : null}
      </>) },
  ];
  const actColumns = [
    { key: 'at', header: 'When', accessor: (r) => stamp(r.at) },
    { key: 'action', header: 'Action', accessor: (r) => r.action },
    { key: 'object', header: 'Object', accessor: (r) => `${r.objectType ?? ''} ${r.objectId ?? ''}`.trim() },
    { key: 'detail', header: 'Detail', accessor: (r) => r.detail ?? '' },
  ];
  return (
    <>
      <PageHeader title="Emergency access" subtitle="Temporary extra rights for an incident. Another person must approve, the grant ends by itself, and a third person reviews what was done." />
      <Feedback state={st} />
      <Off on={all.data?.enabled} switchName="iam.firefighter.enabled" what="Emergency access" />
      {can('iam.firefighter.request') && (
        <Card title="Request emergency access">
          <form onSubmit={(e) => { e.preventDefault(); run(() => w2.requestGrant({ role: f.role.trim(), minutes: Number(f.minutes), reason: f.reason.trim() }), 'Request sent. Another person must approve it.'); }}>
            <div className="form-grid">
              <label>Role <input aria-label="Emergency role" value={f.role} onChange={set('role')} required /></label>
              <label>Minutes <input aria-label="Emergency minutes" type="number" min="1" value={f.minutes} onChange={set('minutes')} required /></label>
              <label>Reason <input aria-label="Emergency reason" value={f.reason} onChange={set('reason')} required /></label>
            </div>
            <Button type="submit" busy={st.busy}>Request access</Button>
          </form>
          <DataTable columns={columns.filter((c) => c.key !== 'requester')} rows={mine.data} loading={!mine.data && !mine.error} label="My grants" empty="You have no requests." />
        </Card>
      )}
      {can('iam.firefighter.read') && <Card title="All grants"><DataTable columns={columns} rows={all.data?.grants} loading={!all.data && !all.error} label="Grants" empty="No grants." paginated pageSize={15} /></Card>}
      {act && <Card title={`Activity during ${act.id}`}><DataTable columns={actColumns} rows={act.rows} label="Grant activity" empty="Nothing was recorded." paginated pageSize={15} /></Card>}
    </>
  );
}

/** Admin Console > Webhooks (PLATFORM-112). */
export function WebhooksPage() {
  const [run, st] = useAction();
  const [f, setF] = useState({ code: '', name: '', url: '', topics: '', secretRef: '' });
  const q = useQuery(() => w2.hooks(), [st.done]);
  const del = useQuery(() => w2.deliveries(), [st.done]);
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  const subs = q.data?.subscriptions ?? [];
  const dead = (del.data ?? []).filter((d) => d.status === 'DEAD').length;
  const columns = [
    { key: 'code', header: 'Code', accessor: (r) => r.code },
    { key: 'name', header: 'Name', accessor: (r) => r.name },
    { key: 'url', header: 'Address', accessor: (r) => r.url },
    { key: 'topics', header: 'Topics', accessor: (r) => (r.topics ?? []).join(', ') },
    { key: 'active', header: 'State', render: (r) => <Badge tone={r.active ? 'green' : 'neutral'}>{r.active ? 'Active' : 'Paused'}</Badge>, accessor: (r) => (r.active ? 'Active' : 'Paused') },
    { key: 'pending', header: 'Waiting', align: 'right', accessor: (r) => r.pending },
    { key: 'dead', header: 'Given up', align: 'right', accessor: (r) => r.dead },
    { key: 'action', header: 'Action', sortable: false, filter: false, render: (r) => (
      <>
        <Button size="sm" aria-label={`Test ${r.code}`} onClick={() => run(() => w2.testHook(r.code), 'Test event queued.')}>Send test</Button>{' '}
        <Button size="sm" aria-label={`${r.active ? 'Pause' : 'Resume'} ${r.code}`} onClick={() => run(() => w2.setHookActive(r.code, !r.active), 'Saved.')}>{r.active ? 'Pause' : 'Resume'}</Button>
      </>) },
  ];
  const dcolumns = [
    { key: 'createdAt', header: 'Created', accessor: (r) => stamp(r.createdAt) },
    { key: 'sub', header: 'Subscription', accessor: (r) => r.sub },
    { key: 'topic', header: 'Topic', accessor: (r) => r.topic },
    { key: 'status', header: 'State', render: (r) => <Badge tone={DELIVERY_TONE[r.status] ?? 'neutral'}>{r.status}</Badge>, accessor: (r) => r.status },
    { key: 'attempts', header: 'Tries', align: 'right', accessor: (r) => r.attempts },
    { key: 'httpStatus', header: 'HTTP', align: 'right', accessor: (r) => r.httpStatus || '' },
    { key: 'error', header: 'Error', accessor: (r) => r.error ?? '' },
    { key: 'action', header: 'Action', sortable: false, filter: false, render: (r) => (r.status === 'DEAD' ? <Button size="sm" aria-label={`Requeue ${r.id}`} onClick={() => run(() => w2.requeue(r.id), 'Queued again.')}>Send again</Button> : null) },
  ];
  return (
    <>
      <PageHeader title="Webhooks" subtitle="Send selected events to other systems. Each message is signed; the secret is kept in the secret store and only its name is entered here. Only https addresses on the allowed host list are used." />
      <Feedback state={st} />
      <Off on={q.data?.enabled} switchName="events.webhooks.enabled" what="Webhooks" />
      <TileGrid kind="stat" role="group" aria-label="Webhook summary">
        <KpiTile label="Subscriptions" value={subs.length} tone="green" />
        <KpiTile label="Given up" value={dead} tone={dead ? 'red' : 'green'} hint="Deliveries that failed every try" />
      </TileGrid>
      <Card title="New subscription">
        <form onSubmit={(e) => { e.preventDefault(); run(async () => { await w2.createHook({ code: f.code.trim(), name: f.name.trim(), url: f.url.trim(), topics: splitList(f.topics), secretRef: f.secretRef.trim(), companyCode: null }); setF({ code: '', name: '', url: '', topics: '', secretRef: '' }); }, 'Subscription created.'); }}>
          <div className="form-grid">
            <label>Code <input aria-label="Hook code" value={f.code} onChange={set('code')} required /></label>
            <label>Name <input aria-label="Hook name" value={f.name} onChange={set('name')} required /></label>
            <label>Address (https) <input aria-label="Hook address" value={f.url} onChange={set('url')} required /></label>
            <label>Topics (comma separated) <input aria-label="Hook topics" value={f.topics} onChange={set('topics')} required /></label>
            <label>Secret name <input aria-label="Hook secret name" value={f.secretRef} onChange={set('secretRef')} required /></label>
          </div>
          <Button type="submit" busy={st.busy}>Create subscription</Button>
        </form>
      </Card>
      <Card title="Subscriptions"><DataTable columns={columns} rows={subs} loading={!q.data && !q.error} label="Subscriptions" empty="No subscriptions." /></Card>
      <Card title="Deliveries"><DataTable columns={dcolumns} rows={del.data} loading={!del.data && !del.error} label="Deliveries" empty="No deliveries." paginated pageSize={15} /></Card>
    </>
  );
}

/** Admin Console > Inbound messages (PLATFORM-111). */
export function InboundPage() {
  const [run, st] = useAction();
  const [status, setStatus] = useState('');
  const q = useQuery(() => w2.inbound(status || undefined), [st.done, status]);
  const columns = [
    { key: 'receivedAt', header: 'Received', accessor: (r) => stamp(r.receivedAt) },
    { key: 'channel', header: 'Channel', accessor: (r) => r.channel },
    { key: 'messageId', header: 'Message id', accessor: (r) => r.messageId },
    { key: 'status', header: 'State', render: (r) => <Badge tone={INBOUND_TONE[r.status] ?? 'neutral'}>{r.status}</Badge>, accessor: (r) => r.status },
    { key: 'attempts', header: 'Tries', align: 'right', accessor: (r) => r.attempts },
    { key: 'error', header: 'Error', accessor: (r) => r.error ?? '' },
    { key: 'action', header: 'Action', sortable: false, filter: false, render: (r) => (['RECEIVED', 'ERROR'].includes(r.status) ? (
      <>
        <Button size="sm" aria-label={`Process ${r.id}`} onClick={() => run(() => w2.reprocess(r.id), 'Processed again.')}>Process</Button>{' '}
        <Button size="sm" aria-label={`Set aside ${r.id}`} onClick={() => run(() => w2.setAside(r.id, 'Set aside by the administrator'), 'Set aside.')}>Set aside</Button>
      </>) : null) },
  ];
  return (
    <>
      <PageHeader title="Inbound messages" subtitle="Messages posted by other systems. Each message id is stored once per channel, so a message sent twice is processed once. A message that fails is kept and can be processed again." />
      <Feedback state={st} />
      <Off on={q.data?.enabled} switchName="events.inbound.enabled" what="Inbound integration" />
      <Card title="Messages" right={<label>State <select aria-label="Inbound state filter" value={status} onChange={(e) => setStatus(e.target.value)}><option value="">All</option><option>RECEIVED</option><option>PROCESSED</option><option>ERROR</option><option>SET_ASIDE</option></select></label>}>
        <DataTable columns={columns} rows={q.data?.messages} loading={!q.data && !q.error} label="Inbound messages" empty="No messages." paginated pageSize={15} />
      </Card>
    </>
  );
}

/** Admin Console > Legal holds (PLATFORM-072). */
export function LegalHoldsPage() {
  const { can } = useAuth();
  const [run, st] = useAction();
  const [f, setF] = useState({ subject: '', caseRef: '', reason: '' });
  const q = useQuery(() => w2.holds(), [st.done]);
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  const columns = [
    { key: 'subject', header: 'Subject', accessor: (r) => (r.subject === '*' ? 'Everyone' : r.subject) },
    { key: 'caseRef', header: 'Case', accessor: (r) => r.caseRef },
    { key: 'reason', header: 'Reason', accessor: (r) => r.reason },
    { key: 'status', header: 'State', render: (r) => <Badge tone={r.status === 'ACTIVE' ? 'red' : 'neutral'}>{r.status}</Badge>, accessor: (r) => r.status },
    { key: 'placedBy', header: 'Placed by', accessor: (r) => r.placedBy },
    { key: 'liftedBy', header: 'Lifted by', accessor: (r) => r.liftedBy ?? '' },
    { key: 'action', header: 'Action', sortable: false, filter: false, render: (r) => (r.status === 'ACTIVE' && can('privacy.legalhold.manage') ? <Button size="sm" aria-label={`Lift hold ${r.caseRef}`} onClick={() => run(() => w2.liftHold(r.id), 'Hold lifted.')}>Lift (second person)</Button> : null) },
  ];
  return (
    <>
      <PageHeader title="Legal holds" subtitle="While a hold covers a person, their data is not erased and the retention run does not delete anything. A hold on everyone (subject *) stops the whole run. Lifting needs a second person." />
      <Feedback state={st} />
      {can('privacy.legalhold.manage') && (
        <Card title="Place a hold">
          <form onSubmit={(e) => { e.preventDefault(); run(async () => { await w2.placeHold({ subject: f.subject.trim(), caseRef: f.caseRef.trim(), reason: f.reason.trim() }); setF({ subject: '', caseRef: '', reason: '' }); }, 'Hold placed.'); }}>
            <div className="form-grid">
              <label>Subject (login, e-mail, employee number, or *) <input aria-label="Hold subject" value={f.subject} onChange={set('subject')} required /></label>
              <label>Case reference <input aria-label="Hold case" value={f.caseRef} onChange={set('caseRef')} required /></label>
              <label>Reason <input aria-label="Hold reason" value={f.reason} onChange={set('reason')} required /></label>
            </div>
            <Button type="submit" busy={st.busy}>Place hold</Button>
          </form>
        </Card>
      )}
      <Card title="Holds"><DataTable columns={columns} rows={q.data} loading={!q.data && !q.error} label="Legal holds" empty="No holds." /></Card>
    </>
  );
}

/** Admin Console > Read log (PLATFORM-043): who read which sensitive records. */
export function ReadLogPage() {
  const { can } = useAuth();
  const [run, st] = useAction();
  const [actor, setActor] = useState('');
  const q = useQuery(() => w2.readLog({ actor: actor || undefined }), [st.done, actor]);
  const columns = [
    { key: 'at', header: 'When', accessor: (r) => stamp(r.at) },
    { key: 'actor', header: 'Who', accessor: (r) => r.actor },
    { key: 'object', header: 'Record', accessor: (r) => r.object },
    { key: 'dataClass', header: 'Class', accessor: (r) => r.dataClass ?? '' },
    { key: 'rows', header: 'Rows', align: 'right', accessor: (r) => r.rows },
    { key: 'status', header: 'Review', render: (r) => <Badge tone={r.status === 'OPEN' ? 'orange' : 'green'}>{r.status}</Badge>, accessor: (r) => r.status },
    { key: 'action', header: 'Action', sortable: false, filter: false, render: (r) => (r.status === 'OPEN' && can('privacy.readlog.review') ? <Button size="sm" aria-label={`Review read ${r.id}`} onClick={() => run(() => w2.reviewRead(r.id, true, 'Reviewed'), 'Review recorded.')}>Mark reviewed</Button> : null) },
  ];
  const readers = q.data?.readers ?? [];
  const rcolumns = [
    { key: 'actor', header: 'Who', accessor: (r) => r.actor },
    { key: 'reads', header: 'Reads', align: 'right', accessor: (r) => r.reads },
    { key: 'records', header: 'Records', align: 'right', accessor: (r) => r.records },
    { key: 'heavy', header: 'Heavy reader', render: (r) => (r.heavy ? <Badge tone="red">Yes</Badge> : <Badge tone="neutral">No</Badge>), accessor: (r) => (r.heavy ? 'Yes' : 'No') },
  ];
  return (
    <>
      <PageHeader title="Read log" subtitle="Who looked at records that hold personal or confidential data, which record, and when. The content is not logged. Someone other than the reader marks an entry as reviewed." />
      <Feedback state={st} />
      <Off on={q.data?.enabled} switchName="privacy.readlog.enabled" what="The read log" />
      <Card title="Readers (last 30 days)"><DataTable columns={rcolumns} rows={readers} loading={!q.data && !q.error} label="Readers" empty="No reads recorded." /></Card>
      <Card title="Entries" right={<label>Who <input aria-label="Reader filter" value={actor} onChange={(e) => setActor(e.target.value)} /></label>}>
        <DataTable columns={columns} rows={q.data?.entries} loading={!q.data && !q.error} label="Read log entries" empty="No entries." paginated pageSize={20} />
      </Card>
    </>
  );
}
