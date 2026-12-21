import { http, send, qs } from '../../api.js';

/** HCM wave A1 report endpoints (utilisation, time evaluation, missing timesheets, probation, ad hoc report, skills search). */
export const hcmA1 = {
  utilisation: (from, to, costCentre) => http('GET', `/api/hcm/reports/utilisation${qs({ from, to, costCentre })}`),
  timeEvaluation: (employee, month) => http('GET', `/api/hcm/reports/time-evaluation${qs({ employee, month })}`),
  missing: (weekStart) => http('GET', `/api/hcm/reports/timesheets-missing${qs({ weekStart })}`),
  remind: (weekStart) => send('POST', `/api/hcm/reports/timesheets-remind${qs({ weekStart })}`, {}),
  probation: () => http('GET', '/api/hcm/reports/probation-due'),
  employees: (columns, status, costCentre, employmentType) => http('GET', `/api/hcm/reports/employees${qs({ columns, status, costCentre, employmentType })}`),
  employeesCsv: (columns, status, costCentre, employmentType) => http('GET', `/api/hcm/reports/employees/csv${qs({ columns, status, costCentre, employmentType })}`),
  skills: (skill, minLevel, certValid) => http('GET', `/api/hcm/skills/search${qs({ skill, minLevel, certValid })}`),
};
