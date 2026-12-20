# M10 acceptance ledger (started 2026-12-20)

The M10 row of [the roadmap](../roadmap.md), split by [plan.md](plan.md). Audit base: `origin/next` at `ef8e38772c`;
master read at `da330851a5`. No master scenario was run, no answer captured and no budget measured by the planning
change: every row below is `notYet` unless it names its evidence. "Met" needs the named evidence on the landed head
and required CI; browser-only evidence waits for S2 (owner Q1).

## 1. Slice state

| slice | scope | state | evidence required before met |
|---|---|---|---|
| **S0** | capture of master's page | met (§2, §4) | restored copy named and counted; master's suite pass list; every scenario's requests and accessibility snapshots frozen and hashed in §2; screenshots for the docs; master's budget figures (full speed, CPU ×3) |
| **S1** | windows and the hash state | built on `m10-s1` (§5); browser replay notYet (S2) | `Hashed` and window-model laws; jsdom suites of the view; the task bar outside the timeline; the hash reopens the windows; S0's window scenarios replayed (after S2) |
| **S2** | browser harness and budgets | notYet; waits on Q1 | the replay runner and budgets on next; CI job beside the merge base |
| **S3** | map and base maps | part built on `m10-s3` (§6); browser replay notYet (S2) | facade without casts; styles, tone, labels, regions, shapes, motion; scenarios and frame budgets |
| **S4** | point layers and legend | built on `m10-s4` (§8); replay and budgets notYet | canvas layers with DOM proxies, tiles, undated hidden in period views (law), legend, media, graph; hover budget |
| **S5** | filters, timeline, results | notYet | `Filter` laws, paging laws, year bijection, timeline gestures; typing budget |
| **S6** | Library and My library | notYet | every section and window; personal writes on a `*_test` copy; DOI after M4 A2 |
| **S7** | Settings and Setup | notYet | every setting's control, draft/save/restart; wizard jobs; scratch settings file only |
| **S8** | research goals and lists | notYet | goals tree and page, backlog/acquire lists; schedules after M9 S11 |
| **S9** | activity and item pages | notYet | polled lists, job page, place/event/job pages; runs/managers after M9 S7/S11; counters after M9 S2, seen after M2 |
| **S10** | research overview, state, decisions, models | notYet; waits on M9 S6–S12 | each view against its M9 operations |
| **S11** | phone and tablet layouts | notYet | layouts and gestures at 390 and 820 px widths |
| **S12** | closure and equivalence | notYet | every row of §3 met; every S0 scenario replayed; budgets at live density; docs screenshots |

## 2. Oracle (S0)

Captured 2026-12-20 from master `da330851a5` (`.claude/worktrees/master-build`) on the JVM (`scripts/dev/m10/serve-master.sh`:
no runtime children, agents off, scratch settings, data and spool paths, master's Aegean base-map extract), driven by master's
own Playwright 1.64.1 (HeadlessChrome 156, ANGLE Metal on an Apple M4 Pro, 14 cores). The scenarios are
`scripts/dev/m10/scenarios.json` (74: 12 routes, 5 Library sections, 7 Research sections, 9 Activity tabs, 12 Settings
sections, 20 window keys and two windows together, 5 sidebar tabs and 3 filter states); each is captured at phone
390×844, tablet 820×1180 and desktop 1440×900 by `scripts/dev/m10/capture.mjs`. Per step the answer holds the address the
page settled on, every same-origin request it made but static assets (method, path, query, body, status; sorted,
unique) and the `ariaSnapshot` of the body. An answer is `<area>/<scenario>.txt.gz`; its index line is the file, the
SHA-256 of the uncompressed text and the slice that replays it. `node scripts/dev/m10/verify.mjs <answers> <items>`
checks a set against its index.

**Two sets.** The owner's corpus is private and the repository public (coordinator, 2026-12-20), so:

| set | database | scenarios | answers | index |
|---|---|---|---|---|
| live | the newest backup, `histmersion-20261220T025542Z.dump`, restored as `histmersion_m10_master_test` (schema V116; 18 GB): 1 439 sources, 17 554 findings, 1 818 744 places, 4 247 events, 26 681 pictures (assets), 14 776 jobs, 1 681 articles, 127 attestations | all 74 | local only, git-excluded: `.claude/notes/m10-oracle-web/live/` (51 MB as text, 7.6 MB packed), ids in `live-items.json` beside them | `oracle/web/live/index.txt`, SHA-256 `ea75d9759b66b8e76c20026a826db5ebe66cbfddd6ab486063cfa53ba8def93d` |
| fixture | a fresh `*_test` database master migrated and initialised itself (its bundled gazetteer: 45 965 places, 280 periods), then seeded through master's REST API by `scripts/dev/m10/seed-fixture.mjs` (three `zz_m10_*` sources with findings and citations, one article, one local place, one event, one goal, one backlog and one acquire item) | 69: every scenario but `routes/job`, `routes/run`, `routes/manager`, `windows/run`, `windows/manager` (a fresh database has no stable job, run or manager id); ids in `scripts/dev/m10/items.fixture.json` | committed: `oracle/web/fixture/` (284 kB), host paths written `{MASTER}`, `{SCRATCH}`, `{HOME}` | `oracle/web/fixture/index.txt`, SHA-256 `dcacd2316a88dfc31d431487851361a6480d6f44417882ded117e40d1444b101` |

The live set is replayed only locally, against a fresh restore of the same dump (S2, S12: live density). The fixture set
is the one CI's browser job replays, after the same seed through next's operations. Replaying either needs:

- the scenarios run in index order on a fresh database, because opening a list marks it seen
  (`POST /api/ui/seen/{acquire,approvals,goals,log,tasks}`), which changes the "something new" marks of later scenarios;
- relative times ("4 days ago") and the About page's disk figures normalised, because they follow the clock and the
  host;
- the live set compared with the live index: it was captured before path redaction was added, so it holds host paths
  as they were.

Findings from the capture (master's behaviour, so the oracle's, not next's to copy blindly):

- `#open=about` lands on `/settings/about`; `#open=acquire`, `tasks`, `log` and `jobs` land on `/research/acquire`,
  `/research/backlog`, `/research/activity/worklog` and `/research/activity/all-jobs`.
- The worklog renders every entry (20 386 list items at live density, a 21 MB accessibility tree), and the acquire list
  is 2.4 MB: master does not virtualise them (#102 is next's to meet).
- No step hit the 20 s settle cap; no page error; no request left the origin.

Screenshots (review material, not a gate; JPEG, git-excluded): `.claude/notes/m10-s0-screens/` (live, 222) and
`.claude/notes/m10-oracle-web/fixture-screens/` (fixture, 207).

**Master's own suite** on the live copy (`npm run test:browser`: `browser.test.mjs`, `marks.test.mjs`,
`perf.test.mjs`): 134 tests, 129 passed, 5 failed, 0 skipped, 15 min. The five failures are tests whose fixtures meet
live data: `#1446` (a site's picture in its hover card), `#1449` (site circles and type icons), cards staying inside the
viewport, pictures at one spot, and read marks (`Zz mark B` not shown on its shelf). Every `budgets:` test and the soak
test passed in that run.

## 3. Inventory ledger (every line of `inventory/web.md`)

### 3.1 Routes

| row | slice | state |
|---|---|---|
| `/explore` — the map × timeline | S3, S5 | map part built (S3, §6); timeline notYet (S5) |
| `/library/{section}` (Sources, Articles, Upload, Doi, Merge) | S6 | notYet (route exists) |
| `/research/{section}` (Overview, State, Decisions, Goals, Activity, Backlog, Acquire, Models) | S8, S9, S10 | notYet (route exists) |
| `/research/activity/{tab}` (Everything … Worklog) | S9 | notYet |
| `/research/goals/{slug}` | S8 | notYet |
| `/settings/{section}` (General … About) | S7 | notYet (route exists; About shows health and session) |
| `/setup` | S7 | notYet (route exists) |
| `/source/{citekey}` and `/article/{slug}` | S12 | partly (pages served: M3 S9, M5); page script for search-term marking notYet |
| `/place/{id}`, `/event/{id}`, `/run/{id}`, `/manager/{id}`, `/job/{id}` | S9 | notYet |
| the hash carries open windows and filters (`UiState`) | S1 (windows), S5 (filters) | S1 part in progress |

### 3.2 Windows

| row | slice | state |
|---|---|---|
| `source:{ck}` · `article:{slug}` · `graph:{ck}` · `edit:{ck}` | S1 (keys), S6 (content) | keys: S1 |
| `jobs` · `upload` · `acquire` · `tasks` · `log` | S1 (keys), S6, S8, S9 | keys: S1 |
| `key` · `about` · `runs` · `run:{id}` · `models` | S1 (keys, About), S10 | keys but `run:{id}`: S1 (no run id on the wire before M9 S7) |
| `approvals` · `goals` · `goal:{slug}` · `merge` | S1 (keys), S6, S8, S10 | keys: S1 |
| `managers` · `manager:{id}` | S1 (`managers`), S10 | `manager:{id}` waits on M9 S11's id |
| move, resize, minimise to a task bar (bug #96), restored from the hash | S1 | built (§5); browser replay notYet |

### 3.3 Explore

| row | slice | state |
|---|---|---|
| sidebar tabs Sources, Articles, Events, Places, Pictures | S5 | notYet |
| filter bar: text, chips with autocomplete, period presets, bbox toggle, one `Filter` | S5 | notYet |
| results list: paging, grouping, detail, resizable width | S5 | notYet |
| map: MapLibre over vendored and online styles, tone, labels, regions, shapes, footprints, hover cards | S3 | part (§6): facade, readable/physical/standard/dark, tone, names and language, sea depth, regions with labels and hover cards; Muted, contours, a place's own shape and footprints notYet |
| point layers on a canvas with DOM proxies, clusters, spiderfy, tiles, undated hidden in period views | S4 | built (§8); browser and live-density budgets notYet |
| layer toggles and filters, legend, map preferences persisted | S4 (S3 for preferences) | preferences in the hash: S3 (§6); layer state and legend built (§8) |
| timeline: histogram, drag/wheel/± zoom, named period, play, fold, year conversion (bug #153) | S5 | notYet |
| reduced motion, map motion settings | S3 | built (§6); browser replay notYet |
| media popup, lightbox, IIIF figures | S4 | built (§8); browser replay notYet |
| graph panel | S4 | built (§8); browser replay notYet |

### 3.4 Library, research, activity

| row | slice | state |
|---|---|---|
| Library › Sources table, Articles, Upload, DOI, Merge | S6 (DOI after M4 A2) | notYet |
| My library: bookmarks, notes, read marks, saved views, item menus | S6 | notYet |
| Research › Overview, State, Decisions, Goals, Backlog, Acquire, Models | S8 (Goals, Backlog, Acquire), S10 (rest) | notYet |
| Activity tabs; run page; job page | S9 (runs after M9 S7) | notYet |
| counters and seen marks | S9 (counters after M9 S2, seen after M2) | notYet |

### 3.5 Settings and setup

| row | slice | state |
|---|---|---|
| every setting editable with typed controls, draft, save, restart notice; plugins, keys, Calibre, backups, people, credits, About | S7 | notYet (About: health and session only) |
| setup wizard with download jobs | S7 | notYet |

### 3.6 Cross-cutting

| row | slice | state |
|---|---|---|
| page and server agree on the build id; a mismatch reloads | M1 | met in M1 (design/web.md §6); re-checked in S12 |
| key-required mode (G106) | M1 | met in M1 (`KeyGate`); re-checked in S12 |
| server unreachable, newest wins, typed failures | M1 (`Request`), S12 (every view) | partly |
| theme light/dark from tokens; one control look | S12 (every slice keeps it) | partly (one look enforced by E-STYLESHEET) |
| phone and tablet layouts | S11 | notYet |
| 100 ms rule for hover and typing | S2, S4, S5, S12 | notYet |
| sanitised Markdown and CSP on every page | M1/M3 (`Html.sanitised`, CSP `'self'`), S12 | partly |

### 3.7 Server-rendered pages

| row | slice | state |
|---|---|---|
| `/source/{citekey}` | M3 S9; S12 for the marking script | partly |
| `/article/{slug}` and `/article/index` | M5; S12 | partly |
| `/web/*` static assets | S3 (styles, fonts), S12 | partly (`index.html`, `main.js`, `style.css`, MapLibre served) |

## 4. Budgets

Master's figures: `HISTMERSION_PERF_REPORT=1 npm run budgets:local` against the live copy's server, parsed by
`scripts/dev/m10/budget-figures.mjs` into `oracle/web/budgets-master.json` (SHA-256
`fb15eab4788e119178e032a043c2dad10b2416ed50468edc1088a048af6a29db`: every figure, and each run's pass list). Master's
budget tests feed most of their data from their own fixtures (`perf-fixtures.mjs`: 2 400 events, 1 600 boundaries), so the
figures hold at those densities whatever the database; the live copy serves the rest. S2 and S12 compare next with them on
this machine, every layer on (plan §4).

| figure | full speed | CPU ×3 |
|---|---|---|
| outcome (10 budget tests) | 10 passed | 8 passed; failed: first render (`longTaskMax` 260 > 200), playback (`droppedPct` 40.2 > 15) |
| first render: FCP · map · markers · list (ms) | 512 · 536 · 631 · 651 | 976 · 1 076 · 1 398 · 1 429 |
| hover cards: shown · filled · warm max (ms) | 18.2 · 18.4 · 17.7 | not measured (first test stopped) |
| filter typing: key p95 · suggest · preview → list (ms) | 18.5 · 158.6 · 96.3 | not measured |
| article open: window · content (ms) | 7.5 · 31.7 | not measured |
| map pan: input p95 (ms) · dropped | 28.7 · 0 % | not measured |
| timeline drag: input p95 (ms) · dropped · release → list (ms) | 28 · 0 % · 524.1 | not measured |
| events layer (2 615 markers) drawn (ms) | 660 | 780 |
| boundaries over a range (1 600) drawn (ms) | 1 735 | 1 898 |
| playback: dropped · longest task (ms) | 0 % · 0 | 40.2 % · 141 |
| Library: click · key · page (ms) | 45.3 · 19.9 · 35.2 | 43.1 · 25.7 · 59.5 |
| heap after load (MB) | 42.4 | not measured |

The ×3 run's first budget test stops at its first failure, so its later figures (memory, pan, drag, hover, typing,
article) are not recorded. Next has to meet or beat the full-speed column. The ×3 column is the bar where it was
measured.

## 5. S1: windows and the hash state (branch `m10-s1`)

Built (jsdom evidence; the browser replays of S0's window scenarios wait for S2):

- `web-kernel` `route.Hashed[S]` (one hash function per type, beside `Addressed`: entries in, entries out, the
  fragment written with `encodeURIComponent` and read back with `+` as a space, as master's links wrote it) and
  `route.HashState[S]` (the state read from the address, a change written with `replaceState`, read back on
  `hashchange` and `popstate`); `Router.go` keeps the fragment when it changes the page, so windows survive a move
  between Explore, Library, Research and Settings.
- `web.windows`: `WindowKey` with master's wire forms (`source:{ck}`, `article:{slug}`, `graph:{ck}`, `edit:{ck}`,
  `goal:{slug}`, `jobs`, `upload`, `acquire`, `tasks`, `log`, `key`, `about`, `runs`, `models`, `approvals`, `goals`,
  `merge`, `managers`; subjects read and written through `boundary-dom`'s `DomValue`); `UiState` with `open` and its
  `Hashed`; `Windows`, the pure window model (open, focus, close, minimise, restore, move, resize, a new viewport,
  reconcile with the address; a total order by rank; frames kept inside the work area at no less than 300 × 200);
  `Desk`, its Laminar view (title bar drag, resize handle, minimise and close buttons, Escape closes the uppermost
  window outside a text field, the place written as unitless custom properties `--win-left`, `--win-top`,
  `--win-width`, `--win-height`, `--win-layer` the stylesheet turns into pixels) and the task bar of minimised
  windows.
- Bug #96 (the task bar covered the timeline): the task bar is the shell grid's own last row, hidden when empty,
  never a fixed overlay, so the main area (and the timeline at its foot, S5) ends above it.
- The shell: an About button opens the About window (the session, permissions and health the About page shows);
  every other window opens with "This window is not built yet." until its slice. Windows are hidden behind the key
  gate.
- Not in S1: `run:{id}` and `manager:{id}` (no id on the wire before M9 S7 and S11; their slice adds the cases),
  window contents (S6–S10), the phone and tablet window layouts (S11), the "open in a new tab" link (with the item
  pages, S9), the window's own retitling once its item is loaded (with the contents).

Tests: `web-kernel` 21 (7 suites; new `HashedLawSuite` 4 with 300 generated cases per law, `HashStateSuite` 3);
`web` 25 (6 suites; new `WindowsLawSuite` 8, `WindowKeySuite` 4, `UiStateLawSuite` 2, `DeskSuite` 5). Laws: hash
round-trip and idempotent rewrite over Unicode, reserved characters and astral-plane text; every window once, ranks
total and below the top, frames inside the area after any sequence of operations; open idempotent and on top; close
the inverse of a fresh open; minimise then restore the identity on keys and frames; reconcile opens exactly the
address's windows, in its order from nothing, and is idempotent; gestures follow the pointer from the gesture's start
and stop at the minimum size. `architecture/testOnly *` 13 passed; root `Test/compile` passed; format and import
conventions clean.

## 6. S3: map and base maps (branch `m10-s3`, stacked on `m10-s1`)

Built (jsdom evidence; MapLibre itself needs WebGL, so the map's drawing, the budgets and S0's map scenarios wait for
S2):

- `web-kernel` `map`, the facade: `GlMap` (`@JSGlobal("maplibregl.Map")`, native), its options, camera, event, source
  and style-options traits, written without a cast, without `js.Dynamic` and without a `null` literal. Everything
  MapLibre hands back that may be `null` or `undefined` (an event's point and features, a feature's properties, a
  style document) is read through `JsValue`, a total decoding of JavaScript data by checked patterns: `null` and
  `undefined` become `Absent`, a record drops absent fields, features are read shallowly (`members`), so a hover never
  walks a tile's geometry. Style documents and layers are `JsValue`s, so the style plan is a pure function.
  `MapSurface` is the one typed handle: mount, camera, `moved`, `jump` (animated or still), `restyle` (fetched or given
  style, transformed before MapLibre draws it), overlays that survive a restyle, `hovering` a layer. `SystemMotion`
  watches `prefers-reduced-motion`. `MapColour` reads a token of style.css for paint (no colour literal in code).
- Viewport and tile math: `Latitude`, `Longitude`, `Zoom`, `Position`, `Camera` (written `lat,lon,zoom` as master's
  map view was), `Bounds` (across the antimeridian), `Tile` (containing, bounds, covering), `Viewport` (bounds and tiles
  of a camera at a size).
- `web.explore`: `BaseMap` (Readable, Physical, Standard, Dark; master's `terrain` reads as Readable), `MapTone`,
  `MapMotion` (system, always, never), `MapPrefs` in the hash (`base`, `names`, `depthPhysical`, `depthReadable`,
  `lang`, `motion`, `at`; defaults write nothing) beside S1's `open`; `StylePlan`, master's style resolution as a pure
  `JsValue` transform (sources kept only for downloaded layers with their version, depth, credit and bounds, absolute
  tiles, names dropped or translated, sea depth shown or hidden, font faces made absolute) and the online raster style;
  `Regions`, the polity overlay of `PlacesOperations.Geo` at the span's middle with fill, outline and labels placed by
  MapLibre (polygon labels at the pole of inaccessibility, collision-checked), coloured by period on the `--ramp-*`
  tokens, filtered to dated regions meeting the span; `HoverCard` from the hovered feature's own properties (no request
  on hover); `ExplorePage`, the page with its toolbar (base map, names, sea depth, language, motion, the system-held
  notice) and the not-downloaded notice. The camera follows the hash both ways.
- Server: `web/boot.js` loads the vendored MapLibre module before `main.js` (master's order); the page's policy admits
  the configured tile servers for `img-src`/`connect-src` and `blob:` workers (master's `SecurityHeaders`), the other
  pages keep the strict policy.
- Not in this part: the Muted base map (master names its tile server in code; next needs a `ui.tiles-muted` key, a
  wire field and a contract row), contours (the maplibre-contour plug-in through the facade), non-Latin glyphs on the
  online styles' region labels, a selected place's own shape and its footprints (`PlacesOperations.Show`,
  `Footprints`), the time span from the timeline (S5; the configured default span until then), point layers (S4).

Tests: `web-kernel` 42 (10 suites; new `TileLawSuite` 7, `ViewportLawSuite` 6, `JsValueLawSuite` 8); `web` 44 (9
suites; new `MapPrefsLawSuite` 8, `StylePlanSuite` 7, `RegionsSuite` 4; `UiStateLawSuite` now generates map
preferences). Laws: the tile containing a position contains it; covering tiles hold every inside position's tile once;
antimeridian bounds covered on both sides; wrapping and Mercator clamping idempotent; a viewport contains its centre
and one zoom level halves its span; camera text round-trips; JS values round-trip through JavaScript and JSON; `null`
reads as absent wherever it stands; map preferences round-trip through the hash and defaults write nothing; every kept
style layer names a kept source and no placeholder survives; a time view shows a region only through a period meeting
the span (undated never).

## 7. Owner questions

Q1 (Playwright in next and a CI job), Q2 (the map facade in E-NULL's list), Q3 (the S0 restored copy's name): plan §6.

## 8. S4: points, legend, media and graph (branch `m10-s4`)

Implemented against master's point descriptors, tiled points, key, media popup, lightbox and graph panel:

- `PointLayers` carries visibility and source kind, site type, event kind/tier, picture kind, provider and license
  filters in the hash, independently of the windows and map preferences. Findings are initially visible. No
  `localStorage` is used. Optics is absent from this checkout's declared `web` dependencies; whole-value replacement
  preserves all other fields, as the S4 brief permits.
- `MapPoints` checks feature properties and coordinates through `JsValue`. Period views reject undated, inverted,
  non-finite and imprecise dates. Dense cells require dated bounds and no undated members. `Spots` pages through
  the viewport's findings; page/row identities keep identical-looking findings distinct. Sites, events and media
  follow vector tiles generated from `MapTilesOperations` and the configured maximum zoom. Switching a layer off
  removes its tile source. Tile media replaces the untiled media feed, so aggregate counts are not counted twice.
- `PointCloud` groups screen cells, draws diamonds/circles/squares/triangles through MapLibre's canvas, keeps
  event-only bubbles square, shows bubble counts and spreads a cluster into individual markers with legs. Dense
  server cells zoom in. Offscreen DOM proxies provide names, keyboard activation and focus cards. `MapKey` counts
  the drawn members, including dense cells. Fill colours come from the stylesheet's date ramp. A hover uses only
  the feature's own properties and makes no request.
- The facade reads only a rendered feature's properties and geometry, including inherited getters; it does not
  recursively walk renderer internals. Vector overlays survive a base-style change. No casts or null literals were
  introduced. S3's contours, labels, selected-place shapes and footprints are untouched.
- Media uses the Pictures operations' thumbnail/file paths, credits, author, license and source links. Source
  figures use the IIIF image and information operations. The lightbox handles Escape, traps Tab and restores focus.
  Image addresses must have the page's origin; source links must use HTTP or HTTPS.
- Graph windows call `ShowGraph` under `LibraryRead`, show master's empty state for an edgeless graph and otherwise
  draw directed, coloured edges and status-coloured nodes on a canvas. The immutable force layout has a fixed root,
  deterministic initial order, bounded steps and no dangling, duplicate or self links. Nodes can be dragged, the
  view zoomed, and a source opened from a node or its accessible button. The loaded root title updates the window
  caption and task bar; closing clears it. Animation stops on unmount. Physics and colours live in CSS.

Validation: `web/compile` and uncached `web/testOnly *` pass (86 cases, 16 suites); uncached
`web-kernel/testOnly *` passes (47 cases, 11 suites); uncached `boundary-dom/testOnly *` passes (8 cases, 2 suites).
Root `Test/compile`, the format check, the changed-source import audit (32 files, none requiring changes), and syntax
checks of the three new browser scripts pass. Gitleaks finds no leaks in the slice's commit range.

Uncached `architecture/testOnly *` passes (25 cases, 13 suites). A preceding run timed out in `ConceptSuite` with
`java.util.concurrent.TimeoutException: test timed out after 30 seconds`. The unchanged suite passed on rerun;
its source-scanning case took 19 seconds. No timeout or enforcement setting was changed.

The laws cover period filtering, legend totals, hash round-trips, cluster membership and weight, spiderfy separation,
projection round-trips, safe media targets, shallow feature reads and graph layout invariants. UUID media identities
have a DOM text round-trip law. The graph's edgeless view and loaded window caption have mounted jsdom tests.

Browser evidence is **notYet**. `modules/web/test/points.test.mjs` exercises the real MapLibre engine with fixture
tiles, keyboard proxies, hover without a request, media activation and graph loading. The fixture HTTP server served
a generated vector tile successfully. Chromium could not launch in the sandbox: `MachPortRendezvousServer … Permission
denied (1100)`; escalation returned `Rejected("approval request failed")`. This fixture suite is not evidence for the
live-density budget. `points-budget.mjs` requires all layers enabled and an explicit density prerequisite, and
measures focus-to-visible-panel latency for S2's live runner. Frame/memory/100 ms budgets remain unmeasured.

`modules/web/test/oracle/slices.json` assigns S4 the frozen `windows/graph` scenario and its budget path: **0/1**
scenarios replayed. No frozen answer was changed. No migration §6 row is proposed; parity remains unproven until S2.
