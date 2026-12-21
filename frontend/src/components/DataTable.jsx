import { useEffect, useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import Icon from './Icon.jsx';
import { Popover } from './Overlays.jsx';
import { Pagination } from './Nav.jsx';
import { EmptyState, ErrorState, SkeletonTable } from './States.jsx';
import TableViews from './TableViews.jsx';
import { restore, screenKey } from './tableViews.js';
import { cellText, cellValue, clampPage, filterRows, nextSort, paginate, sortRows } from './tableLogic.js';

/**
 * DataTable. columns: [{ key, header, accessor?(row), render?(row), sortValue?(row), filterValue?(row), align: 'left'|'right', sortable (default true),
 * filter (default true), mono, hidden (initially), width }]. Features: sticky header, click-to-sort (aria-sort), optional filter row, column chooser,
 * zebra, row selection, pagination, loading / error / empty states, horizontal overflow on small screens. Density follows the global setting
 * (cozy/compact) unless `dense` is set. `to(row)` makes the first cell a link to the detail page.
 */
export default function DataTable({
  columns, rows, rowKey = (r) => r.id ?? r.number, label, loading, error, onRetry, empty = 'Nothing to show.', emptyTitle,
  pageSize: initialSize = 25, paginated = true, filterRow = false, chooser = true, zebra = false, dense = false, selectable = false,
  onSelectionChange, to, onRowClick, toolbar, footer, initialSort = null, caption, savedViews = Boolean(label),
}) {
  const [sort, setSort] = useState(initialSort);
  const [filters, setFilters] = useState({});
  const [showFilters, setShowFilters] = useState(filterRow);
  const [hidden, setHidden] = useState(() => new Set(columns.filter((c) => c.hidden).map((c) => c.key)));
  const [page, setPage] = useState(1);
  const [size, setSize] = useState(initialSize);
  const [selected, setSelected] = useState(() => new Set());
  const screen = screenKey(typeof window === 'undefined' ? '' : window.location.hash, label);
  const applyView = (data) => { const r = restore(data, columns); setSort(r.sort); setFilters(r.filters); setShowFilters(Object.keys(r.filters).length > 0 || showFilters); setHidden(r.hidden); if (r.size) setSize(r.size); };
  const visible = columns.filter((c) => !hidden.has(c.key));
  const all = rows ?? [];
  const processed = useMemo(() => sortRows(filterRows(all, columns, filters), columns, sort), [all, columns, filters, sort]);
  const p = paginated ? clampPage(page, processed.length, size) : 1;
  const pageRows = paginated ? paginate(processed, p, size) : processed;
  useEffect(() => { setPage(1); }, [filters, sort, size]);
  useEffect(() => { onSelectionChange?.(all.filter((r) => selected.has(rowKey(r)))); }, [selected]);   // eslint-disable-line react-hooks/exhaustive-deps
  const toggle = (r) => setSelected((s) => { const n = new Set(s); const k = rowKey(r); if (n.has(k)) n.delete(k); else n.add(k); return n; });
  const pageKeys = pageRows.map(rowKey);
  const allOnPage = pageKeys.length > 0 && pageKeys.every((k) => selected.has(k));
  const togglePage = () => setSelected((s) => { const n = new Set(s); pageKeys.forEach((k) => (allOnPage ? n.delete(k) : n.add(k))); return n; });
  const sortable = (c) => c.sortable !== false;
  const ariaSort = (c) => (sort?.key === c.key ? (sort.dir === 'asc' ? 'ascending' : 'descending') : sortable(c) ? 'none' : undefined);
  const activeFilters = Object.values(filters).filter(Boolean).length;
  const colCount = visible.length + (selectable ? 1 : 0);

  return (
    <div className="dt">
      <div className="dt-toolbar">
        <div className="dt-toolbar-left">{toolbar}</div>
        <div className="dt-toolbar-right">
          <button type="button" className={`btn ghost sm${showFilters ? ' on' : ''}`} aria-pressed={showFilters} onClick={() => setShowFilters(!showFilters)}>
            <Icon name="filter" size={14} />Filters{activeFilters ? ` (${activeFilters})` : ''}
          </button>
          {savedViews && (
            <Popover buttonClass="btn ghost sm" icon="bookmark" label="Views" ariaLabel="Saved table views">
              {(close) => <TableViews screen={screen} close={close} onApply={applyView} getState={() => ({ sort, filters, hidden, size })} />}
            </Popover>
          )}
          {chooser && (
            <Popover buttonClass="btn ghost sm" icon="columns" label="Columns" ariaLabel="Choose columns">
              <fieldset className="dt-chooser"><legend className="sr-only">Visible columns</legend>
                {columns.map((c) => (
                  <label key={c.key} className="inline check"><input type="checkbox" checked={!hidden.has(c.key)} disabled={!hidden.has(c.key) && visible.length === 1}
                    onChange={() => setHidden((h) => { const n = new Set(h); if (n.has(c.key)) n.delete(c.key); else n.add(c.key); return n; })} />{typeof c.header === 'string' ? c.header : c.key}</label>
                ))}
              </fieldset>
            </Popover>
          )}
        </div>
      </div>
      <div className="dt-scroll" tabIndex={0} role="region" aria-label={label ? `${label} (scrollable)` : 'Table (scrollable)'} aria-busy={loading || undefined}>
        <table className={`tbl dt-table${zebra ? ' zebra' : ''}${dense ? ' compact' : ''}`} aria-label={label}>
          {caption && <caption className="sr-only">{caption}</caption>}
          <thead>
            <tr>
              {selectable && <th className="dt-sel"><input type="checkbox" checked={allOnPage} onChange={togglePage} aria-label="Select all rows on this page" /></th>}
              {visible.map((c) => (
                <th key={c.key} scope="col" aria-sort={ariaSort(c)} className={c.align === 'right' ? 'r' : ''} style={c.width ? { width: c.width } : undefined}>
                  {sortable(c) ? (
                    <button type="button" className="dt-sort" onClick={() => setSort(nextSort(sort, c.key))}>
                      {c.header}
                      <Icon name={sort?.key === c.key ? (sort.dir === 'asc' ? 'sort-up' : 'sort-down') : 'sort'} size={12} className={sort?.key === c.key ? 'on' : 'off'} />
                    </button>
                  ) : c.header}
                </th>
              ))}
            </tr>
            {showFilters && (
              <tr className="dt-filter-row">
                {selectable && <th />}
                {visible.map((c) => (
                  <th key={c.key}>{c.filter === false ? null : (
                    <input type="search" className="dt-filter" value={filters[c.key] ?? ''} aria-label={`Filter ${typeof c.header === 'string' ? c.header : c.key}`} placeholder="Filter"
                      onChange={(e) => setFilters((f) => ({ ...f, [c.key]: e.target.value }))} />
                  )}</th>
                ))}
              </tr>
            )}
          </thead>
          <tbody>
            {loading && !rows ? <tr><td colSpan={colCount}><SkeletonTable rows={5} cols={Math.min(visible.length, 5)} /></td></tr>
              : error ? <tr><td colSpan={colCount}><ErrorState errors={error.errors ?? [String(error)]} onRetry={onRetry} /></td></tr>
              : pageRows.length === 0 ? <tr><td colSpan={colCount}><EmptyState icon={activeFilters ? 'filter' : 'inbox'} title={activeFilters ? 'No rows match the filters' : emptyTitle}>{activeFilters ? 'Change or clear the filters to see more.' : empty}</EmptyState></td></tr>
              : pageRows.map((r) => {
                const k = rowKey(r); const sel = selected.has(k);
                return (
                  <tr key={k} className={`${sel ? 'selected' : ''}${onRowClick ? ' clickable' : ''}`} aria-selected={selectable ? sel : undefined} onClick={onRowClick ? () => onRowClick(r) : undefined}>
                    {selectable && <td className="dt-sel"><input type="checkbox" checked={sel} onChange={() => toggle(r)} aria-label={`Select row ${k}`} onClick={(e) => e.stopPropagation()} /></td>}
                    {visible.map((c, i) => {
                      const content = c.render ? c.render(r) : cellValue(c, r);
                      return (
                        <td key={c.key} className={`${c.align === 'right' ? 'r num' : ''}${c.mono ? ' mono' : ''}`}>
                          {i === 0 && to ? <Link to={to(r)}>{content}</Link> : (content === null || content === undefined || content === '' ? <span className="muted" aria-label="empty">–</span> : content)}
                        </td>
                      );
                    })}
                  </tr>
                );
              })}
          </tbody>
          {footer && !loading && !error && <tfoot>{footer(processed)}</tfoot>}
        </table>
      </div>
      {paginated && !error && processed.length > 0 && <Pagination page={p} pageSize={size} total={processed.length} onPage={setPage} onPageSize={setSize} />}
      {!paginated && !error && processed.length > 0 && <div className="dt-count small muted" aria-live="polite">{processed.length} row{processed.length === 1 ? '' : 's'}{processed.length !== all.length ? ` of ${all.length}` : ''}</div>}
      {selectable && selected.size > 0 && <div className="dt-count small" aria-live="polite">{selected.size} selected</div>}
    </div>
  );
}
export { cellText };
