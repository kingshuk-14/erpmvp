/** Admin Console > System: pure helpers (tone of an indicator, readable job state). */
export const SEVERITY_TONE = { OK: 'green', WARNING: 'orange', CRITICAL: 'red' };

export const jobState = (j) => {
  if (j.lastOutcome === 'FAILED') return 'Failed';
  if (j.stale) return 'Stale';
  if (!j.lastOutcome) return j.scheduled ? 'Not run yet' : 'Not scheduled';
  return j.scheduled ? 'OK' : 'Ran (not scheduled here)';
};

export const jobTone = (j) => ({ Failed: 'red', Stale: 'orange', OK: 'green' }[jobState(j)] ?? 'neutral');

export const everyText = (seconds) => (seconds % 3600 === 0 ? `${seconds / 3600} h` : seconds % 60 === 0 ? `${seconds / 60} min` : `${seconds} s`);

export const stamp = (iso) => (iso ? iso.replace('T', ' ').replace(/\.\d+Z$|Z$/, ' UTC') : '');

/** Indicators that are not OK first, then by key. */
export const sortIndicators = (list) => [...list].sort((a, b) => (a.severity === 'OK') - (b.severity === 'OK') || a.key.localeCompare(b.key));
