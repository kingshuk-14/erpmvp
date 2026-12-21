import { Link } from 'react-router-dom';
import { Async, Badge, Card, Empty, PageHeader } from '../components/ui.jsx';
import { useQuery } from '../api.js';
import { Feedback, useAction } from '../admin/common.jsx';
import { notify } from '../docs/docApi.js';
import { relatedLink } from './notifyLogic.js';
import TopBar from './TopBar.jsx';

/** My notifications (PLATFORM-116): the in-app inbox of the notification framework. Nothing arrives until the administrator switches notify.enabled on and adds rules. */
export default function Notifications() {
  const [run, st] = useAction();
  const q = useQuery(() => notify.mine(), [st.done]);
  return (
    <div className="solo">
      <TopBar title="Notifications" />
      <main className="content" id="main" tabIndex={-1}>
        <PageHeader title="Notifications" subtitle="Messages the system sent you. Marking one read only hides the unread dot." actions={<button className="btn" disabled={st.busy} onClick={() => run(() => notify.readAll(), 'All marked read.')}>Mark all read</button>} />
        <Feedback state={st} />
        <Async q={q}>{(rows) => rows.length === 0 ? <Card><Empty>No notifications.</Empty></Card> : rows.map((n) => (
          <Card key={n.id} title={n.subject} right={<Badge tone={n.status === 'UNREAD' ? 'orange' : 'neutral'}>{n.status}</Badge>}>
            <p style={{ whiteSpace: 'pre-wrap' }}>{n.body}</p>
            <p className="muted small">{n.createdAt}{relatedLink(n) && <> · <Link to={relatedLink(n)} className="mono">{n.relatedNumber}</Link></>}</p>
            {n.status === 'UNREAD' && <button className="btn ghost" disabled={st.busy} onClick={() => run(() => notify.read(n.id), 'Marked read.')}>Mark read</button>}
          </Card>
        ))}</Async>
      </main>
    </div>
  );
}
