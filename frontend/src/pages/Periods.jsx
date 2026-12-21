import { useState } from 'react';
import { api, useQuery } from '../api.js';
import { useView } from '../modules/finance/hooks.jsx';
import { fyLabel } from '../modules/finance/dates.js';
import { PageHeader, Card, Badge, Errors, Async, Tile, TileGrid } from '../components/ui.jsx';

export default function Periods() {
  const { company } = useView();
  const q = useQuery(() => Promise.all([api.periods(company), api.audit()]), [company]);
  const [errors, setErrors] = useState([]);
  const run = async (fn) => { try { await fn(); setErrors([]); } catch (e) { setErrors(e.errors ?? [String(e)]); } };

  return (
    <Async q={q}>
      {([periods, audit]) => {
        const years = [...new Set(periods.map((p) => p.fy))].sort();
        const next = years[years.length - 1] + 1;
        return (
          <>
            <PageHeader title="Fiscal periods" subtitle="Per company code. Closed periods reject all postings; a fiscal year closed at year end cannot be reopened."
              actions={<button className="btn" onClick={() => run(() => api.addFiscalYear(company, next))}>Add {fyLabel(next)}</button>} />
            <Errors errors={errors} />
            {years.map((y) => (
              <Card key={y} title={fyLabel(y)}>
                <TileGrid kind="mini">
                  {periods.filter((p) => p.fy === y).sort((a, b) => a.id.localeCompare(b.id)).map((p) => (
                    <Tile key={p.id} kind="mini" dense fill={p.status === 'CLOSED' ? 'muted' : undefined}>
                      <div className="mono">{p.id}</div>
                      <Badge tone={p.status === 'OPEN' ? 'green' : 'red'}>{p.status}</Badge>
                      <button className="btn ghost" onClick={() => run(() => api.setPeriod(company, p.id, p.status === 'OPEN' ? 'CLOSED' : 'OPEN'))}>
                        {p.status === 'OPEN' ? 'Close' : 'Reopen'}
                      </button>
                    </Tile>
                  ))}
                </TileGrid>
              </Card>
            ))}
            <Card title="Activity log">
              {audit.length === 0 ? <p className="muted small">No master-data or period changes yet.</p> : (
                <table className="tbl compact"><tbody>
                  {[...audit].reverse().map((a, i) => (
                    <tr key={i}><td className="mono">{a.at.replace('T', ' ').slice(0, 19)}</td><td>{a.user}</td><td>{a.action}</td><td>{a.detail}</td></tr>
                  ))}
                </tbody></table>
              )}
            </Card>
          </>
        );
      }}
    </Async>
  );
}
