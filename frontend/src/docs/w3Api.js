import { http, send, qs } from '../api.js';

/** Gap wave 3 platform and HCM endpoints (audit viewer and export, security events, data subject requests, HCM comp-off, pre-boarding, campaigns, reports, letters). */
const e = encodeURIComponent;
export const w3 = {
  auditEvents: (f) => http('GET', `/api/audit/events${qs(f)}`),
  auditExport: (f) => http('GET', `/api/audit/export${qs(f)}`),
  securitySummary: (days) => http('GET', `/api/audit/security/summary${qs({ days })}`),
  requestsOverdue: () => http('GET', '/api/privacy/requests/overdue'),
  compOffExpire: (dryRun) => send('POST', `/api/hcm/w3/compoff/expire${qs({ dryRun })}`, {}),
  preboardLink: (n) => send('POST', `/api/hcm/w3/onboarding/${e(n)}/link`, {}),
  preboardRevoke: (n) => send('POST', `/api/hcm/w3/onboarding/${e(n)}/link/revoke`, {}),
  runCampaigns: () => send('POST', '/api/hcm/w3/campaigns/run', {}),
  campaignReport: () => http('GET', '/api/hcm/w3/campaigns/report'),
  countryGaps: (country) => http('GET', `/api/hcm/w3/countrydata/gaps${qs({ country })}`),
  letterPdf: (n) => http('GET', `/api/hcm/w3/letters/${e(n)}/pdf`),
  retention: () => http('GET', '/api/hcm/w3/retention/report'),
  archiveList: (f) => http('GET', `/api/documents/archive${qs(f)}`),
  archiveDownload: (number) => http('GET', `/api/documents/archive/download${qs({ number })}`),
  archiveVerify: (number) => send('POST', `/api/documents/archive/verify${qs({ number })}`, {}),
  sessionIcs: (n) => http('GET', `/api/hcm/w3/sessions/${e(n)}/ics`),
  myLeaveIcs: (from, to) => http('GET', `/api/hcm/w3/leave/ics${qs({ from, to })}`),
  masterGaps: () => http('GET', '/api/hcm/w3/employeemaster/gaps'),
};
