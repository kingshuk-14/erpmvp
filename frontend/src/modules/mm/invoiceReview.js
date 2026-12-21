/** Pure helpers of the invoice review page (FI-002), unit tested. */
export function reviewLabel(r) {
  if (r.error) return 'Cannot be matched';
  if (r.status === 'BLOCKED') return 'Blocked';
  return r.clean ? 'Draft, matches' : 'Draft, differences';
}

export function reviewTone(r) {
  if (r.error) return 'error';
  if (r.status === 'BLOCKED') return 'warning';
  return r.clean ? 'success' : 'warning';
}

/** Which of the invoice's own actions the page offers: a draft that matches is posted, a draft with differences is blocked, a blocked invoice is released or rejected. */
export function canAct(r, action, can) {
  if (r.error) return false;
  if (action === 'post') return r.status === 'DRAFT' && r.clean && can('mm.iv.post');
  if (action === 'park') return r.status === 'DRAFT' && !r.clean && can('mm.iv.post');
  if (action === 'release' || action === 'reject') return r.status === 'BLOCKED' && can('mm.iv.release');
  return false;
}
