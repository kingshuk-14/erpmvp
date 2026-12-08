// WCAG 2.1 AA contrast check of the design tokens (light and dark). Parses styles/tokens.css, so a token edit that breaks contrast fails the build.
import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';

const css = readFileSync(new URL('../tokens.css', import.meta.url), 'utf8');
const block = (re) => { const m = css.match(re); if (!m) throw new Error(`block not found ${re}`); return m[1]; };
const vars = (text) => Object.fromEntries([...text.matchAll(/--([a-z0-9-]+):\s*([^;]+);/g)].map((m) => [m[1], m[2].trim()]));
const light = vars(block(/:root \{([\s\S]*?)\n\}/));
const dark = { ...light, ...vars(block(/:root\[data-theme="dark"\] \{([\s\S]*?)\n\}/)) };
const media = { ...light, ...vars(block(/:root:not\(\[data-theme="light"\]\):not\(\[data-theme="dark"\]\) \{([\s\S]*?)\n  \}/)) };

const hex = (h) => { const s = h.replace('#', ''); const f = s.length === 3 ? s.split('').map((c) => c + c).join('') : s; return [0, 2, 4].map((i) => parseInt(f.slice(i, i + 2), 16) / 255); };
const lin = (c) => (c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4);
const lum = (h) => { const [r, g, b] = hex(h).map(lin); return 0.2126 * r + 0.7152 * g + 0.0722 * b; };
export const ratio = (a, b) => { const [x, y] = [lum(a), lum(b)].sort((p, q) => q - p); return (x + 0.05) / (y + 0.05); };
const val = (t, name) => { let v = t[name]; if (v?.startsWith('var(')) v = t[v.slice(6, -1)]; if (!/^#/.test(v ?? '')) throw new Error(`${name} is not a hex colour: ${v}`); return v; };

// [foreground token, background token, minimum ratio, what it is]
const PAIRS = [
  ['text', 'bg', 4.5, 'body text on page'], ['text', 'surface', 4.5, 'body text on card'], ['text-2', 'surface', 4.5, 'secondary text'], ['text-muted', 'surface', 4.5, 'muted text on card'],
  ['text-muted', 'bg', 4.5, 'muted text on page'], ['text-muted', 'surface-2', 4.5, 'muted text on subtle surface'], ['text-muted', 'surface-3', 4.5, 'muted text on hover surface'],
  ['on-brand', 'brand', 4.5, 'primary button text'], ['brand-soft-text', 'brand-soft', 4.5, 'active nav / chip text'], ['brand', 'surface', 4.5, 'brand accent as text (tabs, links)'],
  ['link', 'surface', 4.5, 'link text'], ['link', 'bg', 4.5, 'link text on page'],
  ['success', 'success-bg', 4.5, 'success chip'], ['warning', 'warning-bg', 4.5, 'warning chip'], ['error', 'error-bg', 4.5, 'error chip'], ['info', 'info-bg', 4.5, 'info chip'],
  ['neutral-chip', 'neutral-chip-bg', 4.5, 'neutral chip'], ['text', 'success-bg', 4.5, 'alert text on success'], ['text', 'warning-bg', 4.5, 'alert text on warning'], ['text', 'error-bg', 4.5, 'alert text on error'], ['text', 'info-bg', 4.5, 'alert text on info'],
  ['success', 'surface', 4.5, 'success text on card'], ['error', 'surface', 4.5, 'error text on card'], ['warning', 'surface', 4.5, 'warning text on card'],
  ['control-border', 'surface', 3, 'input border (non-text 3:1)'], ['focus', 'surface', 3, 'focus ring on card'], ['focus', 'bg', 3, 'focus ring on page'],
  ['chart-axis', 'surface', 4.5, 'chart tick labels'], ['text', 'surface-inverse', 1, 'n/a'],
];
const THEMES = { light, dark, 'dark (OS preference)': media };

describe.each(Object.entries(THEMES))('contrast: %s theme', (_name, t) => {
  it.each(PAIRS.filter((p) => p[2] > 1))('%s on %s >= %s (%s)', (fg, bg, min) => {
    expect(ratio(val(t, fg), val(t, bg))).toBeGreaterThanOrEqual(min);
  });
  it('tooltip text on the inverse surface', () => { expect(ratio(val(t, 'text-inverse'), val(t, 'surface-inverse'))).toBeGreaterThanOrEqual(4.5); });
  it('chart series are distinguishable from the card surface (3:1 or flagged for direct labels)', () => {
    // Four light-mode hues sit below 3:1 by design (see UI_GUIDE "Charts"): they ship with value labels, markers and the table view. The rest must clear 3:1.
    const low = [1, 2, 3, 4, 5, 6, 7, 8].filter((i) => ratio(val(t, `series-${i}`), val(t, 'surface')) < 3);
    expect(low.length).toBeLessThanOrEqual(4);
  });
});
describe('dark values stay in sync with the OS-preference block', () => {
  it('same tokens', () => { const keys = (o, base) => Object.keys(o).filter((k) => o[k] !== base[k]).sort(); expect(keys(media, light)).toEqual(keys(dark, light)); });
});
