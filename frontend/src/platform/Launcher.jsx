import { Link } from 'react-router-dom';
import { platform } from './platformApi.js';
import { useQuery } from '../api.js';
import { Async, Card, PageHeader } from '../components/ui.jsx';
import { useAuth } from './Auth.jsx';
import TopBar from './TopBar.jsx';

/** Only modules the user may open are listed (the server filters them; the Admin Console tile needs admin.console.access). */
export default function Launcher() {
  const { me } = useAuth();
  const q = useQuery(platform.modules, []);
  return (
    <div className="solo">
      <TopBar title="AlphaVyne" />
      <main className="content">
        <PageHeader title={`Welcome, ${me.displayName}`} subtitle="Modules you are permitted to open" />
        <Async q={q}>{(mods) => (
          <div className="tiles">
            {mods.map((m) => (
              <Link key={m.id} to={m.route} className="tile">
                <h2>{m.name}</h2><p className="muted">{m.description}</p>
              </Link>
            ))}
            {me.adminConsole && (
              <Link to="/admin" className="tile admin"><h2>Admin Console</h2><p className="muted">Organisation, users and roles, number ranges, master data</p></Link>
            )}
            {mods.length === 0 && !me.adminConsole && <Card><p>No modules are assigned to your roles yet. Ask an administrator.</p></Card>}
          </div>
        )}</Async>
      </main>
    </div>
  );
}
