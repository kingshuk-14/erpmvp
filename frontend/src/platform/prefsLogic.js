/** Preview helpers of the preferences page (PLATFORM-085/086): format a sample date and number the way the chosen preferences say. */
export const TIME_ZONES = ['Asia/Kolkata', 'UTC', 'Europe/London', 'Europe/Berlin', 'Europe/Madrid', 'America/New_York', 'America/Chicago', 'America/Los_Angeles', 'Asia/Dubai', 'Asia/Singapore'];

const SAMPLE = new Date(Date.UTC(2026, 10, 19, 14, 30));

/** The sample instant as "date time zone" in the chosen date order and time zone. */
export function sampleDate(p) {
  const parts = new Intl.DateTimeFormat('en-GB', { timeZone: p.timeZone, year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hourCycle: 'h23' }).formatToParts(SAMPLE);
  const g = (t) => parts.find((x) => x.type === t)?.value ?? '';
  const d = { DMY: `${g('day')}-${g('month')}-${g('year')}`, MDY: `${g('month')}-${g('day')}-${g('year')}`, YMD: `${g('year')}-${g('month')}-${g('day')}` }[p.dateFormat] ?? `${g('day')}-${g('month')}-${g('year')}`;
  return `${d} ${g('hour')}:${g('minute')} (${p.timeZone})`;
}

/** 1234567.5 with Indian (lakh/crore) or Western grouping. */
export function sampleNumber(p, n = 1234567.5) {
  const [int, dec] = n.toFixed(2).split('.');
  if (p.numberGrouping === 'WESTERN') return `${int.replace(/\B(?=(\d{3})+(?!\d))/g, ',')}.${dec}`;
  const last3 = int.slice(-3), rest = int.slice(0, -3);
  return `${rest ? rest.replace(/\B(?=(\d{2})+(?!\d))/g, ',') + ',' : ''}${last3}.${dec}`;
}

/** Where to send the user right after sign-in: only from the launcher root and only to a plain in-app path. */
export const landingTarget = (p, pathname) => (pathname === '/' && p?.landingPage && /^\/[A-Za-z0-9/_-]*$/.test(p.landingPage) && p.landingPage !== '/' ? p.landingPage : null);
