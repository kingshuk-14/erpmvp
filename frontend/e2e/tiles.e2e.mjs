// Tile geometry e2e: enforces the 'Tile standard' (docs/UI_GUIDE.md) on every page that shows tiles or cards, at four viewports.
// Run against the stand-in harness like the other suites: BASE=http://127.0.0.1:18080 node tiles.e2e.mjs
// Asserted per page and viewport: tiles of one grid row have equal height; tiles of one kind and span have equal width (1px); column and row gaps are the grid gap;
// padding is identical for every tile of a kind; title, value and subtitle (stat), head, description and footer (module), head and body (chart card) start at the same y in a row
// with the same font size; no slot text overflows or is clipped without a title attribute carrying the full text; no horizontal page scroll.
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? 'playwright');
const BASE = process.env.BASE ?? 'http://127.0.0.1:18080';
const ADMIN_PW = process.env.ADMIN_PW ?? 'Harness-Bootstrap-Pw-1';
const SHOTS = process.env.SHOTS ?? '/tmp/avb/shots';
import { mkdirSync } from 'node:fs';
mkdirSync(SHOTS, { recursive: true });

let pass = 0, fail = 0;
const ok = (n) => { console.log('PASS  ' + n); pass++; };
const bad = (n, e) => { console.log('FAIL  ' + n + '\n      ' + (e?.message ?? e).split('\n').slice(0, 12).join('\n      ')); fail++; };
async function step(name, fn) { try { await fn(); ok(name); } catch (e) { bad(name, e); } }

export const VIEWPORTS = [[1920, 1080], [1440, 900], [1280, 720], [768, 1024]];
// every page that shows tiles, KPI tiles, chart cards or repeated cards
export const PAGES = ['/', '/dashboards', '/dashboards/finance', '/dashboards/sales', '/dashboards/projects', '/dashboards/hr', '/dashboards/procurement',
  '/dashboards/role/pm', '/dashboards/role/pmo', '/dashboards/role/delivery-head', '/dashboards/role/finance-role',
  '/finance', '/finance/asset-register', '/finance/periods', '/finance/statements', '/finance/period-end', '/finance/tds', '/finance/tax', '/finance/treasury',
  '/hcm/analytics', '/hcm/planning', '/mm/invoice-review', '/mm/tracking', '/plm/traceability', '/pp/oee', '/pp/overview', '/qm/dashboard', '/qm/overview', '/qm/warranty-analysis', '/qm/worklist',
  '/src/analytics', '/co', '/co/dashboard', '/crm', '/crm/forecast', '/pm/reliability', '/ps/resources', '/admin/ai', '/admin/modules', '/admin/users', '/admin/sod', '/admin/masterdata', '/admin/security-events', '/admin/requests-overdue', '/hcm/retentionreport'];

/** Runs inside the page. Returns a list of violations (strings). */
function measure() {
  const out = [];
  const near = (a, b, t = 1) => Math.abs(a - b) <= t;
  const px = (v) => parseFloat(v) || 0;
  const tiles = [...document.querySelectorAll('.tile')].filter((e) => e.offsetParent !== null && !e.closest('.ai-panel'));
  const label = (e) => `${e.dataset.kind ?? ''}${e.className.toString().split(' ').filter((c) => /^tile-(stat|module|card|mini|plain)$/.test(c))[0] ?? ''}"${(e.querySelector('.tile-title')?.textContent ?? e.textContent).trim().slice(0, 26)}"`;
  // 1. grid rows
  for (const grid of document.querySelectorAll('.tile-grid')) {
    if (grid.offsetParent === null) continue;
    const kind = grid.dataset.kind; const cs = getComputedStyle(grid);
    const colGap = px(cs.columnGap), rowGap = px(cs.rowGap);
    const kids = [...grid.children].filter((c) => c.classList.contains('tile'));
    const rows = [];
    for (const k of kids) { const r = k.getBoundingClientRect(); const row = rows.find((x) => near(x.top, r.top, 2)); if (row) row.items.push(k); else rows.push({ top: r.top, items: [k] }); }
    rows.sort((a, b) => a.top - b.top);
    rows.forEach((row, ri) => {
      const rects = row.items.map((i) => i.getBoundingClientRect());
      const where = `[${kind} grid row ${ri + 1}]`;
      if (!rects.every((r) => near(r.height, rects[0].height))) out.push(`${where} unequal heights ${rects.map((r) => r.height.toFixed(1)).join('/')}`);
      const bySpan = new Map();
      row.items.forEach((it, i) => { const k = it.dataset.span ?? '1'; (bySpan.get(k) ?? bySpan.set(k, []).get(k)).push(rects[i].width); });
      for (const [span, ws] of bySpan) if (!ws.every((w) => near(w, ws[0]))) out.push(`${where} unequal widths for span ${span}: ${ws.map((w) => w.toFixed(1)).join('/')}`);
      const sorted = [...rects].sort((a, b) => a.left - b.left);
      for (let i = 1; i < sorted.length; i++) { const gap = sorted[i].left - sorted[i - 1].right; if (!near(gap, colGap)) out.push(`${where} column gap ${gap.toFixed(1)} != ${colGap}`); }
      if (ri > 0) { const prev = rows[ri - 1].items.map((i) => i.getBoundingClientRect().bottom); const gap = rects[0].top - Math.max(...prev); if (!near(gap, rowGap)) out.push(`${where} row gap ${gap.toFixed(1)} != ${rowGap}`); }
      if (rects.length > 1 || kind !== 'stat') {
        // slot alignment: the same slot starts at the same y in every tile of the row, with the same font size
        const slots = { stat: ['.tile-title', '.tile-value', '.tile-sub'], module: ['.tile-head', '.tile-desc', '.tile-foot'], chart: ['.tile-title', '.tile-body'], mini: [] }[kind] ?? [];
        for (const s of slots) {
          const found = row.items.map((it) => it.querySelector(s)).filter(Boolean);
          if (found.length < 2) continue;
          const ys = found.map((f) => f.getBoundingClientRect().top - row.top);
          if (!ys.every((y) => near(y, ys[0], 1.5))) out.push(`${where} slot ${s} offsets differ ${ys.map((y) => y.toFixed(1)).join('/')}`);
          const fs = found.map((f) => getComputedStyle(f).fontSize); if (!fs.every((f) => f === fs[0])) out.push(`${where} slot ${s} font sizes differ ${fs.join('/')}`);
        }
        if (kind === 'stat') { // value text baseline: same font and box top is enough because the value row has a fixed line height
          const vals = row.items.map((it) => it.querySelector('.tile-value')).filter(Boolean).map((v) => { const r = document.createRange(); r.selectNodeContents(v.firstChild ?? v); return r.getBoundingClientRect().bottom - row.top; });
          if (vals.length > 1 && !vals.every((v) => near(v, vals[0], 1.5))) out.push(`${where} value baselines differ ${vals.map((v) => v.toFixed(1)).join('/')}`);
        }
      }
    });
  }
  // 2. padding and surface: identical for every tile of a kind (dense tiles are a separate variant)
  const sig = new Map();
  for (const t of tiles) {
    const cs = getComputedStyle(t); const kind = [...t.classList].find((c) => /^tile-(stat|module|card|mini|plain)$/.test(c)) + (t.classList.contains('tile-dense') ? '-dense' : '') + (t.classList.contains('login') ? '-login' : '');
    const s = [cs.paddingTop, cs.paddingRight, cs.paddingBottom, cs.paddingLeft, cs.borderTopWidth, cs.borderTopLeftRadius, cs.boxShadow === 'none' ? 'none' : 'shadow'].join(' ');
    const e = sig.get(kind); if (!e) sig.set(kind, { s, t }); else if (e.s !== s) out.push(`[${kind}] padding/border/radius differ: ${label(e.t)} ${e.s} vs ${label(t)} ${s}`);
  }
  // 3. slot text must fit: no horizontal overflow; clipped (clamped) text must carry its full text in a title attribute
  for (const t of tiles) {
    for (const el of t.querySelectorAll('.tile-title,.tile-value,.tile-unit,.tile-sub,.tile-hint,.tile-desc,.tile-micro-value,.tile-micro-label,.tile-state,.tile-action,.tile-delta')) {
      if (el.offsetParent === null) continue;
      if (el.scrollWidth > el.clientWidth + 1 && getComputedStyle(el).display !== 'inline') out.push(`text overflows horizontally in ${label(t)}: "${el.textContent.trim().slice(0, 30)}" (${el.scrollWidth}>${el.clientWidth})`);
      if (el.scrollHeight > el.clientHeight + 1 && getComputedStyle(el).display !== 'inline') {
        const clamped = el.closest('[title]') || el.querySelector('[title]'); if (!clamped) out.push(`text clipped without a title in ${label(t)}: "${el.textContent.trim().slice(0, 30)}"`);
      }
    }
    const kids = [...t.children].filter((c) => getComputedStyle(c).position !== 'absolute' && c.offsetParent !== null).map((c) => c.getBoundingClientRect()).filter((r) => r.width && r.height);
    for (let i = 0; i < kids.length; i++) for (let j = i + 1; j < kids.length; j++) {
      const ox = Math.min(kids[i].right, kids[j].right) - Math.max(kids[i].left, kids[j].left), oy = Math.min(kids[i].bottom, kids[j].bottom) - Math.max(kids[i].top, kids[j].top);
      if (ox > 1 && oy > 1) out.push(`slots overlap inside ${label(t)}`);
    }
    const r = t.getBoundingClientRect(); if (r.right > innerWidth + 1) out.push(`tile pokes out of the viewport: ${label(t)}`);
  }
  if (document.documentElement.scrollWidth > innerWidth + 1) out.push(`page scrolls horizontally (${document.documentElement.scrollWidth} > ${innerWidth})`);
  return { out, tiles: tiles.length };
}

const browser = await chromium.launch();
const results = {};
for (const [w, h] of VIEWPORTS) {
  const ctx = await browser.newContext({ viewport: { width: w, height: h } });
  const page = await ctx.newPage(); page.setDefaultTimeout(8000);
  await page.goto(BASE + '/#/login');
  await page.getByLabel('Username').fill('admin'); await page.getByLabel('Password').fill(ADMIN_PW);
  await page.getByRole('button', { name: 'Sign in' }).click(); await page.getByTestId('whoami').waitFor({ state: 'attached' });
  await page.evaluate(() => localStorage.setItem('alphavyne.ui.company', 'DM01'));
  await step(`${w}x${h}: ${PAGES.length} pages, tiles are aligned, equal, fit and the page does not scroll sideways`, async () => {
    const problems = []; let total = 0;
    for (const route of PAGES) {
      await page.goto(BASE + '/#' + route);
      await page.waitForTimeout(700);
      await page.waitForFunction(() => !document.querySelector('[aria-busy="true"]'), null, { timeout: 8000 }).catch(() => {});
      await page.waitForTimeout(300);
      const r = await page.evaluate(measure); total += r.tiles;
      for (const p of r.out) problems.push(`${route}: ${p}`);
      if (r.out.length) await page.screenshot({ path: `${SHOTS}/tiles-FAIL-${w}-${route.replace(/\W+/g, '_')}.png`, fullPage: true }).catch(() => {});
    }
    results[w] = { pages: PAGES.length, tiles: total, problems: problems.length };
    console.log(`      ${w}x${h}: ${total} tiles measured on ${PAGES.length} pages`);
    if (problems.length) throw new Error(problems.length + ' violation(s):\n' + problems.slice(0, 40).join('\n'));
  });
  await ctx.close();
}
await step('keyboard: a module tile is one tab stop and shows a focus ring', async () => {
  const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 } }); const page = await ctx.newPage();
  await page.goto(BASE + '/#/login'); await page.getByLabel('Username').fill('admin'); await page.getByLabel('Password').fill(ADMIN_PW);
  await page.getByRole('button', { name: 'Sign in' }).click(); await page.getByTestId('whoami').waitFor({ state: 'attached' });
  await page.locator('a.tile').first().waitFor();
  for (let i = 0; i < 40; i++) { await page.keyboard.press('Tab'); if (await page.evaluate(() => document.activeElement?.classList.contains('tile'))) break; }
  const ring = await page.evaluate(() => { const cs = getComputedStyle(document.activeElement); return { cls: document.activeElement.className, w: cs.outlineWidth, st: cs.outlineStyle }; });
  if (!/tile/.test(ring.cls) || ring.st === 'none' || parseFloat(ring.w) < 2) throw new Error('no focus ring on a tile: ' + JSON.stringify(ring));
  const n = await page.evaluate(() => document.querySelectorAll('a.tile a, a.tile button').length); if (n) throw new Error('tile links nest interactive content: ' + n);
  await ctx.close();
});
await step('self-test: an injected padding, height and width defect is caught by the same measurement', async () => {
  const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 } }); const page = await ctx.newPage();
  await page.goto(BASE + '/#/login'); await page.getByLabel('Username').fill('admin'); await page.getByLabel('Password').fill(ADMIN_PW);
  await page.getByRole('button', { name: 'Sign in' }).click(); await page.getByTestId('whoami').waitFor({ state: 'attached' });
  await page.goto(BASE + '/#/dashboards'); await page.locator('.tile-stat').first().waitFor(); await page.waitForTimeout(1500);
  await page.addStyleTag({ content: '.tile-stat:nth-child(2) { padding: 31px !important; } .tile-stat:nth-child(3) .tile-value { font-size: 40px !important; } .tile-stat:nth-child(4) { display: flex !important; align-self: start; padding-block: 4px !important; }' });
  const r = await page.evaluate(measure);
  const need = [/padding\/border\/radius differ/, /font sizes differ|offsets differ/, /unequal heights/];
  const miss = need.filter((re) => !r.out.some((o) => re.test(o)));
  if (miss.length) throw new Error('defects not detected: ' + miss.join(' ') + ' got: ' + r.out.slice(0, 6).join(' | '));
  await ctx.close();
});
await browser.close();
console.log(`TILES ${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
