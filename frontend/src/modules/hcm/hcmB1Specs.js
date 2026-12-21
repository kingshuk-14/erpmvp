// HCM gap wave B1/B2 read-only report pages: one spec each, rendered by the generic A1Report page (modules/a1/A1Reports.jsx).
const today = () => new Date().toISOString().slice(0, 10);
const monthOf = () => new Date().toISOString().slice(0, 7);
const yearStart = () => `${new Date().toISOString().slice(0, 4)}-01-01`;
const year = () => String(new Date().getFullYear());

export const HCM_B1_SPECS = {
  'hcm-attendance-report': { title: 'Attendance report', subtitle: 'Per person and month: days in office, working from home, on duty, late marks, regularised days and working days with no record or leave. Needs hcm.attendance.enabled.',
    path: '/api/hcm/b1/attendance/report', fields: [['month', 'Month (YYYY-MM)', monthOf]] },
  'hcm-attrition': { title: 'Attrition and exit reasons', subtitle: 'People who left in the period, the attrition rate against the average headcount, and the split by exit reason and by voluntary or involuntary.',
    path: '/api/hcm/b1/attrition', fields: [['from', 'From (YYYY-MM-DD)', yearStart], ['to', 'To (YYYY-MM-DD)', today]] },
  'hcm-helpdesk-report': { title: 'HR helpdesk report', subtitle: 'Cases by category and status, cases past their answer date, and the average days to resolve.',
    path: '/api/hcm/b1/helpdesk/report', fields: [] },
  'hcm-policy-report': { title: 'Policy acknowledgement', subtitle: 'How many people acknowledged a policy and who is still outstanding.',
    path: '/api/hcm/b1/policies/:policy/report', fields: [['policy', 'Policy number (PL-…)', '']] },
  'hcm-training-report': { title: 'Training budget', subtitle: 'Each training budget against the approved and completed requests charged to it.',
    path: '/api/hcm/b1/training/report', fields: [] },
  'hcm-performance-inputs': { title: 'Performance inputs', subtitle: 'Project feedback average, trainings completed and an open improvement plan, for the people you may see. Inputs to a review, not a rating.',
    path: '/api/hcm/b1/performance-inputs', fields: [] },
  'hcm-mentor-match': { title: 'Mentor suggestions', subtitle: 'Mentors whose areas include the focus area and who have room, fewest mentees first.',
    path: '/api/hcm/b1/mentoring/match', fields: [['area', 'Focus area', ''], ['mentee', 'Mentee (employee number)', '']] },
  'hcm-referral-report': { title: 'Referrals', subtitle: 'Referrals by status and the referral bonuses that are payable now.',
    path: '/api/hcm/b1/referrals/report', fields: [] },
  'hcm-headcount-budget': { title: 'Headcount budget', subtitle: 'Approved heads against filled heads per cost centre or organisation unit. Needs hcm.headcount_budget.enabled.',
    path: '/api/hcm/b1/headcount-budget', fields: [['year', 'Year', year]] },
  'hcm-directory': { title: 'Employee directory', subtitle: 'Name, position, department and work email of active people. No personal data. Needs hcm.directory.enabled.',
    path: '/api/hcm/b1/directory', fields: [['q', 'Search', '']] },
  'hcm-celebrations': { title: 'Work anniversaries and birthdays', subtitle: 'Anniversaries of everyone and the birthdays of people who chose to show theirs, in the coming days.',
    path: '/api/hcm/b1/celebrations', fields: [] },
  'hcm-org-as-of': { title: 'Organisation as of a date', subtitle: 'The organisation units that existed on a date, with their parent, head and headcount. Needs hcm.orghistory.enabled.',
    path: '/api/hcm/b1/org/as-of', fields: [['date', 'Date (YYYY-MM-DD)', today]] },
  'hcm-headcount-as-of': { title: 'Headcount as of a date', subtitle: 'Active headcount on a date, grouped by cost centre, organisation unit or department.',
    path: '/api/hcm/b1/headcount/as-of', fields: [['date', 'Date (YYYY-MM-DD)', today], ['by', 'Group by', 'costCentre', ['costCentre', 'orgUnit', 'department']]] },
  'hcm-lifecycle': { title: 'Employee lifecycle timeline', subtitle: 'Joining, job changes, assignments, resignation, exit, assets, training and reviews of one person, oldest first. Needs hcm.lifecycle_trail.enabled.',
    path: '/api/hcm/b1/employees/:employee/lifecycle', fields: [['employee', 'Employee number', '']] },
  'hcm-forecast': { title: 'Workforce projection', subtitle: 'Month-by-month headcount from a plan scenario (hires and attrition per month). Needs hcm.workforce_forecast.enabled.',
    path: '/api/hcm/b1/workforce/forecast', fields: [['scenario', 'Plan scenario code', '']] },
};
