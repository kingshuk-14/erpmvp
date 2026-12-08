import { Link, useParams } from 'react-router-dom';
import { Card, PageHeader } from '../components/ui.jsx';
import { useQuery } from '../api.js';
import { platform } from './platformApi.js';
import TopBar from './TopBar.jsx';
import { ParkedBanner } from '../components/amber.jsx';

/** Tile target of a module that is on the roadmap but not built. Says so plainly instead of pretending. */
export default function Planned() {
  const { id } = useParams();
  const q = useQuery(platform.modules, []);
  const m = (q.data ?? []).find((x) => x.id === id);
  const cfg = useQuery(platform.parkedModules, []).data;
  return (
    <div className="solo">
      <TopBar title={m?.name ?? 'Module'} />
      <main className="content" id="main" tabIndex={-1}>
        {cfg && (cfg.modules ?? []).includes(id) && <ParkedBanner message={cfg.message} />}
        <PageHeader title={m?.name ?? 'Module'} subtitle="Planned, not built yet" />
        <Card>
          <p>{m?.description?.replace(/^PLANNED, not built yet\.\s*/, '') ?? 'This module is not available.'}</p>
          <p className="muted">There is nothing to open here yet. The tile exists so that roles can already be granted access; the scope is listed in the backlog.</p>
          <Link to="/" className="btn">Back to all modules</Link>
        </Card>
      </main>
    </div>
  );
}
