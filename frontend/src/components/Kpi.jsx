import { Link } from 'react-router-dom';
import Icon from './Icon.jsx';
import { Skeleton } from './States.jsx';
import { Sparkline } from '../charts/Sparkline.jsx';

const TONE_CLASS = { success: 'green', warning: 'orange', error: 'red', info: 'brown', neutral: 'gray', brand: 'maroon', green: 'green', orange: 'orange', red: 'red', brown: 'brown', gray: 'gray', maroon: 'maroon' };

/** Status chip: text + tone + a glyph drawn by CSS, so the meaning never depends on colour alone. Accepts semantic (success|warning|error|info|neutral|brand) and legacy (green|orange|red|brown|gray|maroon) tones. */
export function StatusChip({ tone = 'neutral', children, title }) {
  return <span className={`badge ${TONE_CLASS[tone] ?? 'gray'}`} title={title}>{children}</span>;
}

/**
 * KPI tile: label, headline value, optional trend (delta text + direction up|down|flat, `good` says which direction is favourable),
 * sparkline data (plain numbers), hint, and a drill-down link. States: loading, error, notConfigured (amber), empty.
 */
export function KpiTile({ label, value, unit, hint, delta, direction, good = 'up', spark, to, tone, loading, error, notConfigured, className = '' }) {
  const body = (
    <>
      <div className="kpi-label">{label}</div>
      {loading ? <Skeleton h={28} w="60%" style={{ margin: '6px 0' }} />
        : notConfigured ? <div className="kpi-nc"><Icon name="alert" size={16} /> {typeof notConfigured === 'string' ? notConfigured : 'Not configured'}</div>
        : error ? <div className="kpi-err"><Icon name="x-circle" size={16} /> {typeof error === 'string' ? error : 'Unavailable'}</div>
        : (
          <div className="kpi-main">
            <span className="kpi-value num">{value ?? '–'}{unit && <span className="kpi-unit"> {unit}</span>}</span>
            {spark && spark.length > 1 && <Sparkline data={spark} label={`${label} trend`} className="kpi-spark" />}
          </div>
        )}
      {!loading && !error && !notConfigured && (delta || hint) && (
        <div className="kpi-foot">
          {delta && (
            <span className={`kpi-delta ${direction === 'flat' || !direction ? 'flat' : direction === good ? 'fav' : 'unfav'}`}>
              <Icon name={direction === 'up' ? 'arrow-up' : direction === 'down' ? 'arrow-down' : 'minus'} size={12} />
              <span className="sr-only">{direction === 'up' ? 'Up' : direction === 'down' ? 'Down' : 'No change'}: </span>{delta}
            </span>
          )}
          {hint && <span className="kpi-hint">{hint}</span>}
        </div>
      )}
    </>
  );
  const cls = `kpi ${tone ? `kpi-${tone}` : ''} ${to ? 'kpi-link' : ''} ${className}`;
  return to ? <Link to={to} className={cls}>{body}</Link> : <div className={cls}>{body}</div>;
}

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
