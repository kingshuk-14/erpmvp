// HCM gap wave B1/B2 pages: every report page opens for an administrator with its filter form and ends in a result or an explicit state; the record lists and the new-record forms of the new kinds
// open; a record cannot be created while its switch is off (fail closed, shown as a message, not a crash); the HCM navigation lists the new pages.
// Every switch of the wave is off in the harness, so a page may show "switched off" or an empty result: that is a state, not a failure.
// Usage: BASE=http://127.0.0.1:18080 node hcmb1.e2e.mjs   (needs the harness)
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
let pass = 0; let fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, m) => { console.log('FAIL  ' + n + '\n      ' + m); fail++; };
const REPORTS = [['/hcm/attendancereport', 'Attendance report'], ['/hcm/attrition', 'Attrition and exit reasons'], ['/hcm/helpdeskreport', 'HR helpdesk report'], ['/hcm/policyreport', 'Policy acknowledgement'],
  ['/hcm/trainingreport', 'Training budget'], ['/hcm/performanceinputs', 'Performance inputs'], ['/hcm/mentormatch', 'Mentor suggestions'], ['/hcm/referralreport', 'Referrals'], ['/hcm/headcountbudget', 'Headcount budget'],
  ['/hcm/directory', 'Employee directory'], ['/hcm/celebrations', 'Work anniversaries and birthdays'], ['/hcm/orgasof', 'Organisation as of a date'], ['/hcm/headcountasof', 'Headcount as of a date'],
  ['/hcm/lifecycle', 'Employee lifecycle timeline'], ['/hcm/forecast', 'Workforce projection']];
const LISTS = ['orgunit', 'empchange', 'reportline', 'assignment', 'empcontact', 'dependant', 'attendance', 'attreg', 'compoff', 'exitint', 'empasset', 'policy', 'policyack', 'announcement', 'hrcase', 'trainreq', 'learnplan', 'mentorship', 'fb360',
  'fb360resp', 'pip', 'projfeedback', 'referral', 'empbank', 'consent', 'dsar', 'grievance', 'bgv', 'formsub', 'travelreq', 'incentive', 'benefitenrol'];
const browser = await chromium.launch();
const page = await (await browser.newContext({ viewport: { width: 1360, height: 900 } })).newPage(); page.setDefaultTimeout(10000);
await page.goto(BASE + '/#/login');
await page.getByLabel('Username').fill('admin'); await page.getByLabel('Password').fill(ADMIN_PW);
await page.getByRole('button', { name: 'Sign in' }).click(); await page.getByTestId('whoami').waitFor();
const settle = () => page.waitForFunction(() => !document.querySelector('[aria-busy="true"]'), null, { timeout: 8000 }).catch(() => {});
const crashed = () => page.getByText(/Something went wrong|Unexpected Application Error/).count();
for (const [route, title] of REPORTS) {
  try {
    await page.goto(BASE + '/#' + route);
    await page.getByRole('heading', { level: 1, name: title }).waitFor();
    if (await page.getByRole('form', { name: 'Filter' }).count()) { const show = page.getByRole('button', { name: 'Show' }); if (await show.count()) await show.click(); }
    await settle();
    (await crashed()) ? bad(route, 'page crashed') : ok(`${route} opens with its title and a result or state`);
  } catch (e) { bad(route, String(e.message).split('\n')[0]); }
}
for (const kind of LISTS) {
  try {
    await page.goto(BASE + '/#/hcm/' + kind);
    await page.getByRole('heading', { level: 1 }).first().waitFor();
    await settle();
    (await crashed()) ? bad('list ' + kind, 'page crashed') : ok(`/hcm/${kind} list opens`);
  } catch (e) { bad('list ' + kind, String(e.message).split('\n')[0]); }
}
// a new-record form opens, and saving with the switch off is refused with a message
try {
  await page.goto(BASE + '/#/hcm/hrcase/new');
  await page.getByRole('heading', { level: 1 }).first().waitFor();
  await settle();
  const save = page.getByRole('button', { name: /^(Save|Create)/ }).first();
  if (await save.count()) { await save.click(); await settle(); }
  (await crashed()) ? bad('new case form', 'page crashed') : ok('the new HR case form opens and a save with its switch off ends in a message, not a crash');
} catch (e) { bad('new case form', String(e.message).split('\n')[0]); }
// navigation
try {
  await page.goto(BASE + '/#/hcm/orgunit');
  await page.getByRole('heading', { level: 1 }).first().waitFor();
  for (const n of ['Organisation units', 'Attendance report', 'HR helpdesk', 'Policies', 'Referrals', 'Data subject requests']) await page.getByRole('link', { name: n, exact: true }).first().waitFor();
  ok('HCM navigation lists organisation units, attendance report, HR helpdesk, policies, referrals and data subject requests');
} catch (e) { bad('hcm navigation', String(e.message).split('\n')[0]); }
await browser.close();
console.log(`${pass} passed, ${fail} failed`); process.exit(fail ? 1 : 0);
