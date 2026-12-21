import { Link } from 'react-router-dom';
import Icon from './Icon.jsx';

const TONE_CLASS = { success: 'green', warning: 'orange', error: 'red', info: 'brown', neutral: 'gray', brand: 'maroon', green: 'green', orange: 'orange', red: 'red', brown: 'brown', gray: 'gray', maroon: 'maroon' };

/** Status chip: text + tone + a glyph drawn by CSS, so the meaning never depends on colour alone. Accepts semantic (success|warning|error|info|neutral|brand) and legacy (green|orange|red|brown|gray|maroon) tones. */
export function StatusChip({ tone = 'neutral', children, title }) {
  return <span className={`badge ${TONE_CLASS[tone] ?? 'gray'}`} title={title}>{children}</span>;
}

/** KPI tile: the shared StatTile (components/Tile.jsx); the old name is kept so pages and tests keep working. */
export { StatTile as KpiTile } from './Tile.jsx';

/** SAP-style object page header: title, subtitle, status chip(s), key attributes, actions, optional tabs below. */
export function ObjectHeader({ title, subtitle, status, attributes = [], actions, back, children }) {
  return (
    <section className="object-header" aria-label="Object header">
      {back && <Link to={back.to} className="object-back"><Icon name="chevron-left" size={14} />{back.label}</Link>}
      <div className="object-top">
        <div className="object-title">
          <h1>{title}</h1>
          {status}
        </div>
        {actions && <div className="page-actions">{actions}</div>}
      </div>
      {subtitle && <p className="muted object-sub">{subtitle}</p>}
      {attributes.length > 0 && (
        <dl className="object-attrs">
          {attributes.filter((a) => a.value !== undefined && a.value !== null && a.value !== '').map((a) => (
            <div key={a.label}><dt>{a.label}</dt><dd>{a.value}</dd></div>
          ))}
        </dl>
      )}
      {children}
    </section>
  );
}
