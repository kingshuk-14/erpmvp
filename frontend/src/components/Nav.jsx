import { useRef } from 'react';
import { Link } from 'react-router-dom';
import Icon from './Icon.jsx';

/** Accessible tabs (WAI-ARIA tabs pattern: arrow keys, Home/End, roving tabindex). Render the panel with <TabPanel>. */
export function Tabs({ tabs, value, onChange, label = 'Sections', idPrefix = 'tab' }) {
  const refs = useRef({});
  const move = (e, i) => {
    const n = tabs.length; let j = null;
    if (e.key === 'ArrowRight') j = (i + 1) % n; else if (e.key === 'ArrowLeft') j = (i - 1 + n) % n; else if (e.key === 'Home') j = 0; else if (e.key === 'End') j = n - 1;
    if (j === null) return;
    e.preventDefault(); onChange(tabs[j].id); refs.current[tabs[j].id]?.focus();
  };
  return (
    <div className="tablist" role="tablist" aria-label={label}>
      {tabs.map((t, i) => (
        <button key={t.id} type="button" role="tab" id={`${idPrefix}-${t.id}`} aria-selected={value === t.id} aria-controls={`${idPrefix}-panel-${t.id}`}
          tabIndex={value === t.id ? 0 : -1} ref={(el) => { refs.current[t.id] = el; }} className={`tab${value === t.id ? ' on' : ''}`}
          onClick={() => onChange(t.id)} onKeyDown={(e) => move(e, i)}>
          {t.label}{t.count !== undefined && <span className="tab-count">{t.count}</span>}
        </button>
      ))}
    </div>
  );
}
export const TabPanel = ({ id, value, idPrefix = 'tab', children }) =>
  value === id ? <div role="tabpanel" id={`${idPrefix}-panel-${id}`} aria-labelledby={`${idPrefix}-${id}`} tabIndex={0} className="tabpanel">{children}</div> : null;

/** Breadcrumbs: items [{label, to?}]; the last item is the current page. */
export function Breadcrumbs({ items }) {
  if (!items?.length) return null;
  return (
    <nav className="breadcrumbs" aria-label="Breadcrumb">
      <ol>
        {items.map((it, i) => {
          const last = i === items.length - 1;
          return (
            <li key={`${it.label}-${i}`}>
              {last || !it.to ? <span aria-current={last ? 'page' : undefined}>{it.label}</span> : <Link to={it.to}>{it.label}</Link>}
              {!last && <Icon name="chevron-right" size={12} className="crumb-sep" />}
            </li>
          );
        })}
      </ol>
    </nav>
  );
}

/** Pagination: 1-based page. Shows "from-to of total", prev/next, optional page-size select. */
export function Pagination({ page, pageSize, total, onPage, onPageSize, sizes = [10, 25, 50, 100] }) {
  const pages = Math.max(1, Math.ceil(total / pageSize));
  const from = total === 0 ? 0 : (page - 1) * pageSize + 1;
  const to = Math.min(total, page * pageSize);
  return (
    <nav className="pagination" aria-label="Pagination">
      <span className="pagination-info" aria-live="polite">{from}–{to} of {total}</span>
      {onPageSize && (
        <label className="inline small"><span className="muted">Rows</span>
          <select value={pageSize} onChange={(e) => onPageSize(Number(e.target.value))} aria-label="Rows per page">{sizes.map((s) => <option key={s} value={s}>{s}</option>)}</select>
        </label>
      )}
      <button type="button" className="btn icon ghost" onClick={() => onPage(page - 1)} disabled={page <= 1} aria-label="Previous page" title="Previous page"><Icon name="chevron-left" size={16} /></button>
      <span className="small">Page {page} of {pages}</span>
      <button type="button" className="btn icon ghost" onClick={() => onPage(page + 1)} disabled={page >= pages} aria-label="Next page" title="Next page"><Icon name="chevron-right" size={16} /></button>
    </nav>
  );
}

/** Filter bar: a labelled group of controls in one row (wraps on small screens) with an optional "Clear" action. */
export function FilterBar({ children, onClear, label = 'Filters' }) {
  return (
    <div className="filter-bar" role="group" aria-label={label}>
      {children}
      {onClear && <button type="button" className="btn ghost sm" onClick={onClear}>Clear filters</button>}
    </div>
  );
}
