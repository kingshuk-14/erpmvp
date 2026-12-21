import { useEffect, useState } from 'react';
import { settings } from '../docs/docApi.js';
import { snapshot, viewsFor } from './tableViews.js';

/** Panel of the "Views" popover of a table: apply, save and remove saved views (PLATFORM-100). Mounted only while the popover is open, so a table costs nothing until it is used. */
export default function TableViews({ screen, getState, onApply, close }) {
  const [list, setList] = useState(null);
  const [name, setName] = useState('');
  const [msg, setMsg] = useState('');
  const [tick, setTick] = useState(0);
  useEffect(() => { let live = true; settings.list('VIEW').then((l) => live && setList(l)).catch((e) => live && setMsg(e.errors?.[0] ?? String(e))); return () => { live = false; }; }, [tick]);
  const mine = viewsFor(list, screen);
  const save = async (shared) => {
    setMsg('');
    try { await settings.save('VIEW', name.trim(), snapshot(screen, getState()), shared); setName(''); setTick(tick + 1); setMsg('View saved.'); }
    catch (e) { setMsg(e.errors?.[0] ?? String(e)); }
  };
  const remove = async (v) => { try { await settings.remove(v.id); setTick(tick + 1); setMsg('View removed.'); } catch (e) { setMsg(e.errors?.[0] ?? String(e)); } };
  return (
    <div className="dt-views">
      <ul className="plain" aria-label="Saved views">
        {list && mine.length === 0 && <li className="muted small">No saved views for this table.</li>}
        {mine.map((v) => (
          <li key={v.id} className="actions">
            <button type="button" className="btn ghost sm" aria-label={`Apply view ${v.name}`} onClick={() => { onApply(v.data); close?.(); }}>{v.name}{v.shared ? ' (shared)' : ''}</button>
            {v.mine && <button type="button" className="btn ghost sm" aria-label={`Remove view ${v.name}`} onClick={() => remove(v)}>Remove</button>}
          </li>
        ))}
      </ul>
      <label className="inline"><span className="muted small">Name</span><input aria-label="View name" value={name} maxLength={60} onChange={(e) => setName(e.target.value)} /></label>
      <button type="button" className="btn sm" disabled={!name.trim()} onClick={() => save(false)}>Save current view</button>
      {msg && <div className="small" role="status">{msg}</div>}
    </div>
  );
}
