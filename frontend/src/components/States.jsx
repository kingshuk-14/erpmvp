import Icon from './Icon.jsx';
import { Button } from './Button.jsx';

/** Placeholder block while data loads. Purely visual: the surrounding region carries aria-busy. */
export const Skeleton = ({ w = '100%', h = 14, r, className = '', style }) =>
  <span className={`skeleton ${className}`} aria-hidden="true" style={{ width: w, height: h, borderRadius: r, ...style }} />;

export function SkeletonTable({ rows = 5, cols = 4 }) {
  return (
    <div className="skeleton-table" role="status" aria-live="polite" aria-busy="true">
      <span className="sr-only">Loading…</span>
      {Array.from({ length: rows }, (_, i) => (
        <div className="skeleton-row" key={i} aria-hidden="true">{Array.from({ length: cols }, (_, j) => <Skeleton key={j} w={j === 0 ? '60%' : '80%'} />)}</div>
      ))}
    </div>
  );
}

/** Whole-card loading state (used by dashboard widgets and Async). */
export const SkeletonBlock = ({ lines = 3, h = 14 }) => (
  <div className="skeleton-block" role="status" aria-live="polite" aria-busy="true">
    <span className="sr-only">Loading…</span>
    {Array.from({ length: lines }, (_, i) => <Skeleton key={i} h={h} w={`${90 - i * 14}%`} />)}
  </div>
);

/** Nothing to show (yet). */
export function EmptyState({ icon = 'inbox', title, children, action }) {
  return (
    <div className="state empty-state">
      <Icon name={icon} size={32} className="state-icon" />
      {title && <strong className="state-title">{title}</strong>}
      {children && <div className="state-body">{children}</div>}
      {action}
    </div>
  );
}

/** The call failed. `errors` is the API's error list. */
export function ErrorState({ errors, title = 'Could not load data', onRetry }) {
  const list = Array.isArray(errors) ? errors : [String(errors ?? 'Unknown error')];
  return (
    <div className="state error-state" role="alert">
      <Icon name="x-circle" size={28} className="state-icon" />
      <strong className="state-title">{title}</strong>
      <ul className="state-list">{list.map((e) => <li key={e}>{e}</li>)}</ul>
      {onRetry && <Button size="sm" icon="refresh" onClick={onRetry}>Retry</Button>}
    </div>
  );
}

/** Amber state for a capability that is switched off, unconfigured or deliberately not connected ("not configured", "not transmitted"). Never shown as an error and never as success. */
export function NotConfigured({ title = 'Not configured', children, action, compact }) {
  return (
    <div className={`state notconfigured${compact ? ' compact' : ''}`} role="status">
      <Icon name="alert" size={compact ? 18 : 28} className="state-icon" />
      <div>
        <strong className="state-title">{title}</strong>
        {children && <div className="state-body">{children}</div>}
        {action}
      </div>
    </div>
  );
}
