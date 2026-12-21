/** Where a notification's related document opens: kinds of the HCM module only for now (others show the number without a link). */
export const relatedLink = (n) => {
  if (!n.relatedKind || !n.relatedNumber) return null;
  const hcm = ['LEAVE', 'RESIGNATION', 'EMPLOYEE', 'TIMESHEET', 'LEAVE_ADJUSTMENT', 'EMPSKILL'];
  return hcm.includes(n.relatedKind) ? `/hcm/${n.relatedKind.toLowerCase()}/${encodeURIComponent(n.relatedNumber)}` : null;
};

export const unreadBadge = (count) => (count > 99 ? '99+' : count > 0 ? String(count) : '');

/** How often the shell asks for the unread count while the tab is visible (PLATFORM-117). */
export const POLL_MS = 60_000;

/** How many notifications arrived between two unread counts (0 on the first reading or when the count fell). */
export const arrivals = (previous, now) => (previous == null || now <= previous ? 0 : now - previous);

export const arrivalMessage = (n) => (n === 1 ? 'You have 1 new notification.' : `You have ${n} new notifications.`);
