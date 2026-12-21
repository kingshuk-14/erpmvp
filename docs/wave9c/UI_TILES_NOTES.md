# UI tiles: one standard for every tile (branch ui-tile-standard)

Chairman's brief: alignments are not perfect, make the tile sacrosanct and the same everywhere. Spec: `docs/UI_GUIDE.md`, section "Tile standard". No backend change.

## Audit (before): what was misaligned
Measured with Playwright at 1920x1080, 1440x900, 1280x720 and 768 wide on 42 pages (script output in /tmp/avb_w38/audit, not committed), screenshots read by eye.
1. Launcher: title wrapping to 2 lines ("Delivery Head dashboard", "Project Manager dashboard", "Extended Warehouse (EWM)") moved the icon/title row (label offset 27 vs 17 px in one row); tiles with a footer KPI, a status chip or nothing had different content heights; `min-height: 132px` only; the "Not in pilot" badge squeezed titles; dashboard tiles and module tiles were two copies of the same CSS (`.lp-grid`, `.tiles`).
2. Dashboard KPI tiles: value y-offset 38.2 vs 35 px in one row (sparkline vs none), 35 vs 53 on the asset register (hint wrapping to 2 lines); tone tiles used a 3px `border-left`, shifting their content 2px against neighbours; the last row held one orphan tile ("Open approvals").
3. Three different tile designs for the same job: `.kpi` (24px value, 12/16 padding, uppercase label), `.stat` (20px value, brand stripe on every tile, different gap 12 vs 16) and `.tile-kpi` on the launcher; PP overview used its own inline-styled grid (gap 12).
4. Chart cards: header heights differed when a title wrapped (Financial position, Contract value), the action link sat at a different y, bodies started at different y in one row, 4-column spans left holes with no rule, `.card` padding 20 vs tile padding 16, titles 16px vs KPI labels 12px uppercase.
5. Ad-hoc cards: mobile scan/maintenance rows and sync banners (inline padding, hard-coded hex backgrounds), fiscal period blocks (`.period`), sub-cards in sourcing, sign-in panels (`.card.login`), role-view cards (`.widget span-4`).
6. Text clipping flagged on 21 dashboard rows (titles and values cut without the full text available).
7. Horizontal page scroll on 13 module pages at 1280 (shell search box did not shrink: sign-out button 7 to 60 px beyond the viewport) and on /admin/modules (wide table wider than its card).

## What was built
`frontend/src/components/Tile.jsx` (TileGrid, Tile, StatTile, ModuleTile + MicroKpi, ChartCard; `KpiTile`, `Card`, `Stat` are aliases so 68 importing files keep working) and `frontend/src/styles/tiles.css` (only place tile styling exists), `--tile-*` tokens in `tokens.css`. Subgrid slot rows, balanced column counts, 4/2/1 chart columns with clamped spans, reserved subtitle/description/footer slots, one title style (14px semibold, 2-line clamp with a title attribute), tabular values with currency as a separate unit, state slots, no hover movement, logical properties only.

## Migrated (all ad-hoc tiles/cards)
- Launcher: dashboards, module groups, admin tile (ModuleTile), approvals and recent cards (ChartCard).
- Dashboard framework (6 dashboards + 4 role views): KPI grid (StatTile), widget grid (ChartCard span), role-view cards.
- Stat grids: Finance dashboard, HCM analytics, PLM traceability, QM overview, PP OEE, MM invoice review, FI asset register, payment review, ledger reconciliation.
- Mini tiles: fiscal periods. Sub-cards: sourcing shortlist and questionnaire evaluation. Mobile: scan app and maintenance app (banners, rows). Sign-in, MFA, recovery and SSO panels (Tile as form). Master data reference cards.
- All other pages (about 300 routes) use `Card`, which is now ChartCard, so their cards take the same surface.
Count: 21 source files edited for the migration (20 pages/components + the shell stylesheet), 1 component file and 1 stylesheet added, old `.card/.stat/.kpi/.tile/.widget/.period/.subcard/.lp-grid` CSS removed (about 45 lines).

## Enforcement
- `frontend/src/styles/__tests__/tiles.lint.test.js` (vitest, 4 tests): no tile/card/stat/kpi/widget selector outside `tiles.css`; no such class named in any `.jsx` outside `Tile.jsx`; no inline style on a tile; `tiles.css` has no literal colours and no physical left/right properties.
- `frontend/e2e/tiles.e2e.mjs` (Playwright): 42 pages x 4 viewports. Asserts equal heights per row, equal widths per kind and span (1px), column and row gaps equal to the grid gap, identical padding/border/radius/shadow per kind, slot y-offsets and font sizes equal across a row (title, value, subtitle, head, description, footer, body), value baselines, no slot text overflow or silent clipping, no overlapping slots, no tile outside the viewport, no horizontal page scroll; keyboard focus ring on a link tile; a self-test injects padding, font and height defects and requires them to be reported.
- Edited existing tests consistently: `render.test.jsx` (class names `tile-delta`, `tile-state warn`), `srcclose.e2e.mjs` (`.subcard h4` became `.tile-dense h4`).

## Results
- vitest: 291 passed in 30 files (287 in 29 before; +4 lint tests).
- vite build ok.
- tiles geometry e2e: 1920x1080, 1440x900, 1280x720, 768x1024 each PASS (331 tiles on 42 pages per viewport), keyboard PASS, self-test PASS.
- Every e2e file once (run-e2e.sh, fresh harness per file, backend built with `OUT=/tmp/avb_w38 DB_SUFFIX=w38`, 1042 backend tests passed 0 failed): 58 files, all pass in the end (a11y 56, shell 19, parked 18, dashboards 8, pp9 7, qm9b 8, mfg 16, sales 13, finance 19, projects 9, tiles 6 ...). First attempts that failed and passed on the automatic retry: ai (known flake; failed on its first attempt in the re-run too, passes on retry), finance (passed first time when re-run alone), srcclose (a real consequence of this change: its `.subcard` selector; fixed, then 7/7).
- Screenshots: `docs/ui/*.png` regenerated for the launchpad (4), dashboards (8), finance overview, admin master data. Before/after: `docs/wave9c/ui/launcher-before-1440.png` / `launcher-after-1440.png`, `dashboard-executive-before-1440.png` / `dashboard-executive-after-1440.png`.

## Not fixed, and why
- Stat grids with an awkward tile count still have a short last row (e.g. 11 tiles on the executive dashboard: 4+4+3). Tiles are not stretched and there is never a lone orphan unless the count forces it (a group of 5 module tiles at 2 columns ends with one tile; a third column does not fit beside the approvals column). A different layout of the launcher (full-width groups) would remove it; that is a product decision.
- Chart-grid rows whose spans do not add up to 4 leave a hole at the inline end (executive dashboard: spans 2+1 in the last rows). Widget spans are data in `widgets.jsx`; left unchanged.
- Titles are one size (14px). Module names on the launcher were 16px before; this is the price of "same for all".
- Data tables on about 300 list pages are untouched apart from the card around them; `.grid2` and `.cols` remain as plain layout grids for tables inside a card (they hold no tiles).
- Tested only in Chromium on the stand-in harness (small demo data); RTL is by construction (logical properties, lint-checked), not screenshot-tested. CSS subgrid needs Chromium 117, Firefox 71, Safari 16; a `@supports` fallback reserves slots on older browsers and is not geometry-tested.
- Hidden flakes: run-e2e.sh retries a failed suite once and only prints "failed once"; ai did that.
