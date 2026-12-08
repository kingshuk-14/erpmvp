import { Badge } from './ui.jsx';

/** WP-16: states in which a feature is NOT doing what a green tick would suggest. Rendered amber with the reason and the missing approval, never as plain text or an empty grid. */
export const AMBER_STATES = ['NOT_CONFIGURED', 'NO_ADAPTER', 'NOT_TRANSMITTED'];

const LABEL = { NOT_CONFIGURED: 'Not configured', NO_ADAPTER: 'No adapter installed', NOT_TRANSMITTED: 'Not transmitted' };

/** The amber state a value starts with ("NOT_TRANSMITTED (reason ...)", "NO_ADAPTER: ..."), or null. */
export function amberOf(value) {
  if (typeof value !== 'string') return null;
  const m = /^(NOT_CONFIGURED|NO_ADAPTER|NOT_TRANSMITTED)\b/.exec(value.trim());
  return m ? m[1] : null;
}

/** Approval ids named in a text ("A-17", "A-606"), in order of appearance, without duplicates. */
export function approvalIds(text) {
  return [...new Set(String(text ?? '').match(/\bA-\d{2,3}\b/g) ?? [])];
}

/** Reason text of a value: what follows the state name, trimmed of separators and wrapping brackets. */
export function reasonOf(value) {
  return String(value ?? '').trim().replace(/^(NOT_CONFIGURED|NO_ADAPTER|NOT_TRANSMITTED)\b\s*[:\-]?\s*/, '').replace(/^\((.*)\)$/s, '$1').trim();
}

/** `state` is one of AMBER_STATES; `reason` explains it; the approval ids are taken from `approvals` or, when absent, from the reason. */
export function AmberState({ state, reason, approvals }) {
  const ids = approvals ?? approvalIds(reason);
  return (
    <span className="amber-state" role="status" data-state={state}>
      <Badge tone="orange" title={state}>{LABEL[state] ?? state}</Badge>
      <span className="amber-reason">{reason || 'No reason was recorded.'}</span>
      <span className="amber-approval">{ids.length ? `Missing approval: ${ids.join(', ')}` : 'Missing approval: none recorded'}</span>
    </span>
  );
}

/** Banner of a parked module (configuration list module.parked). */
export function ParkedBanner({ message }) {
  return <div className="alert amber" role="note" data-testid="parked-banner"><strong>{message}</strong></div>;
}
