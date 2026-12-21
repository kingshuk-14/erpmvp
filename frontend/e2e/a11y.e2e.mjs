// Lightweight accessibility check (axe-core is MPL-2.0, not on the permitted licence list, see DECISIONS.md): landmarks, headings, accessible names,
// duplicate ids, keyboard focus visibility and computed-colour contrast of every visible text node, in light and dark themes, on the main screens.
// Usage: BASE=http://127.0.0.1:18080 node a11y.e2e.mjs   (needs the harness; DEMO data optional)
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
let pass = 0; let fail = 0; let WARNS = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, m) => { console.log('FAIL  ' + n + '\n      ' + m); fail++; };

const ROUTES = ['/', '/dashboards', '/dashboards/finance', '/dashboards/sales', '/dashboards/projects', '/dashboards/hr', '/dashboards/procurement', '/dashboards/role/pmo', '/dashboards/role/finance-role', '/dashboards/drill', '/finance', '/finance/journal', '/finance/docs/payrun',
  '/admin/organisation', '/admin/users', '/admin/masterdata', '/admin/migration', '/mm/po', '/crm/opportunity', '/ps/portfolio', '/hcm/employee', '/hcm/utilisation', '/hcm/skillsearch', '/hcm/probation', '/hcm/employeereport', '/hcm/missingtimesheets', '/hcm/timeevaluation', '/approvals', '/notifications', '/admin/system', '/pp/terminal', '/pp/oee', '/pp/capacity',
  '/finance/asset-schedule', '/finance/due-schedule', '/co/reconciliation', '/co/period-report', '/ps/utilisation', '/ps/results-analysis', '/ps/billing-preview',
  // gap wave 2 platform and HCM pages
  '/admin/documents', '/admin/service-accounts', '/admin/emergency-access', '/admin/webhooks', '/admin/inbound', '/admin/legal-holds', '/admin/read-log', '/hcm/comparatio', '/hcm/rates', '/hcm/candidateduplicates', '/hcm/subjectactions', '/hcm/accesslog', '/hcm/offerlink',
  '/admin/audit', '/admin/archive', '/admin/security-events', '/admin/requests-overdue', '/admin/privacy/consent', '/admin/privacy/privacyreq', '/admin/ops-docs/drill', '/hcm/calendarfiles', '/hcm/compoffexpiry', '/hcm/preboardinglink', '/hcm/campaignreport', '/hcm/dataquality', '/hcm/retentionreport', '/hcm/letterpdf', '/hcm/nurturecamp', '/hcm/hrletter'];

/** Runs in the page: returns a list of problems. */
function audit() {
  const out = [];
  const vis = (el) => { const r = el.getBoundingClientRect(); const s = getComputedStyle(el); return r.width > 0 && r.height > 0 && s.visibility !== 'hidden' && s.display !== 'none'; };
  if (document.querySelectorAll('main, [role=main]').length !== 1) out.push(`expected one main landmark, found ${document.querySelectorAll('main, [role=main]').length}`);
  if (document.querySelectorAll('header[role=banner], body header').length < 1) out.push('no banner landmark');
  if (!document.querySelector('nav')) out.push('no navigation landmark');
  const navs = [...document.querySelectorAll('nav')].filter((n) => !n.getAttribute('aria-label') && !n.getAttribute('aria-labelledby'));
  if (navs.length) out.push(`${navs.length} <nav> without a name`);
  const h1 = [...document.querySelectorAll('h1, [role=heading][aria-level="1"]')].filter(vis); if (h1.length !== 1) out.push(`expected one visible <h1>, found ${h1.length}`);
  if (!document.querySelector('a.skip-link')) out.push('no skip link');
  const ids = {}; document.querySelectorAll('[id]').forEach((e) => { ids[e.id] = (ids[e.id] ?? 0) + 1; });
  Object.entries(ids).filter(([, n]) => n > 1).forEach(([id, n]) => out.push(`duplicate id ${id} x${n}`));
  // accessible names
  const nameOf = (el) => (el.getAttribute('aria-label') || (el.getAttribute('aria-labelledby') ? el.getAttribute('aria-labelledby').split(' ').map((i) => document.getElementById(i)?.textContent ?? '').join(' ') : '') || el.textContent || el.getAttribute('title') || el.getAttribute('alt') || '').trim();
  document.querySelectorAll('button, a[href], [role=button], [role=tab], [role=link]').forEach((el) => { if (vis(el) && !nameOf(el)) out.push(`unnamed ${el.tagName.toLowerCase()} ${el.className}`); });
  document.querySelectorAll('input:not([type=hidden]), select, textarea').forEach((el) => {
    if (!vis(el)) return;
    const labelled = el.getAttribute('aria-label') || el.getAttribute('aria-labelledby') || el.closest('label') || (el.id && document.querySelector(`label[for="${CSS.escape(el.id)}"]`)) || el.getAttribute('title');
    if (!labelled) out.push(`unlabelled ${el.tagName.toLowerCase()}[type=${el.type}] name=${el.name} class=${el.className}`);
  });
  document.querySelectorAll('img').forEach((el) => { if (vis(el) && !el.hasAttribute('alt')) out.push('img without alt'); });
  document.querySelectorAll('svg[role=img]').forEach((el) => { if (!nameOf(el) && !el.querySelector('title')) out.push('svg role=img without a name'); });
  document.querySelectorAll('table').forEach((t) => { if (vis(t) && !t.getAttribute('aria-label') && !t.querySelector('caption') && !t.closest('[aria-label]')) out.push('WARN table without a name'); });
  // contrast
  const parse = (c) => { const m = c.match(/rgba?\(([^)]+)\)/); if (!m) return null; const p = m[1].split(/[ ,/]+/).filter(Boolean).map(Number); return { r: p[0], g: p[1], b: p[2], a: p[3] ?? 1 }; };
  const bgOf = (el) => {
    let layers = []; for (let e = el; e; e = e.parentElement) { const c = parse(getComputedStyle(e).backgroundColor); if (c && c.a > 0) { layers.push(c); if (c.a >= 1) break; } }
    let base = { r: 255, g: 255, b: 255 }; if (!layers.length || layers[layers.length - 1].a < 1) base = parse(getComputedStyle(document.body).backgroundColor) ?? base;
    for (let i = layers.length - 1; i >= 0; i--) { const l = layers[i]; base = { r: l.r * l.a + base.r * (1 - l.a), g: l.g * l.a + base.g * (1 - l.a), b: l.b * l.a + base.b * (1 - l.a) }; }
    return base;
  };
  const lum = ({ r, g, b }) => { const f = (v) => { v /= 255; return v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4; }; return 0.2126 * f(r) + 0.7152 * f(g) + 0.0722 * f(b); };
  const seen = new Set(); let n = 0;
  const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
  while (walker.nextNode()) {
    const t = walker.currentNode; const txt = t.textContent.trim(); const el = t.parentElement;
    if (!txt || !el || !vis(el) || ['SCRIPT', 'STYLE', 'OPTION'].includes(el.tagName) || el.closest('.sr-only, [aria-hidden=true], [disabled]')) continue;
    const s = getComputedStyle(el); if (+s.opacity < 1) continue;
    const fg = parse(s.color); if (!fg) continue; const bg = bgOf(el);
    const blend = { r: fg.r * fg.a + bg.r * (1 - fg.a), g: fg.g * fg.a + bg.g * (1 - fg.a), b: fg.b * fg.a + bg.b * (1 - fg.a) };
    const [a, b] = [lum(blend), lum(bg)].sort((x, y) => y - x); const ratio = (a + 0.05) / (b + 0.05);
    const size = parseFloat(s.fontSize); const large = size >= 24 || (size >= 18.66 && +s.fontWeight >= 700);
    const key = `${el.className}|${s.color}|${bg.r | 0},${bg.g | 0},${bg.b | 0}`;
    if (ratio < (large ? 3 : 4.5) && !seen.has(key)) { seen.add(key); if (n++ < 6) out.push(`contrast ${ratio.toFixed(2)} "${txt.slice(0, 30)}" in <${el.tagName.toLowerCase()} class="${el.className}"> ${s.color} on rgb(${bg.r | 0},${bg.g | 0},${bg.b | 0})`); }
  }
  return out;
}

const browser = await chromium.launch();
for (const theme of ['light', 'dark']) {
  const ctx = await browser.newContext({ viewport: { width: 1360, height: 900 }, colorScheme: theme });
  const page = await ctx.newPage(); page.setDefaultTimeout(10000);
  await page.goto(BASE + '/#/login');
  // login screen
  await page.getByLabel('Username').waitFor();
  const loginProblems = await page.evaluate(audit);
  const lp = loginProblems.filter((p) => !/<nav>|navigation landmark|skip link|banner/.test(p));
  lp.length ? bad(`login (${theme})`, lp.join('\n      ')) : ok(`login (${theme})`);
  await page.getByLabel('Username').fill('admin'); await page.getByLabel('Password').fill(ADMIN_PW);
  await page.getByRole('button', { name: 'Sign in' }).click(); await page.getByTestId('whoami').waitFor();
  await page.evaluate((c) => localStorage.setItem('alphavyne.ui.company', c), 'DM01');
  for (const r of ROUTES) {
    await page.goto(BASE + '/#' + r); await page.waitForTimeout(1200);
    try { await page.getByRole('main').waitFor(); } catch { /* reported by audit */ }
    await page.waitForFunction(() => !document.querySelector('[aria-busy="true"]'), null, { timeout: 8000 }).catch(() => {});
    const problems = await page.evaluate(audit);
    const hard = problems.filter((x) => !x.startsWith('WARN')); const warn = problems.length - hard.length; WARNS += warn;
    hard.length ? bad(`${r} (${theme})`, hard.join('\n      ')) : ok(`${r} (${theme})${warn ? ` [${warn} unnamed data table(s): warning]` : ''}`);
  }
  // keyboard: Tab reaches the skip link first and focus is visibly outlined
  await page.goto(BASE + '/#/dashboards'); await page.waitForTimeout(800);
  await page.keyboard.press('Tab');
  const first = await page.evaluate(() => { const e = document.activeElement; const s = getComputedStyle(e); return { cls: e.className, outline: s.outlineStyle + ' ' + s.outlineWidth }; });
  /skip-link/.test(first.cls) ? ok(`first Tab stop is the skip link (${theme})`) : bad(`first Tab stop (${theme})`, JSON.stringify(first));
  await page.keyboard.press('Tab'); await page.keyboard.press('Tab');
  const ring = await page.evaluate(() => { const s = getComputedStyle(document.activeElement); return s.outlineStyle !== 'none' && parseFloat(s.outlineWidth) >= 2; });
  ring ? ok(`focus ring is visible (${theme})`) : bad(`focus ring (${theme})`, 'activeElement has no outline');
  // PLATFORM-142: a change of page is announced to screen readers through a polite live region
  await page.goto(BASE + '/#/admin/organisation'); await page.getByRole('main').waitFor();
  await page.getByRole('link', { name: 'Audit log' }).first().click();
  await page.waitForFunction(() => /Audit log/.test(document.querySelector('[data-testid=route-announcer]')?.textContent ?? ''), null, { timeout: 5000 })
    .then(() => ok(`page change is announced (${theme})`)).catch(() => bad(`page change announcement (${theme})`, 'the live region did not name the new page'));
  const live = await page.evaluate(() => { const e = document.querySelector('[data-testid=route-announcer]'); return e ? { role: e.getAttribute('role'), live: e.getAttribute('aria-live') } : null; });
  live && live.role === 'status' && live.live === 'polite' ? ok(`announcer is a polite status region (${theme})`) : bad(`announcer region (${theme})`, JSON.stringify(live));
  // command palette opens with Ctrl+K and closes with Escape, focus returns
  await page.keyboard.press('Control+k'); await page.getByRole('dialog', { name: 'Search and commands' }).waitFor();
  await page.getByRole('combobox', { name: 'Search' }).fill('finance'); await page.getByRole('dialog', { name: 'Search and commands' }).getByRole('option').first().waitFor();
  await page.keyboard.press('Escape'); await page.getByRole('dialog', { name: 'Search and commands' }).waitFor({ state: 'detached' });
  ok(`command palette keyboard flow (${theme})`);
  await ctx.close();
}
await browser.close();
console.log(`\na11y: passed=${pass} failed=${fail} warnings(unnamed tables)=${WARNS}`);
process.exit(fail ? 1 : 0);
