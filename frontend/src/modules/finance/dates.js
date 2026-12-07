// Indian fiscal year runs 1 April – 31 March. Dates are ISO strings (YYYY-MM-DD),
// handled as strings to avoid timezone drift.

export const periodIdOf = (isoDate) => isoDate.slice(0, 7);

export function fiscalYearOf(isoDate) {
  const year = Number(isoDate.slice(0, 4));
  const month = Number(isoDate.slice(5, 7));
  return month >= 4 ? year : year - 1;
}

export const fyShort = (startYear) =>
  `${String(startYear % 100).padStart(2, '0')}-${String((startYear + 1) % 100).padStart(2, '0')}`;

export const fyLabel = (startYear) => `FY ${startYear}-${String((startYear + 1) % 100).padStart(2, '0')}`;

const pad2 = (n) => String(n).padStart(2, '0');
// startMonth is the company's fiscal-year start month (4 = April, the Indian default).
export const fyStart = (startYear, startMonth = 4) => `${startYear}-${pad2(startMonth)}-01`;
export function fyEnd(startYear, startMonth = 4) {
  const lastMonthIndex = startMonth - 1 + 11;                       // 0-based month of the year's last month, may exceed 11
  const y = startYear + Math.floor(lastMonthIndex / 12);
  const m = (lastMonthIndex % 12) + 1;
  const lastDay = new Date(Date.UTC(y, m, 0)).getUTCDate();          // day 0 of the next month
  return `${y}-${pad2(m)}-${pad2(lastDay)}`;
}

export function generatePeriods(startYear) {
  const months = [4, 5, 6, 7, 8, 9, 10, 11, 12, 1, 2, 3];
  const out = {};
  for (const m of months) {
    const y = m >= 4 ? startYear : startYear + 1;
    const id = `${y}-${String(m).padStart(2, '0')}`;
    out[id] = { id, fy: startYear, status: 'OPEN' };
  }
  return out;
}

export const todayISO = () => new Date().toISOString().slice(0, 10);
