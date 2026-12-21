import { describe, expect, it } from 'vitest';
import { readdirSync, readFileSync, statSync } from 'node:fs';
import { join, relative } from 'node:path';

// Tile standard lint (docs/UI_GUIDE.md): tile and card styling lives only in styles/tiles.css and is applied only through components/Tile.jsx.
const SRC = join(__dirname, '..', '..');
const walk = (d) => readdirSync(d).flatMap((n) => { const p = join(d, n); return statSync(p).isDirectory() ? (n === '__tests__' || n === 'generated' ? [] : walk(p)) : [p]; });
const files = walk(SRC);
const rel = (f) => relative(SRC, f).replace(/\\/g, '/');
const TILE_WORDS = '(?:tile|tiles|card|cards|stat|stats|kpi|kpi-grid|kpi-row|widget|widget-grid|subcard|period|periods|lp-grid)';

describe('tile standard lint', () => {
  it('no stylesheet other than tiles.css defines a tile, card, stat, kpi or widget class', () => {
    const bad = [];
    const re = new RegExp(`\\.${TILE_WORDS}(?![\\w-])|\\.(?:tile|card|stat|kpi|widget)-[a-z-]+`, 'g');
    for (const f of files.filter((x) => x.endsWith('.css') && rel(x) !== 'styles/tiles.css')) {
      const css = readFileSync(f, 'utf8').replace(/\/\*[\s\S]*?\*\//g, '');
      // only selectors count (text before a '{'), not declaration values
      for (const m of css.matchAll(/([^{}]+)\{/g)) { const hit = m[1].match(re); if (hit) bad.push(`${rel(f)}: ${hit.join(' ')}`); }
    }
    expect(bad, 'move these selectors into styles/tiles.css or use the shared components').toEqual([]);
  });
  it('no page or component outside components/Tile.jsx names a tile or card class', () => {
    const bad = [];
    const re = new RegExp(`class(?:Name)?=(?:"[^"]*|\\{\`[^\`]*|\\{'[^']*|\\{"[^"]*)(?<![\\w-])${TILE_WORDS}(?![\\w-])`);
    for (const f of files.filter((x) => /\.jsx$/.test(x) && rel(x) !== 'components/Tile.jsx')) {
      readFileSync(f, 'utf8').split('\n').forEach((l, i) => { if (re.test(l)) bad.push(`${rel(f)}:${i + 1}: ${l.trim().slice(0, 100)}`); });
    }
    expect(bad, 'use <Tile>, <StatTile>, <ModuleTile>, <ChartCard> (Card) and <TileGrid> instead').toEqual([]);
  });
  it('no inline style overrides the tile surface on a Tile or Card', () => {
    const bad = [];
    for (const f of files.filter((x) => /\.jsx$/.test(x))) {
      readFileSync(f, 'utf8').split('\n').forEach((l, i) => { if (/<(Tile|Card|StatTile|KpiTile|ChartCard|ModuleTile)\b[^>]*style=\{\{/.test(l)) bad.push(`${rel(f)}:${i + 1}`); });
    }
    expect(bad).toEqual([]);
  });
  it('tiles.css uses tokens only (no literal colours) and logical properties for direction', () => {
    const css = readFileSync(join(SRC, 'styles/tiles.css'), 'utf8').replace(/\/\*[\s\S]*?\*\//g, '');
    expect(css.match(/#[0-9a-fA-F]{3,8}\b|rgba?\(/g) ?? []).toEqual([]);
    expect(css.match(/(?<![\w-])(?:margin|padding|border)-(?:left|right)\b|(?<![\w-])(?:left|right)\s*:/g) ?? []).toEqual([]);
  });
});
