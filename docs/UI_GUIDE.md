# AlphaVyne UI guide

Front-end redesign (branch `ui-modern-design`). Everything lives in `frontend/src`; no dependency was added, no backend endpoint was added or changed.

## Principles
- Calm, dense, readable: 8px grid, system font stack (no download), one accent colour, status shown by text + glyph + colour, never colour alone.
- Every list or widget has explicit states: loading (skeleton), empty, error (with retry) and an amber "not configured / not transmitted" state.
- Money is stored in minor units and shown in rupees; the Indian lakh/crore grouping is used for INR (`formatMoneyShort`, `formatMoneyFull` in `charts/chartMath.js`).
- Theme (light, dark, follow OS) and density (cozy, compact) are per browser (localStorage, `platform/prefs.js`), set from the user menu.

## Tokens (`styles/tokens.css`)
CSS variables for colour (light, dark and OS-dark), spacing (`--s-*`), radius, elevation, type scale, motion. `<html data-theme>` and `<html data-density>` switch them. `prefers-reduced-motion` is honoured. `styles/__tests__/contrast.test.js` checks WCAG AA contrast of the token pairs in all three theme blocks.

## Components (`components/`)
Button/IconButton, Card (ChartCard), KpiTile (StatTile), ModuleTile, TileGrid, StatusChip, ObjectHeader, DataTable (+ `tableLogic.js`), FormField, Tabs, Breadcrumbs, Pagination, FilterBar, Dialog/Drawer/Popover, Toast, Skeleton/EmptyState/ErrorState/NotConfigured, Icon (inline SVG). `components/ui.jsx` keeps the old exports (Badge, Async, Card, Table ...) with unchanged props, now built on these.

## Shell (`shell/`)
`AppShell` = skip link, `ShellBar` (logo, Ctrl+K command palette, approvals badge, AI button, user menu, Sign out), grouped collapsible `SideNav` (drawer below 900px), breadcrumbs, `<main id="main">`. Module layouts pass `module`, a nav array `[path, label, permission, exact, icon, group]` and an optional toolbar. Solo pages use `TopBar`.

## Charts (`charts/`)
SVG only, no chart library: BarChart (grouped/stacked/horizontal), LineChart (line/area), Donut, Gauge, BulletChart, Funnel, HeatGrid, Sparkline. `ChartFrame` provides legend, tooltip, summary caption and a "View as table" fallback. Points are keyboard focusable with aria-labels; line charts have one tab stop with arrow keys. Series colours come from a validated categorical palette; maths is in `chartMath.js` (unit tested).

## Dashboards (`dashboards/`, lazy route `/dashboards/*`)
Executive, Finance, Sales/CRM, Projects, HR, Procurement, built only on existing read APIs (`data.js`, 30 s cache, reset by Refresh). Each KPI tile links to the list behind it.

### Adding a widget
1. Add a loader to `data.js` if the data is not cached yet (use an existing endpoint; do not add one without tests and a DECISIONS entry).
2. Add a widget object to `widgets.jsx`: `{ id, kind: 'kpi'|'card', title, span, perm, load(ctx), tile/render, isEmpty, notConfigured, to }`.
3. Add its id to a view in `views.jsx`. Widgets without the permission are hidden; each widget has its own loading, error and empty state. WP-14 role dashboards reuse `framework.jsx` (`DashboardPage`).

## Tile standard
One component set, one stylesheet, one rule: **no page styles its own tile or card.** Code: `components/Tile.jsx` (`TileGrid`, `Tile`, `StatTile`, `ModuleTile` with `MicroKpi`, `ChartCard`); styles: `styles/tiles.css` only; tokens: the `--tile-*` block in `styles/tokens.css`. Legacy names keep working: `KpiTile` = `StatTile`, `Card` = `ChartCard`, `Stat` = a `StatTile`. Enforced by `styles/__tests__/tiles.lint.test.js` (vitest: no `.tile/.card/.stat/.kpi/.widget` class defined outside `tiles.css`, none named in a page's JSX) and `e2e/tiles.e2e.mjs` (Playwright geometry at 1920x1080, 1440x900, 1280x720, 768 wide).

**Kinds.** `stat` (KPI: title, value, subtitle), `module` (launcher: icon + title, description, footer KPI), `chart` (card: head + body; also every table or form card), `mini` (small repeated blocks such as fiscal periods), plain `Tile` (sign-in panel, mobile list row; `dense` = small padding, `fill` = status background, `tone` = status stripe).

**Grid (`TileGrid kind=...`).** `display: grid` with `gap: var(--tile-gap)` (16px, 12px compact) both ways, `repeat(auto-fill, minmax(var(--tile-min-<kind>), 1fr))` (stat 14rem, module 16rem, chart 15rem, mini 9.5rem). `TileGrid` reads how many columns auto-fill gives and picks the count that fills whole rows: one row when all fit, else the widest of the two largest counts whose last row is full or has at least two tiles (never a lone orphan where avoidable); tiles are never stretched to fill a short last row. Chart grids use 4, 2 or 1 base columns and `ChartCard span={1..4}` is clamped to the columns available. Row alignment uses CSS subgrid: every tile spans its slot rows (stat 3, module 3, chart 2), so title, value and subtitle, or head and body, start at the same y in every tile of a row and rows are equal height. Without subgrid a `@supports` fallback reserves the slots.

**Surface (every tile).** `padding: var(--tile-pad)` (= `--card-pad`, 20px / 14px compact), `border: 1px solid var(--tile-border)`, `border-radius: var(--tile-radius)` (12px), `box-shadow: var(--tile-shadow)` (e1). Status is a 3px inline-start stripe (`data-tone`), never a thicker border, so content does not shift.

**Slots.**
- Icon: fixed `--tile-icon` (40px) square at the inline start of the head, top aligned; title area is at least as tall as the icon.
- Title: one style for every kind: `--tile-title-fs` (14px) semibold, line-height 1.3, clamped to 2 lines (`--tile-title-lines`), `title` attribute carries the full text. No uppercase, no per-page size.
- Value (stat): `--tile-value-fs` (24px) semibold, `font-variant-numeric: tabular-nums`, fixed `--tile-value-h` line box so numbers share a baseline, one line; currency or unit goes in `unit` (small, muted), never in the number string. Sparkline sits at the inline end, same height. Module footer KPI uses `--tile-micro-fs` (20px).
- Subtitle and delta (stat): the row is always rendered with a one-line minimum (`--tile-sub-fs` 12px x 1.5), delta chip (text + arrow + sr-only direction) then hint clamped to 2 lines, so tiles with and without a delta are the same height.
- Description (module): 2 lines reserved and clamped; footer reserved (micro KPI or status chip) so tiles with no KPI are as tall as those with one.
- Chart card: head (title + optional action link) and body; body minimum `--tile-body-min` (160px) so empty and loaded cards align; tables inside scroll horizontally in the card instead of widening the page.

**States.** Loading: skeleton in the value slot, `aria-busy`. Error: red icon + message in the value slot (2-line clamp). Not configured: amber icon + message in the value slot. Empty value: an en dash. Cards use `SkeletonBlock`, `ErrorState` (retry), `NotConfigured`, `EmptyState` inside the body. A state never changes tile height inside a row.

**Interaction.** Link tiles (`to`) are one `<a>` and one tab stop; hover = `--tile-shadow-hover` and `--border-strong` (no movement, so geometry never changes); focus-visible = 2px `--focus` outline, offset 2px. Interactive content is never nested inside a link tile.

**Direction and responsiveness.** Only logical properties (`inline-size`, `padding-block-start`, `inset-inline-start`, `margin-block-end` ...), checked by the lint test, so RTL works without overrides. Below 600px the stat minimum drops to 9.5rem. The page never scrolls sideways at 768px and up.

**Adding a tile.** Use the components; never add a class containing `tile`, `card`, `stat` or `kpi` in a page. A new kind needs a section here, a `--tile-min-*` token, a slot map in `e2e/tiles.e2e.mjs` and a rows value in `tiles.css`.

## Accessibility
Landmarks (banner, global and module navigation, one main), skip link, visible focus ring, labelled controls, dialogs trap focus and close on Esc. Checks: `contrast.test.js` (vitest) and `e2e/a11y.e2e.mjs` (Playwright: landmarks, names, duplicate ids, computed contrast on 18 screens, light and dark, focus ring, palette keyboard flow). axe-core is MPL-2.0 and was therefore not used.

## Screenshots (`docs/ui/`)
Generated by `frontend/scripts/ui-shots.mjs` against the stand-in harness with its small demo data (so several dashboard cards show their empty states): login, launchpad (desktop light/dark, tablet, phone), the six dashboards, purchase order list, journal register, payment run form, admin organisation/users/master data, finance overview.

## Known gaps
- Verified only with Playwright (Chromium) on the stand-in harness, not on real browsers or screen readers.
- Many older data tables (about ten counted on 18 screens) have no accessible name; reported as warnings by the a11y suite.
- Most module list pages still use the legacy `Table`/`DocList` look rather than `DataTable` (sorting, column chooser); migration is mechanical and can proceed module by module.
- Admin pages inherit the new styling but were not restructured; Users scope column is narrow on tablets.
