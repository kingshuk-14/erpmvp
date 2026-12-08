import { useEffect, useMemo, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { createPortal } from 'react-dom';
import Icon from '../components/Icon.jsx';
import { filterItems, groupItems, stepIndex } from './commandLogic.js';

/**
 * Command palette (Ctrl+K / Cmd+K): one search box over modules, dashboards, the current module's screens, admin sections, recent items and a few actions.
 * ARIA combobox + listbox: focus stays in the input, aria-activedescendant follows the arrow keys, Enter runs, Esc closes. Items: { id, title, group, icon, keywords, to | run }.
 */
export default function CommandPalette({ open, onClose, items }) {
  const nav = useNavigate();
  const [q, setQ] = useState('');
  const [active, setActive] = useState(0);
  const input = useRef(null);
  const list = useRef(null);
  const results = useMemo(() => filterItems(items, q), [items, q]);
  useEffect(() => { if (open) { setQ(''); setActive(0); const opener = document.activeElement; setTimeout(() => input.current?.focus(), 0); return () => opener?.focus?.(); } return undefined; }, [open]);
  useEffect(() => { setActive(0); }, [q]);
  useEffect(() => { list.current?.querySelector('[aria-selected="true"]')?.scrollIntoView?.({ block: 'nearest' }); }, [active]);
  if (!open) return null;
  const run = (it) => { onClose(); if (it.run) it.run(); else if (it.to) nav(it.to); };
  const key = (e) => {
    if (e.key === 'ArrowDown') { e.preventDefault(); setActive((i) => stepIndex(i, 1, results.length)); }
    else if (e.key === 'ArrowUp') { e.preventDefault(); setActive((i) => stepIndex(i, -1, results.length)); }
    else if (e.key === 'Enter') { e.preventDefault(); if (results[active]) run(results[active]); }
    else if (e.key === 'Escape') { e.preventDefault(); onClose(); }
    else if (e.key === 'Tab') e.preventDefault();
  };
  let n = -1;
  return createPortal(
    <div className="overlay palette-overlay" onMouseDown={(e) => { if (e.target === e.currentTarget) onClose(); }}>
      <div className="palette" role="dialog" aria-modal="true" aria-label="Search and commands">
        <div className="palette-input">
          <Icon name="search" size={18} />
          <input ref={input} value={q} onChange={(e) => setQ(e.target.value)} onKeyDown={key} placeholder="Search modules, screens, dashboards and actions" role="combobox" aria-expanded="true" aria-controls="palette-list"
            aria-activedescendant={results[active] ? `pal-${results[active].id}` : undefined} aria-label="Search" autoComplete="off" spellCheck="false" />
          <kbd className="kbd">Esc</kbd>
        </div>
        <div id="palette-list" className="palette-list" role="listbox" aria-label="Results" ref={list}>
          {results.length === 0 && <div className="empty">Nothing matches “{q}”.</div>}
          {groupItems(results).map((g) => (
            <div key={g.group} role="group" aria-label={g.group}>
              <div className="palette-group" aria-hidden="true">{g.group}</div>
              {g.items.map((it) => {
                n += 1; const idx = n;
                return (
                  <div key={it.id} id={`pal-${it.id}`} role="option" aria-selected={idx === active} className={`palette-item${idx === active ? ' on' : ''}`} onMouseMove={() => setActive(idx)} onClick={() => run(it)}>
                    <Icon name={it.icon ?? 'list'} size={16} /><span>{it.title}</span>{it.hint && <span className="muted small palette-hint">{it.hint}</span>}
                  </div>
                );
              })}
            </div>
          ))}
        </div>
        <div className="palette-foot small muted"><span><kbd className="kbd">↑</kbd><kbd className="kbd">↓</kbd> move</span><span><kbd className="kbd">Enter</kbd> open</span><span><kbd className="kbd">Ctrl</kbd>+<kbd className="kbd">K</kbd> toggle</span></div>
      </div>
    </div>, document.body);
}
