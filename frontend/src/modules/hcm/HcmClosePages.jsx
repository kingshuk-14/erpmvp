import { useState } from 'react';
import { Link } from 'react-router-dom';
import { Async, Card, Empty, PageHeader } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { Feedback, useAction } from '../../admin/common.jsx';
import { hcmClose } from './hcmCloseApi.js';

/** Horizontal bar chart in plain SVG; the same figures stay available as a table next to it. */
export function BarChart({ title, rows, labelKey, valueKey }) {
  if (!rows?.length) return null;
  const max = Math.max(1, ...rows.map((r) => Number(r[valueKey]) || 0));
  const h = 26, left = 150, width = 520;
  return (
    <svg role="img" aria-label={`Chart: ${title}`} viewBox={`0 0 ${left + width + 60} ${rows.length * h + 8}`} style={{ width: '100%', maxWidth: 760 }}>
      <title>{title}</title>
      {rows.map((r, i) => {
        const v = Number(r[valueKey]) || 0;
        return (
          <g key={String(r[labelKey])} transform={`translate(0 ${i * h + 4})`}>
            <text x={left - 8} y={15} textAnchor="end" fontSize="12" fill="currentColor">{String(r[labelKey])}</text>
            <rect x={left} y={2} width={Math.max(2, (v / max) * width)} height={18} rx={3} fill="#2f6fdb" data-testid="bar" />
            <text x={left + Math.max(2, (v / max) * width) + 6} y={15} fontSize="12" fill="currentColor">{v}</text>
          </g>
        );
      })}
    </svg>
  );
}

const iso = (d) => d.toISOString().slice(0, 10);
const addDays = (s, n) => { const d = new Date(`${s}T00:00:00Z`); d.setUTCDate(d.getUTCDate() + n); return iso(d); };

/** Who is away when, within the caller's scope (own team; everyone for HR). */
export function LeaveCalendar() {
  const [from, setFrom] = useState(() => { const d = new Date(); d.setUTCDate(1); return iso(d); });
  const to = addDays(from, 34);
  const q = useQuery(() => hcmClose.leaveCalendar(from, to), [from]);
  return (
    <>
      <PageHeader title="Team leave calendar" subtitle="Approved leave (A) and leave waiting for approval (?) of your team, five weeks from the start date. Weekends are shaded. Everyone with the HR scope sees all people." />
      <Card>
        <div className="actions">
          <label className="inline"><span className="muted">From</span><input aria-label="Calendar from" value={from} onChange={(e) => /^\d{4}-\d{2}-\d{2}$/.test(e.target.value) && setFrom(e.target.value)} /></label>
          <button className="btn" onClick={() => setFrom(addDays(from, -35))}>Previous</button>
          <button className="btn" onClick={() => setFrom(addDays(from, 35))}>Next</button>
        </div>
      </Card>
      <Async q={q}>{(c) => c.rows.length === 0 ? <Card><Empty>Nobody in your view has leave in this period.</Empty></Card> : (
        <Card title={`${c.from} to ${c.to}`}>
          <div style={{ overflowX: 'auto' }}>
            <table className="tbl compact" aria-label="Leave calendar">
              <thead><tr><th>Employee</th>{c.days.map((d) => <th key={d} className="r" style={{ padding: '2px 3px', fontSize: 11 }}>{d.slice(8)}</th>)}</tr></thead>
              <tbody>
                {c.rows.map((r) => (
                  <tr key={r.employee}><td><Link className="mono" to={`/hcm/employee/${r.employee}`}>{r.employee}</Link> {r.name}</td>
                    {c.days.map((d) => {
                      const l = r.leaves.find((x) => x.fromDate <= d && x.toDate >= d);
                      const wk = [0, 6].includes(new Date(`${d}T00:00:00Z`).getUTCDay());
                      return <td key={d} className="r" data-day={d} title={l ? `${l.leave} ${l.leaveType} ${l.status}` : ''} style={{ background: wk ? '#eef0f4' : undefined, padding: '2px 3px' }}>{l && !wk ? (l.status === 'APPROVED' ? 'A' : '?') : ''}</td>;
                    })}</tr>
                ))}
                <tr><th scope="row">People away (approved)</th>{c.days.map((d) => <td key={d} className="r num" style={{ padding: '2px 3px' }}>{c.awayPerDay[d] || ''}</td>)}</tr>
              </tbody>
            </table>
          </div>
          <p className="muted small">{c.people} people in your view.</p>
        </Card>
      )}</Async>
    </>
  );
}

/** Career-path graph of an employee: positions by number of steps from the current one, arrows for the configured moves, gaps to every step. */
export function CareerPath() {
  const [employee, setEmployee] = useState('');
  const [depth, setDepth] = useState('3');
  const [run, st] = useAction();
  const [g, setG] = useState(null);
  const load = async (e) => { e.preventDefault(); setG(await run(() => hcmClose.careerPath(employee, Number(depth)), 'Career path loaded.')); };
  const cols = {};
  (g?.nodes ?? []).forEach((n) => { (cols[n.depth] ??= []).push(n); });
  const colW = 230, rowH = 92, pos = {};
  Object.entries(cols).forEach(([d, ns]) => ns.forEach((n, i) => { pos[n.position] = { x: 20 + Number(d) * colW, y: 20 + i * rowH }; }));
  const rowsMax = Math.max(1, ...Object.values(cols).map((c) => c.length));
  const depthMax = Math.max(0, ...(g?.nodes ?? []).map((n) => n.depth));
  return (
    <>
      <PageHeader title="Career path" subtitle="Where a person can go from their position (moves are set on the positions, field Career path) and how far away each step is: missing competency levels against the requirements of that position." />
      <Feedback state={st} />
      <Card>
        <form className="form-grid" aria-label="Career path form" onSubmit={load}>
          <label>Employee *<input aria-label="Career path employee" value={employee} onChange={(e) => setEmployee(e.target.value)} placeholder="EE-0000001" /></label>
          <label>Steps<select aria-label="Career path steps" value={depth} onChange={(e) => setDepth(e.target.value)}>{[1, 2, 3, 4, 5].map((n) => <option key={n}>{n}</option>)}</select></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy || !employee}>Show career path</button></div>
        </form>
      </Card>
      {g && (
        <Card title={`${g.name} (${g.employee}) from ${g.start}`}>
          <svg role="img" aria-label="Career path graph" viewBox={`0 0 ${40 + (depthMax + 1) * colW} ${40 + rowsMax * rowH}`} style={{ width: '100%', maxWidth: 1000 }}>
            <defs><marker id="cp-arrow" markerWidth="8" markerHeight="8" refX="7" refY="4" orient="auto"><path d="M0,0 L8,4 L0,8 z" fill="#667" /></marker></defs>
            {g.edges.map((e) => {
              const a = pos[e.from], b = pos[e.to];
              if (!a || !b) return null;
              return <line key={`${e.from}-${e.to}`} data-edge={`${e.from}>${e.to}`} x1={a.x + 190} y1={a.y + 30} x2={b.x - 2} y2={b.y + 30} stroke="#667" strokeWidth="1.5" markerEnd="url(#cp-arrow)" />;
            })}
            {g.nodes.map((n) => (
              <g key={n.position} transform={`translate(${pos[n.position].x} ${pos[n.position].y})`} data-node={n.position}>
                <rect width="190" height="60" rx="6" fill={n.depth === 0 ? '#e7efff' : n.ready ? '#e4f5e8' : '#fff7e6'} stroke="#889" />
                <text x="8" y="18" fontSize="12" fontWeight="600">{n.title.slice(0, 26)}</text>
                <text x="8" y="34" fontSize="11" fill="#556">{n.position}{n.jobFamily ? ` | ${n.jobFamily}` : ''}</text>
                <text x="8" y="50" fontSize="11" fill="#334">{n.depth === 0 ? 'Current position' : n.requirements === 0 ? 'No requirements set' : n.ready ? 'Ready: no gaps' : `${n.gapCount} gap(s), ${n.gapLevels} level(s) missing`}</text>
              </g>
            ))}
          </svg>
          <table className="tbl compact" aria-label="Career path steps">
            <thead><tr><th>Position</th><th>Title</th><th className="r">Steps</th><th className="r">Requirements</th><th className="r">Competencies with a gap</th><th className="r">Levels missing</th></tr></thead>
            <tbody>{g.nodes.map((n) => <tr key={n.position}><td className="mono">{n.position}</td><td>{n.title}</td><td className="r">{n.depth}</td><td className="r">{n.requirements}</td><td className="r">{n.gapCount}</td><td className="r">{n.gapLevels}</td></tr>)}</tbody>
          </table>
        </Card>
      )}
    </>
  );
}

/** The few personal contact fields an employee may change themselves. */
export function ContactEditor({ profile, onSaved }) {
  const [run, st] = useAction();
  const [f, setF] = useState({ phone: profile.phone ?? '', emergencyContact: profile.emergencyContact ?? '', homeAddress: profile.homeAddress ?? '' });
  return (
    <form className="form-grid" aria-label="My contact data" onSubmit={async (e) => { e.preventDefault(); const r = await run(() => hcmClose.updateProfile(f), 'Saved.'); if (r) onSaved?.(r); }}>
      {st.errors.length > 0 && <Feedback state={{ errors: st.errors, done: '' }} />}
      <label>Phone<input aria-label="My phone" value={f.phone} onChange={(e) => setF({ ...f, phone: e.target.value })} /></label>
      <label>Emergency contact<input aria-label="My emergency contact" value={f.emergencyContact} onChange={(e) => setF({ ...f, emergencyContact: e.target.value })} /></label>
      <label>Home address<input aria-label="My home address" value={f.homeAddress} onChange={(e) => setF({ ...f, homeAddress: e.target.value })} /></label>
      <div className="self-end"><button className="btn" disabled={st.busy}>Save my contact data</button></div>
    </form>
  );
}

/** Calendar invitation (.ics) of an interview: any calendar program can import it. */
export function InterviewInvitation({ doc }) {
  const [run, st] = useAction();
  if (doc.status === 'CANCELLED') return null;
  const download = async () => {
    const f = await run(() => hcmClose.interviewIcs(doc.number), 'Invitation ready.');
    if (!f) return;
    const url = URL.createObjectURL(new Blob([f.content], { type: f.mediaType }));
    const a = document.createElement('a'); a.href = url; a.download = f.filename; a.click(); URL.revokeObjectURL(url);
  };
  return (
    <Card title="Calendar">
      <Feedback state={st} />
      <div className="actions"><button className="btn" disabled={st.busy} onClick={download}>Download calendar invitation (.ics)</button></div>
      <p className="muted small">An iCalendar file to import into any calendar. The time is a local time without a zone; there is no live connection to a calendar service.</p>
    </Card>
  );
}
