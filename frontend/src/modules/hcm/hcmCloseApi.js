import { http, send, qs } from '../../api.js';

/** HCM close-out endpoints: team leave calendar, career path, self-service contact edit, compliance sweep. */
export const hcmClose = {
  leaveCalendar: (from, to) => http('GET', `/api/hcm/leave-calendar${qs({ from, to })}`),
  careerPath: (employee, depth) => http('GET', `/api/hcm/career-path${qs({ employee, depth })}`),
  updateProfile: (changes) => send('PUT', '/api/hcm/self/profile', changes),
  interviewIcs: (number) => http('GET', `/api/hcm/interviews/${encodeURIComponent(number)}/ics`),
  sweep: () => send('POST', '/api/hcm/learning/sweep', {}),
};
