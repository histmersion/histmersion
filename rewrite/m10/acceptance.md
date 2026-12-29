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
| **S2** | browser harness and budgets | in review (§7) | the replay runner and budgets on next; CI job beside the merge base |
| **S3** | map and base maps | part built on `m10-s3` (§6); browser replay notYet (S2) | facade without casts; styles, tone, labels, regions, shapes, motion; scenarios and frame budgets |
| **S4** | point layers and legend | built on `m10-s4` (§8); replay and budgets notYet | canvas layers with DOM proxies, tiles, undated hidden in period views (law), legend, media, graph; hover budget |
| **S5** | filters, timeline, results | built on `m10-s5` (§9), joined to S3/S4 on `m10-line`; browser replay and typing budget notYet (S2) | `Filter` laws, paging laws, year bijection, timeline gestures; typing budget |
| **S6** | Library and My library | implemented on `m10-s6`; parity and budgets pending (§10) | every section and window; personal writes on a `*_test` copy; DOI through the existing M4 A2 operation |
| **S7** | Settings and Setup | built on `m10-s7` (§11); plugin discovery, browser replay and budgets notYet | every setting's control, draft/save/restart; wizard jobs; scratch settings file only |
| **S8** | research goals and lists | built on `m10-s8` for available operations (§12); browser replay notYet (S2); schedules wait for M9 S11 | goals tree and page, backlog/acquire lists; schedules after M9 S11 |
| **S9** | activity and item pages | built on `m10-s9` for the available operations (§13); browser replay and dependent operations notYet | polled structured log and worklog, job page, place/event/job pages; runs/managers after M9 S7/S11; jobs/counters after M9 S2, seen after M2 |
| **S10** | research overview, state, decisions, models | built on `m10-s10` over the M9 stack (§17), with S9's run/manager pages and goal schedules; jobs lists, counters and seen marks notYet (not on this base); replay and budgets notYet | each view against its M9 operations |
| **S11** | phone and tablet layouts | built on `m10-s11` (§14); its own browser suite passes on the fixture; replays at 390 and 820 px and the live-density gesture budget notYet (S12) | layouts and gestures at 390 and 820 px widths |
| **S12** | closure and equivalence | part built on `m10-s12` (§16): unreachable state, page script with the text width setting and the marks, themes from tokens, every browser suite green; replay equivalence (0 of 69 fixture scenarios match), live-density budgets and docs screenshots notYet | every row of §3 met; every S0 scenario replayed; budgets at live density; docs screenshots |

## 2. Oracle (S0)

Captured 2026-12-20 from master `da330851a5` (`.claude/worktrees/master-build`) on the JVM (`scripts/dev/m10/serve-master.sh`:
no runtime children, agents off, scratch settings, data and spool paths, master's Aegean base-map extract), driven by master's
own Playwright 1.64.1 (HeadlessChrome 156, ANGLE Metal on an Apple M4 Pro, 14 cores). The scenarios are
`scripts/dev/m10/scenarios.json` (74: 12 routes, 5 Library sections, 7 Research sections, 9 Activity tabs, 12 Settings
sections, 20 window keys and two windows together, 5 sidebar tabs and 3 filter states); each is captured at phone
390×844, tablet 820×1180 and desktop 1440×900 by `scripts/dev/m10/capture.mjs`. Per step the answer holds the address the
page settled on, every same-origin request it made but static assets (method, path, query, body, status; sorted,
unique) and the `ariaSnapshot` of the body. An answer is `<area>/<scenario>.txt` in the committed fixture set (plain
text since S2, so a diff stays reviewable) and `<area>/<scenario>.txt.gz` in the local live set; its index line is the
file, the SHA-256 of the uncompressed text and the slice that replays it. `node scripts/dev/m10/verify.mjs <answers> <items>`
checks a set against its index.

**Two sets.** The owner's corpus is private and the repository public (coordinator, 2026-12-20), so:

| set | database | scenarios | answers | index |
|---|---|---|---|---|
| live | the newest backup, `histmersion-20261220T025542Z.dump`, restored as `histmersion_m10_master_test` (schema V116; 18 GB): 1 439 sources, 17 554 findings, 1 818 744 places, 4 247 events, 26 681 pictures (assets), 14 776 jobs, 1 681 articles, 127 attestations | all 74 | local only, git-excluded: `.claude/notes/m10-oracle-web/live/` (51 MB as text, 7.6 MB packed), ids in `live-items.json` beside them | `oracle/web/live/index.txt`, SHA-256 `ea75d9759b66b8e76c20026a826db5ebe66cbfddd6ab486063cfa53ba8def93d` |
| fixture | a fresh `*_test` database master migrated and initialised itself (its bundled gazetteer: 45 965 places, 280 periods), then seeded through master's REST API by `scripts/dev/m10/seed-fixture.mjs` (three `zz_m10_*` sources with findings and citations, one article, one local place, one event, one goal, one backlog and one acquire item) | 69: every scenario but `routes/job`, `routes/run`, `routes/manager`, `windows/run`, `windows/manager` (a fresh database has no stable job, run or manager id); ids in `scripts/dev/m10/items.fixture.json` | committed: `oracle/web/fixture/` (1.0 MB as plain text since S2; 284 kB gzipped before), host paths written `{MASTER}`, `{SCRATCH}`, `{HOME}` | `oracle/web/fixture/index.txt`, SHA-256 `9a1fe6c8939d6a3338952985e4964f7cfa78811a29bf35d09a97e13950d2f5bd` (S0's `dcacd231…`: the same 69 answer hashes, the file names without `.gz`) |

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
| `/explore` — the map × timeline | S3, S5 | map and timeline joined (§6, §9); browser replay pending |
| `/library/{section}` (Sources, Articles, Upload, Doi, Merge) | S6 | implemented; replay pending (§10) |
| `/research/{section}` (Overview, State, Decisions, Goals, Activity, Backlog, Acquire, Models) | S8, S9, S10 | Goals, Backlog and Acquire built (§12); Overview, State, Decisions, Models built (§17); browser replay notYet |
| `/research/activity/{tab}` (Everything … Worklog) | S8 (Worklog), S9 (rest) | structured log, Problems and Worklog implemented (§12, §13); merged feed, job/run lists and browser replay notYet |
| `/research/goals/{slug}` | S8 | built (§12); browser replay notYet |
| `/settings/{section}` (General … About) | S7 | built (§11); browser replay notYet |
| `/setup` | S7 | built (§11); browser replay notYet |
| `/source/{citekey}` and `/article/{slug}` | S12 | partly (pages served: M3 S9, M5); page script for search-term marking notYet |
| `/place/{id}`, `/event/{id}`, `/run/{id}`, `/manager/{id}`, `/job/{id}` | S9 | place/event/job shell routes and details implemented (§13); run/manager pages and shell routes built (§17) |
| the hash carries open windows and filters (`UiState`) | S1 (windows), S5 (filters) | built (S1 windows, S5 filter and results tab); browser replay notYet |

### 3.2 Windows

| row | slice | state |
|---|---|---|
| `source:{ck}` · `article:{slug}` · `graph:{ck}` · `edit:{ck}` | S1 (keys), S6 (content) | keys: S1; contents: S6; replay pending |
| `jobs` · `upload` · `acquire` · `tasks` · `log` | S1 (keys), S6, S8, S9 | keys: S1; upload contents: S6 (§10); acquire/tasks/log contents: S8 (§12); jobs notYet (no jobs list on the M9 base, PR #740) |
| `key` · `about` · `runs` · `run:{id}` · `models` | S1 (keys, About), S10 | keys: S1, `run:{id}` §17; runs, run and models contents built (§17) |
| `approvals` · `goals` · `goal:{slug}` · `merge` | S1 (keys), S6, S8, S10 | keys: S1; merge contents: S6 (§10); goals/goal contents: S8 (§12); approvals contents built (§17) |
| `managers` · `manager:{id}` | S1 (`managers`), S10 | both keys and contents built (§17) |
| move, resize, minimise to a task bar (bug #96), restored from the hash | S1 | built (§5); browser replay notYet |

### 3.3 Explore

| row | slice | state |
|---|---|---|
| sidebar tabs Sources, Articles, Events, Places, Pictures | S5 | built (§9); browser replay notYet |
| filter bar: text, chips with autocomplete, period presets, bbox toggle, one `Filter` | S5 | built (§9); the map supplies the viewport box |
| results list: paging, grouping, detail, resizable width | S5 | built (§9); virtualisation (#102) notYet |
| map: MapLibre over vendored and online styles, tone, labels, regions, shapes, footprints, hover cards | S3 | built (§6, §6.1); joined to S5's span on `m10-line`; browser replay notYet (S2) |
| point layers on a canvas with DOM proxies, clusters, spiderfy, tiles, undated hidden in period views | S4 | built (§8); browser and live-density budgets notYet |
| layer toggles and filters, legend, map preferences persisted | S4 (S3 for preferences) | preferences in the hash: S3 (§6); layer state and legend built (§8) |
| timeline: histogram, drag/wheel/± zoom, named period, play, fold, year conversion (bug #153) | S5 | built (§9); the map follows the period; browser replay notYet |
| reduced motion, map motion settings | S3 | built (§6); browser replay notYet |
| media popup, lightbox, IIIF figures | S4 | built (§8); browser replay notYet |
| graph panel | S4 | built (§8); browser replay notYet |

### 3.4 Library, research, activity

| row | slice | state |
|---|---|---|
| Library › Sources table, Articles, Upload, DOI, Merge | S6 | implemented; replay and budgets pending (§10) |
| My library: bookmarks, notes, read marks, saved views, item menus | S6 | implemented; replay and budgets pending (§10) |
| Research › Overview, State, Decisions, Goals, Backlog, Acquire, Models | S8 (Goals, Backlog, Acquire), S10 (rest) | Goals, Backlog and Acquire built (§12); schedules and S10 built (§17); browser replay notYet |
| Activity tabs; run page; job page | S9 (runs after M9 S7) | structured log, Problems, Worklog and job page implemented (§13); run tabs and run page built (§17); merged activity and jobs notYet |
| counters and seen marks | S9 (counters after M9 S2, seen after M2) | notYet (no operation on the M9 base); the pills poll their own reads (§17) |

### 3.5 Settings and setup

| row | slice | state |
|---|---|---|
| every setting editable with typed controls, draft, save, restart notice; plugins, keys, Calibre, backups, people, credits, About | S7 | built for server-described fields (§11); undisclosed plugin fields and browser replay notYet |
| setup wizard with download jobs | S7 | built (§11); browser replay and provider parity notYet |

### 3.6 Cross-cutting

| row | slice | state |
|---|---|---|
| page and server agree on the build id; a mismatch reloads | M1 | met in M1 (design/web.md §6); re-checked in S12 |
| key-required mode (G106) | M1 | met in M1 (`KeyGate`); re-checked in S12 |
| server unreachable, newest wins, typed failures | M1 (`Request`), S12 (every view) | built (§16): one alert over every view from the one transport (`Reachability`, laws; `reading.test.mjs` in Chromium); typed `Loaded` states per view as before; browser replay notYet |
| theme light/dark from tokens; one control look | S12 (every slice keeps it) | met for the tokens (§16, `ThemeTokensSuite`); one look enforced by E-STYLESHEET; master's theme toggle not carried (migration §6, proposed) |
| phone and tablet layouts | S11 | built (§14): Explore, Library, Research and the windows at phone and tablet widths; replays and live-density budget notYet; the `/source` and `/article` text width control built in S12 (§16) |
| 100 ms rule for hover and typing | S2, S4, S5, S12 | notYet: no live-density run (§16) |
| sanitised Markdown and CSP on every page | M1/M3 (`Html.sanitised`, CSP `'self'`), S12 | met on next's suites (§16): every Markdown path through `MarkdownHtml`/`Html.sanitised` (`SanitisedPropertySuite`, hostile article in `ArticlePagesSuite`); the policy header on every app route (`WebPageSuite`), source and article page, refused and missing ones included (`ServerPagesSuite`, `ArticlePagesSuite`); browser replay notYet |

### 3.7 Server-rendered pages

| row | slice | state |
|---|---|---|
| `/source/{citekey}` | M3 S9; S12 for the marking script | built (§16): server marks, page script steps through them, text width control |
| `/article/{slug}` and `/article/index` | M5; S12 | built (§16): `/article/index` is the `index` article (master's address, `/articles` redirects there; `ArticlePagesSuite`); the page script as on `/source` |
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

**Next's figures** (S2, 2026-12-20): `npm run budgets:local` with `HISTMERSION_PERF_REPORT=1` against next's server on the
JVM from `m10-s2` (scratch paths), on `histmersion_m10_next_test`, a fresh restore of the same dump with the same counts
(1 439 sources, 17 554 findings, 1 818 744 places, 4 247 events, 26 681 assets, 14 776 jobs, 1 681 articles), dropped
afterwards. Parsed by the same `budget-figures.mjs` into `rewrite/m10/budgets-next.json`;
`scripts/dev/m10/budgets-compare.mjs` puts them beside master's. Next's page is the shell today, so only the shell's figures
are measured; every other figure is `notYet` until the slice that builds its surface adds its path (§7).

| figure | master, full speed | next, full speed | master, CPU ×3 | next, CPU ×3 |
|---|---|---|---|---|
| outcome | 10 passed | 1 passed, 9 `notYet` | 8 passed, 2 failed | 1 passed, 9 `notYet` |
| first render: FCP · shell (ms) | 512 · — | 224 · 212 | 976 · — | 172 · 180 |
| first render: map · markers · list (ms) | 536 · 631 · 651 | `notYet` (S3 · S4 · S5) | 1 076 · 1 398 · 1 429 | `notYet` |
| first render: long tasks · longest (ms) | 2 · 66 | 0 · 0 | 4 · 260 | 0 · 0 |
| heap after load (MB) · listeners · DOM nodes | 42.4 · 693 · 5 673 | 6.8 · 20 · 53 | not measured | 6.8 · 20 · 53 |
| hover, typing, article, pan, drag, layers, boundaries, playback, zooms, Library | as above | `notYet` (S3–S6) | as above | `notYet` |

The ×3 run went second, against a warmed server, so its FCP is lower than the full-speed run's. A shell this small isn't
a comparison with master's full page. The figures say the harness measures next's page the way master's suite measured
master's.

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

### 6.1 S3, second part (branch `m10-s3b`, stacked on `m10-s3`)

- Muted: the setting `histmersion.ui.tiles-muted` (`HISTMERSION_TILES_MUTED`, master's literal as its default), answered
  in `UiConfig.tilesMuted`, listed in the configuration reference and migration §6 (proposed); the page's content
  policy admits its host beside `ui.tiles`'; its credit names the Humanitarian OSM Team as master's did.
- Contours: the vendored maplibre-contour (master's file, unchanged) is loaded by `boot.js` before the page script and
  reached through the facade (`DemSource`, `ElevationTiles`, `MapLibreModule`; no cast, no null); Physical draws them
  when the terrain's relief is deep (a focus or on-demand terrain, as master's `deeperRelief`) and the `contours`
  preference (hash `contours=hidden`) allows; master's thresholds.
- Non-Latin labels on the online styles: the online raster style takes the vendored style's whole font faces (Latin,
  Greek, Cyrillic, Hebrew, Arabic, Armenian, Georgian with their unicode ranges), so region labels draw every script.
- The chosen place: a click on a region asks `PlacesOperations.Show` at the span's middle; its geometry is drawn as the
  `hm-place` overlay (fill, outline, point) in the accent token, and a panel shows its kind and period and every
  footprint (role, period, certainty, accuracy, citekey), with a close button.

Tests: `web` 45 (9 suites; `StylePlanSuite` 8 with the contour laws: a contour source exactly when drawn, terrain only
when deep; Muted's credit; `MapPrefsLawSuite` with contours in the round-trip and Muted's choice); `WebPageSuite` 7
with several tile templates; `SettingsContractSuite` with the added key. `PlaceShape` has no suite of its own yet:
building a `Place.Detail` in a test needs every field (open).

### 6.2 S3 in the browser (branch `m10-s3c`, stacked on `m10-s2`)

- `slices.json` lists S3 as built. Its one frozen scenario, `routes/explore`, is pending with its reason: master's answer
  also holds the sidebar, results and timeline (S5), the point layers (S4) and the reading marks (S6).
- Master's Aegean base-map fixture (`modules/web/test/fixtures/basemap/`, master's files unchanged, with their
  licences) is copied into the replay server's scratch `basemap.dir`, so the map scenarios draw what master's capture
  drew.
- The budget paths for S3's figures (`budgets/paths.mjs`): the first render's `mapMs` (the map's first `idle`),
  `mapPan`, `rangeAreas` (load and a map drag; the timeline drag takes its place with S5), `readableMap`,
  `physicalMap` (draw, pan, zoom, the names and language options) and their memory figures. The page reports the
  map's `idle` count and the drawn regions on the map element (`data-map-idle`, `data-drawn-hm-regions-fill`).
  `budget-paths.test.mjs` holds that every built slice's figure has a path.
- Two faults the first browser run found and fixed: a style document fetched by MapLibre (`Accept: application/json`)
  was refused 406 by the asset endpoint, which now offers JSON too; the page's requests now accept any type after JSON,
  so text answers (the places' GeoJSON) are not refused 406. Toggle buttons show their state with `is-current`.
- First figures (local, full speed, a fresh `*_test` database with the fixture and no catalogue, so no regions drawn;
  not live density): first render map 601–619 ms (budget 1 500), map pan input p95 25–30 ms, 0 % dropped; Readable
  drawn 318–1 224 ms, Physical 407–708 ms (budget 4 000); options input p95 13–19 ms; longest task 0–106 ms warm, 406
  ms once on a cold tile cache (Readable, budget 200). The budgets at live density and CPU ×3 wait for a restored copy.

## 7. S2: browser harness and budgets (branch `m10-s2`)

**The replay** (`modules/web/test/replay.test.mjs`, in `npm run test:browser`, so in CI's `browser` job):

- **Setup.** It makes a fresh `histmersion_browser_replay_test` on the cluster `HISTMERSION_TEST_DB_URL` names. It
  refuses any name but `*_test`. It starts next's server on the JVM on port 0 (`oracle/server.mjs`: the class path
  `scripts/dev/m10/classpath.mjs` resolves from sbt's `show server/Runtime/fullClasspath`, every path it writes in a
  scratch directory, `HOME` included, runtime and agents off).
- **Seed.** It seeds S0's fixture through next's operations by running S0's own `seed-fixture.mjs`, which sends the owner
  key the server wrote to `owner.key` beside its scratch config as `HISTMERSION_TOKEN` (ADR 0102: no network is the
  owner). Next takes all six of its writes and gives the same item ids. Every captured browser context opens a session
  with the same key (`POST /session`, `oracle/key.mjs`) before its first step, as the key gate would.
- **Walk.** It walks the frozen index in its order, so the seen marks fall as they did on master. A scenario whose slice
  `modules/web/test/oracle/slices.json` doesn't list as built is `notYet`. So is a built slice's scenario listed there as
  pending, with its reason.
- **Compare.** Every other scenario is captured at the three viewports in S0's format (`oracle/capture.mjs`) and compared
  with the frozen answer (`oracle/answer.mjs`) on three things: the address, the requests (as a set) and the
  accessibility snapshot (line by line), after both sides are normalised as §2 says. The normalisation covers relative
  times, byte and file counts, a transient "measuring…" and the database name. Screenshots are not a gate. A difference
  fails the suite, naming the viewport, the step, the part, and the lines only on one side.
- **Other modes.** `HISTMERSION_REPLAY_SERVER_URL` with `HISTMERSION_REPLAY_ANSWERS`/`HISTMERSION_REPLAY_ITEMS` replays
  against a running server instead, given its owner key as `HISTMERSION_TOKEN`: the live set, locally (S12).
  `HISTMERSION_REPLAY_OUT` keeps next's answers.
  `HISTMERSION_REPLAY_ALL=1` captures the `notYet` scenarios too, so a slice can see where it stands.
- **When it runs.** With no cluster or class path it skips and says why.

A slice marks itself built in `slices.json` in its own PR. From then its scenarios replay.

**Counts on `m10-s2`** (local, 2026-12-20, against a fresh `*_test` database on 55473): 69 fixture scenarios, **0
matched, 0 differ, 69 `notYet`**. No slice is built on next yet: S1 and S3 are in review, S5 is in progress. With
`HISTMERSION_REPLAY_ALL=1` the same run captured all 69 scenarios against next's shell (207 steps, every one settled
quiet, no page error, no request outside the origin) in 4 min 40 s.

**Laws** (`oracle.test.mjs`, `budget-figures.test.mjs`; no browser, no database):

- every frozen answer matches its SHA-256;
- the index is exactly the reachable scenarios in `scenarios.json` order;
- parse then render is the identity on all 69 answers (and on the 74 live ones, checked locally);
- normalising is idempotent and erases only host- and clock-dependent figures;
- an answer compared with itself matches, requests compare as a set, and a changed request, address or line is reported
  where it changed;
- the slice gating is total and in index order;
- items fill steps URL-encoded;
- redaction gives S0's tokens;
- the harness writes only to `*_test`;
- every server path is in the scratch directory;
- the budget suites are master's ten tests by name and order, every master figure has its budget, and master's own
  figures meet them;
- every hover and keystroke budget is 100 ms.

**The budgets** (`budgets.test.mjs`, `npm run budgets:local`: full speed, then CPU ×3):

- **The figures.** These are master's ten budget tests with master's limits (`budgets/figures.mjs`). Each figure names
  the slice that builds its surface: the shell's first paint, long tasks and memory now; map S3; markers, hover, events,
  zooms S4; list, timeline, typing, playback S5; article and Library S6.
- **When a slice lands.** A built slice's figure without a measuring path fails the suite, so the slice that lands a
  surface adds its path.
- **Where it runs.** Locally only, against `HISTMERSION_BUDGETS_SERVER_URL` (a server on a restored `*_test` copy at live
  density), with that server's owner key as `HISTMERSION_TOKEN`; each page opens a session with it. In CI it skips and
  says why.
- **Results.** Next's figures are in §4.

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

## 9. S5: filters, timeline and results (branch `m10-s5`, stacked on `m10-s1`)

Built (jsdom and law evidence; the browser replays of S0's Explore scenarios and the typing budget wait for S2):

- `web.explore.Filter`: the page's one filter (free text, title, chips for tag, author, place, topic and status,
  publication years, the deep-time period, sort, the box and whether it applies) with master's hash keys (`q`,
  `title`, `tag`, `author`, `place`, `topic`, `status`, `yearFrom`, `yearTo`, `from`, `to`, `sort`, `bbox`,
  `inView`); `normalised` orders reversed periods and keeps each chip once in its first place; `asked` is the one
  `Search.Asked` the sources, articles, facets and histogram requests share (the events, places and pictures tabs
  translate it to their inputs). `UiState` now carries the filter and the results tab beside the open windows, in
  one hash.
- `web.explore.QueryBar`: the free-text box (debounced by `ui.debounce.search-ms`), the chip input with
  autocomplete from `SearchOperations.Labels` (debounced by `suggest-ms`, at most `facet-suggestions` rows, arrow
  keys, Enter, Escape), removable chips, the period presets from `PeriodsOperations.Search` (those with a preset
  region), the "In view" toggle (enabled once the map gives a box, S3) and Clear.
- `web.explore.results`: `Sidebar` with the tabs Sources, Articles, Events, Places and Pictures (each shown only
  with its read permission), `Pages` over `Paged` (the server's order, newest answer wins, "More" appends the next
  page, a row already shown is kept once), sort, grouping by time, region or time × region over the histogram's
  tree (a time group narrows the period, a region group adds its place), source details (why it matched, the
  matched findings) and the source and article windows; the results width is dragged as `--sidebar-w`.
- `web.explore.timeline`: `Astronomical` years (bug #153: the hash and the queries carry historical years, the
  scale counts astronomical ones, so 1 BCE sits next to 1 CE and a span across year 0 counts only the years that
  exist), `Interval` with zoom (wheel at the pointer, ±), pan, drag selection, centring from the overview and play
  (one bucket per `ui.map-tiles.playback-bucket-seconds`, stopping at the end of time), the bucket width chosen
  round (1, 2, 5 × 10ⁿ) from the strip's width and `--timeline-bucket-px` and never above `ui.max-buckets` as the
  server counts them, `Bar` (the histogram's buckets as bars from edge to edge), the hover line and fold.
- Not in S5: the map's viewport and play on the map (S3, joined at the end), virtualised long lists (#102: the
  lists page with "More"), master's own saved periods in the preset menu (My library, S6), the goal filter (no
  `goal` on next's `Search.Asked`), the snippet's search-term marks (S12).

Tests: `web` 60 (10 suites; new `FilterLawSuite` 12, `TimelineLawSuite` 12, `PagedLawSuite` 5, `SidebarSuite` 5,
`UiStateLawSuite` now 3; generated laws at 300 cases each). Laws: a filter reads back from the address normalised,
writing is deterministic, normalising is idempotent, chips and period presets commute with the round trip, the
query survives a reload, unreadable entries are dropped; the year conversion is a bijection without year 0 that
keeps order (1 BCE next to 1 CE), a span written to the filter reads back as the same span, every gesture keeps the
span inside the limits and at least a year long, panning keeps the length and zooming out then in restores it; the
bucket width is round, monotone in the room and never above the server's bucket limit (counted as the server
counts), the bars cover the span edge to edge without gaps or overlaps; pages appended in the server's order give
the list with each row once in its first place, independent of the page size, a further page never moves a row
already shown, and ranks are total. `web-kernel` 7 and `architecture/testOnly *` 13 passed; root `Test/compile`
passed; format and import conventions clean. Typing and hover budgets: notYet (S2).

### 9.1 Joining S3, S4 and S5 on `m10-line`

One Explore grid hosts the existing map and point layers beside the query bar, sidebar and timeline. Map and
layer preferences, filters, tabs and windows share the hash without overwriting each other. The mounted map supplies
the viewport box; map findings carry the same search terms and chips as the sidebar. Regions, point tiles, media,
events and the selected place follow the timeline's ordered, clamped period without remounting MapLibre. Regression
laws cover the combined hash, period defaults and limits, and antimeridian viewport bounds. Browser replay and
live-density budgets remain unmeasured; the standalone slice evidence above remains historical.

## 10. S6: Library and My library (branch `m10-s6`)

This implementation has Scala.js laws and scripted jsdom checks, not equivalence evidence. No browser scenario has been replayed and no budget has
been measured. Fifteen scenarios are registered in `modules/web/test/s6-scenarios.json` and
`oracle/slices.json`; `modules/web/test/s6-budgets.mjs` measures typing, reading-pane changes and hover when S2
supplies its page and action on the counted restored copy. Frozen answers matched: zero; no S0 web answer is in
this branch.

Implementation:

- Library Sources and Articles use the existing typed search/list operations, the shared filter bar, source sort,
  bounded pages with Previous/Next, arrow/Home/End selection, and a reading pane. Shelf, selected item and Library
  sort join the page's hash state. Source and article contents, graph adjacency, source editing, Upload and Merge
  fill their existing window keys; loaded source/article titles update the window chrome and task bar.
- Source reading includes metadata, summary, findings, notes and citation counts; article reading includes its
  opening and cited sources. Reading lengths come from CSS tokens. The source editor sends metadata, topics,
  regions, tags, period, summary and notes through
  `PatchSource`, guarded by `ifUpdatedAt`. Reading markup and note previews use sanitised `Html` through `HtmlSink`.
- My library contains bookmarks (add/remove/rename), notes (add/edit/delete with the update guard), drafts kept
  while the page remains open, read/unread and opened marks, unread paging, recent items, and saved hash views.
  Item menus expose pinning, copying text/link/Markdown, page links, bookmarks, notes and read toggles, including
  the keyboard context-menu key and Escape. Write controls require their operation's `Allowed`.
- Upload encodes the existing Ingest multipart operation and reports its accepted job. DOI/arXiv uses
  `AcquireOperations.Ingest` (M4 A2 is already present), always requesting the legal-only chain, and shows the
  added/existing source and whether a legal copy was found. Merge uploads a streamed
  bundle through the same `Request`, reads plans and saved sessions, selects resolutions or parses a resolution
  file, saves with the session's expected timestamp, applies the plan and polls at `config.jobPollMs`.
- The shared browser request preserves binary/multipart entities; its separate streamed-file input is accepted
  only for operations declared streamed. Files retain the existing session and creation attribution path.

UUIDs enter through the DOM boundary. Dates remain in the existing wire decoding and Markdown renderers, so no
new DOM date implementation or enforcement dependency is required.

Validation: `web/testOnly *` passes 102 tests in 18 suites, including the hash and saved-view round trips,
total-order paging, keyboard selection, permission refusal, source editing and refresh, read/bookmark mutations,
note draft/save/discard behavior, DOI's legal-only request, merge-session revision guards and apply controls,
sanitised Markdown and window captions. `web-kernel/testOnly *` passes 24 tests; `boundary-dom/testOnly *` passes
8; `personal-wire/testOnly *` and `personal-wire-js/testOnly *` pass 11 each. The format check and package/import
audit pass (29 Scala files). `architecture/testOnly *` passes 25 tests in 13 suites. Root `Test/compile` passes.
The final rerun includes the bundle-edit plan guard and the completed CSS tokens.

Open scope:

- Seen: M2's `PersonalOperations.MarkSeen` is present, but its supported boards are goals, tasks, approvals, acquire
  and log; there is no Library board. Source/article opened and read marks are separate and implemented above.
- S0/S2 browser parity, personal writes against the test copy and live-density ≤100 ms measurements remain
  unproved. Sources and Articles render bounded pages. No native-image build was attempted; native evidence is
  CI-proved only after the required CI job passes.

Commit groups:

| subject | files |
|---|---|
| Send typed uploads through the shared browser request (`5ddc417fff`, signed) | `web-kernel` request `Call.scala`, `Encoding.scala`, `Fetcher.scala`, `Request.scala`; `RequestSuite.scala`; 24 tests passed |
| Lift identifiers at the DOM boundary (`77d09a6128`, signed) | `boundary-dom` `DomText.scala`, `DomTextLawSuite.scala` |
| Build Library and personal workflows (`318d7e5785`, signed) | `web/library` main sources and their eight test suites; `Shell.scala`, `Desk.scala`, `UiState.scala`, `DeskSuite.scala`; `web-kernel` `style.css`; `personal/wire` exposes its existing list codecs so scripted answers use the operation's wire encoding |
| Register S6 scenarios and record its acceptance evidence | the S6 scenario/budget files and their guide; `oracle/slices.json`; this ledger and `migration.md` |

## 11. S7: Settings and Setup (branch `m10-s7`)

Built through the existing wire operations; every field comes from `SettingsOperations.Read`, including unknown
future settings (Advanced). The section mapping groups server descriptions, never maintains a list of settings.

- `web.settings.Draft` keeps typed field keys and entered text, displays JSON-escaped defaults and values without
  losing Unicode or escapes, tracks only actual edits and unsets, drops a change when its original value is restored,
  and writes changes in the server's field order with the settings version. Undo restores all drafts. Locked and
  environment-only credentials cannot enter its write. A reference is shown and edited as a reference; no secret is
  disclosed and saves withhold literal-secret consent.
- Settings uses the server's kinds for flags, numeric text, lists and text/other values. It shows documentation,
  defaults, environment overrides, locks and restart requirements. Drafts survive section navigation. Save calls
  `SettingsOperations.Save` with exactly the edited keys and reload enabled; failed saves retain the draft, successful
  saves reread the description and retain warnings/restart notes. Reload and service restart use their operations.
  Readers see values without write controls. The browser-key window opens the existing session gate.
  Advanced searches all non-credential descriptions by key and documentation without replacing the input controls.
- Plugins shows registration, contributions and problems; Calibre shows its described settings and collections;
  Backups lists archives with operation-generated download links, starts a backup and follows a running backup with the configured job polling interval;
  People describes one owner/key (#168); Credits shows dataset attribution and licence links; About adds the build,
  corpus/job figures and storage report to the existing session/health view and window.
- Data shows map layers, gazetteer sources, event catalogues, picture providers and storage. Existing operations
  start map downloads, bundled initialisation, gazetteer fetches, period seeding/fetching, event imports and picture
  import jobs. Map removal has an explicit confirmation. Jobs started in this page are followed with
  `JobsOperations.Show`, with Pause/Resume/Cancel writes behind their permission. Polling comes from
  `/api/config`'s `jobPollMs`; presentation sizes come from CSS tokens.
- Setup has Welcome, Papers, Maps, Background, Agents, Calibre and Ready steps. Its forms reuse the server
  descriptions and Draft. Finishing saves the choices and completion before starting selected downloads; skipping
  saves choices and completion and starts none. A failed save starts no download. The summary and downloads show
  individual results rather than treating an admitted job as completed.
  Available map layers, background boundaries/presets and available GVP/NOAA event catalogues are recommended as on
  master. Background initialisation fetches the server-configured sources. Pictures and additional places remain
  opt-in; returning to a step preserves a deselected recommendation.
- `oracle/slices.json` registers S7's eleven proposed scenarios and the budget entry points in
  `modules/web/test/settings-setup.mjs`. No frozen answer was recorded or changed. Zero frozen answers matched;
  S0's slice total is unavailable at this base. Live-density browser replays, screenshots and budgets await S0/S2.
  Native validation is delegated to CI ("CI-proved" once the required job passes); no local native-image build was attempted.

Validation for implementation commit `1c01d7d1ce`: uncached `web/testOnly *` passed 85 tests in 14 suites (the four
new Settings/Setup suites contribute 25); `web-kernel/testOnly *` passed 21 tests in seven suites;
`architecture/testOnly *` passed 25 tests in 13 suites, including E-CONCEPT. The new generated laws run 300 cases
each. `web/compile`, root `Test/compile`, the format check (including its failing canary), the import audit of all
16 changed Scala files, the budget module's Node syntax check and `gitleaks git --log-opts="origin/next..HEAD"`
passed. The build logs `fatal: No names found, cannot describe anything.` during its version lookup without failing
these tasks. All request tests use scripted transports and scratch settings descriptions; this lane does not write
an installed settings file or use a database. The scratch-file end-to-end browser save still awaits S2.

Remaining operation/description gaps and parity work:

- **M4 plugin discovery:** Save accepts open `histmersion.plugins.<id>.enabled` keys and secret references
  (`util.settings.Catalogue.opened`, `Write.Edit.judged`); there is no missing write operation. Read describes
  open plugin fields only once they occur in the file (`config.settings.Layers.opened`). `PluginsReport` gives
  ids/enabled state/contributions, but no complete setting/credential descriptions. This lane edits described
  plugin/reference fields and does not invent the rest. M4 must expose the plugin defaults and credential
  descriptions before a fresh install has every toggle/reference form.
- **M9 S2 jobs list:** only jobs started in this page are known to the download panel. Recovering all downloads
  after a reload needs the jobs list; `JobsOperations.Show` alone cannot enumerate them.
- Master's dataset removal beyond basemaps has no matching operation here. Region-size presets and a place-search
  map-start chooser remain presentation parity work; the underlying map-start
  settings are editable from their descriptions. Browser theme/motion controls belong to S3/S12.
- No intended difference is proposed in migration §6. Do not mark Setup parity met before S0/S2's replays and the
  missing controls are closed.

## 12. S8: research goals and lists (branch `m10-s8`, based on S5)

Built and verified for the operations available on this branch:

- Research Goals: the slug-ordered, depth-first tree, roots including missing parents, every goal once even with a
  cycle; every server page is read with `/api/config`'s page size before forming the tree, then More reveals a
  stable prefix. Goal status badges use the existing light and dark goal tokens. A permitted writer can create a
  goal with notes and a parent; no plan, seeding or watcher is started implicitly.
- `/research/goals/{slug}`: question, status, identifier, period, tags, regions, parent, budget and provenance;
  sub-goals, approved plan and source, article, query and queue-item links. The permitted writer can edit title,
  question and status, add a typed link and unlink it. Source and article links open their S1 windows; a query
  updates Explore's filter. Backlog, Acquire and Worklog links carry the goal filter.
- Backlog, Acquire and Worklog: topics grouped as master (items by id, checkbox groups by first id, worklog groups
  newest day first); source references, DOI and HTTP links, bold and italic text; goal and job links, reasons,
  stored acquisition checks, completion dates and recorded provenance. Refresh, Show done, goal and text filters;
  More uses the configured page size and preserves existing row nodes. An item target includes done rows, reveals
  enough pages to reach it, highlights it and focuses it. Readers see no write controls. Queue writers can add,
  edit, complete, reopen and delete backlog items; worklog is append-only. Acquisition additions require the
  library-write permission; item mutations use QueueOperations' research-write permission.
- The `goals`, `goal:{slug}`, `tasks`, `acquire` and `log` windows show these same views. Worklog also has the route
  `/research/activity/worklog`. List choices (`tasksDone`, `acquireDone`, `logDone`, `listGoal`, `listQ`, `item`)
  share the hash with Explore and the open windows. No local storage, embedded polling interval or list limit.

The owner-approved prerequisite, `Declare Kindlings optics for the web part`, remains a separate commit for the
coordinator to land first. `UiState`, `ListState` and row updates use Kindlings lenses. The completion fixes the
controlled inputs' event bindings, renders lists from emitted Laminar values and the goal tree from the appended
page, preserves the hash in query-link targets, and encodes goal slugs at the route boundary. Text tokenisation
collects plain data before constructing DOM modifiers; the window-opening callback has a pure function contract.

Verification on JDK 25 (all test runs use uncached `testOnly`):

| check | result |
|---|---|
| `web/compile` | passed, including E-COPY, capture and separation checking |
| `web/testOnly *` | 83 tests in 12 suites passed; S8 has 11 law tests and 12 DOM tests |
| `web-kernel/testOnly *` | 21 tests in 7 suites passed |
| `architecture/testOnly *` | 25 tests in 13 suites passed, including E-CONCEPT |
| root `Test/compile` | passed |
| `boundary-dom/testOnly *` | 6 tests passed |
| `util-settings-config/testOnly *UiSuite` | 3 tests passed, including the resolver's bundled value and override |
| `util-settings-wire/testOnly *` | 3 tests passed |
| `bash scripts/enforcement/format-check.sh` | passed, including the E-FORMAT canary |
| import conventions, all changed Scala files | 16 inspected, including the optics prerequisite; 0 require changes; Scala CLI with `--server=false` |
| `gitleaks git --redact --log-opts="origin/next..HEAD"` | passed; no leaks |
| `git diff --check` | passed |

The generated laws run 300 cases each: deterministic total goal-tree and list order, hash round-trips and paging
composition. Examples also cover parent/child depths, malformed state, escaped and malformed goal routes, worklog
date precedence, stable filtered headings, target inclusion, and precise instant/budget DOM round-trips. The DOM
suite proves that More preserves existing rows, targets reveal and focus done items, filters update the hash,
successful writes refresh rows, readers have no write controls, acquisition and worklog use their own operations,
DOI links use an overridden resolver, query links retain the hash, and typed refusal, malformed JSON and an
unreachable server are visible on all five research surfaces.

The completion commit, `Finish S8 research views and their Scala.js proofs`, contains `Lists.scala`, `Research.scala`,
`Route.scala`, `ResearchLawSuite.scala` and `ResearchViewSuite.scala`. The ledger commit, `Record S8 validation and
accepted migration differences`, contains this file and `rewrite/migration.md`. The earlier checkpoint retains the
configuration, DOM, CSS and view scaffolding. Logs are `m10-s8-web13.log`, `m10-s8-gates.log` and the
`m10-s8-final-{format,imports,gitleaks}.log` files in the lane's notes log directory. The standalone formatter runs
on JDK 25 because its cached dependency cannot load on the default JDK 22; sbt runs with the same JDK through
`--server -batch`, which preserves that environment.

Browser equivalence and budgets remain notYet. There is no `oracle/slices.json` or `modules/web/test/` harness in
this checkout, so S8 cannot register with S2 here. The
scenarios to register there (budget path `modules/web/test/`) are:

| scenario | behavior |
|---|---|
| `s8-goals-tree` | paged goals, parent/child order, stage badges, goal links and reader permissions |
| `s8-goal-page` | direct goal route, sub-goals, approved plan, source/article/query links, missing goal |
| `s8-goal-links` | permitted add/unlink, goal's linked queue item leads to its highlighted row, row links back |
| `s8-backlog` | topic order, More preserves rows, Show done and filters survive reload, permitted writes |
| `s8-acquire` | acquisition operation, stored checks and goal links, read-only and writable sessions |
| `s8-worklog` | newest day first, item links and append-only controls |
| `s8-research-windows` | all five window keys reload their contents from the hash |
| `s8-research-failures` | typed refusal, malformed answer and unreachable server in every view |

Still notYet: goal schedules (M9 S11; this branch's `GoalOperations` has no schedule operation and `Goal.View` has
no schedules); plan/run/approval/manager actions and goal history (M9's operations and S9/S10); acquisition recheck
actions (no recheck operation in this branch's `AcquisitionOperations`); upload and source-fulfilment flows (S6's
forms); virtualised long lists (#102); browser replays, screenshots and live-density budgets (S0/S2). Native
evidence remains notYet until CI-proved; no local native build was run. No frozen answer was changed or matched:
0 replayed; S0 has not yet provided this slice's total. Migration §6 records all three differences (hash list targets, cyclic
goals and the configured DOI resolver) as `accepted (owner, 2026-12-20, bulk; veto later)`. No new owner decision or
implementation blocker remains for the available-operation scope.

## 13. S9: activity and item pages (branch `m10-s9`, based on S5)

Built for the operations available on this branch. The owner-approved prerequisite, `Declare Kindlings optics for
the web part` (`def775cde7`), remains a separate commit. State updates and law-test fixture updates use Kindlings
lenses as `E-COPY` requires. Browser parity remains with S0/S2; the unavailable operations are listed below.

- `Activity.Tab` carries master's nine tab addresses and labels. Everything currently shows the structured server
  log, with an explicit notice that the merged feed is not available. Problems asks for `ProblemRaised`; a problem
  opens its trace context through the existing log operation. Trace, job, source and problem filters share the hash
  with Explore and the open windows. Pages retain the server's total order, append each event id once, follow the
  cursor, and stop refreshing after older pages are loaded. Clear returns to the first page. Polls use
  `countersPollSeconds`; page sizes use `pageSize`, both from `/api/config`.
- Worklog reads `QueueOperations.ListQueue(log)`, groups days newest first (a topic's leading day, otherwise the
  newest entry's UTC day), and preserves file/id order within each day and between tied groups. It polls while
  mounted. `research.write` grants the add form; a reader has no write control. Additions state `via: web` to keep
  master's manual web provenance. The `log` window shows this view.
- `/place/{id}`, `/event/{id}` and `/job/{id}` serve the web shell with CSP, session handling and `no-store`, as
  master's `WebPaths` and `HttpApi.index` serve them. Incomplete paths and paths with extra segments remain 404.
  The page's typed routes encode and decode Unicode and reserved characters in one id segment. Explore's place
  and event results link to the new pages.
- Place details include dates, names, descriptions, contested extent, counts, hierarchy, types, external
  identifiers and the credited picture. Event details include dates, description, dating precision, hierarchy,
  place, credited picture, attesting sources, articles, nearby findings, unconfirmed candidates, catalogue credits
  and leads. Empty sections are absent. Text data reaches the DOM as text.
- The job page shows kind, status, subject, progress, timestamps, source and problems, and polls with `jobPollMs`.
  Pause/resume/cancel require `settings.write`, with actions selected from the current status. The server remains
  authoritative about stoppability; the wire detail has no stoppable-kind catalogue yet (M9 S2). Read permission
  is checked before any detail request; missing items, refusals and unreachable servers have visible states.

NotYet, with the operation or lane that supplies it:

- Jobs, JobList and counters: M9 S2's jobs listing and UI counters. The merged activity feed also needs its jobs,
  runs and decisions operations; the structured log is explicitly a partial view, not an equivalence claim.
- Seen marks: M2's `POST /api/ui/seen/{board}`.
- Running, Agents, Yours, Runs, `/run/{id}` and job-to-run redirection: M9 S7.
- Managers and `/manager/{id}`: M9 S11.
- Map selection from the place page: S3's map/hash join. Short Markdown in worklog text, complete preview-card
  wording and browser appearance still need the S0/S2 parity pass; the present view keeps text intact.
- Native evidence must be CI-proved; CI is pending and no local native-image build ran. Browser budgets, accessibility snapshots and docs
  screenshots: S0/S2/S12, not measured here.

The harness paths `modules/web/test/` and `oracle/slices.json` do not exist on this branch. S2 should register these
scenario names and measuring paths when it lands: `activity-log-paging-polling`, `activity-log-newest-wins`,
`activity-problem-context`, `activity-worklog-day-order`, `activity-worklog-add-permission`, `item-place-details`,
`item-event-details`, `item-job-progress-controls`, `item-permissions-failures`, `item-page-routes`. Related law and
DOM scaffolding lives in `modules/web/src/test/scala/com/histmersion/web/activity/`, `modules/web/src/test/scala/com/histmersion/web/items/`
and `WebPageSuite`; no frozen answer was captured or re-recorded. Frozen browser answers matched: 0; S0 has not
defined the slice total yet.

Verification on this lane:

- `web/compile`: passed. The resumed build exposed a route field colliding with `Route.tab`, tuple-lambda capture
  errors and unused private aliases; all are fixed. Law fixtures use lenses, named arguments, a tail-recursive
  paging loop and typed item identities. Recording transports are built in the test scope with Laminar state.
- `web/testOnly *`: 83 tests in 13 suites passed, with no ignored tests or cached suites. S9 contributes 23 tests:
  8 activity laws, 7 Activity DOM scenarios, 7 item-page scenarios and the additional route round-trip test.
- `web-kernel/testOnly *`: 21 tests in 7 suites passed, with no ignored tests or cached suites. The existing
  lockfile's jsdom dependency remains installed; no dependency or lockfile changed in this continuation.
- `server/testOnly *WebPageSuite`: all 7 HTTP route tests passed, including place/event/job routes, incomplete and
  extra paths, CSP, `no-store` and closed-session handling. The HTTP listeners used port 0; no database was used.
- `architecture/testOnly *`: 25 tests in 13 suites passed, including `ConceptSuite`; no ignored or cached suites.
- Root `Test/compile`: passed. No full server or root test suite and no local native-image build was run.
- `scripts/enforcement/format-check.sh`: passed, including its negative canary. The standalone formatter needed
  the installed JDK 25; the default JDK 22 cannot load its launcher's class-file version 67.
- `ImportConventions.scala --check`: 15 changed Scala files inspected, 0 require changes. `git diff --check`: clean.
- `gitleaks git --log-opts="origin/next..HEAD"`: passed, no leaks in the code commits. No frozen answer was changed.
- Commits use `git commit -S` and contain PGP signatures. Local `git verify-commit` could not read GPG's
  `trustdb.gpg` (`Operation not permitted`); automatic approval rejected the verification retry with
  `approval request failed`. Signature verification remains unproved here.

The interim differences from master are recorded in migration §6 as
`accepted (owner, 2026-12-20, bulk; veto later)`.

### 13.1 Joining S8 and S9 on `m10-line`

One typed activity route owns `/research/activity/worklog`, including links from goals and list items. The page
and Log window retain S8's goal and text filters, item targeting, bounded paging, rich text, source/DOI/goal links
and permission-checked append controls, with S9's configured polling while mounted. Activity's other tabs and
place/event/job pages coexist with the map, graph, Library, Settings and Setup routes.

Research list choices and activity filters share the hash with Library state, map preferences, point layers,
Explore filters, tabs and windows. The combined hash laws include both a typed Library item and a numeric queue
target. Activity and research edits preserve the other slices' state. Scripted configuration includes both
`tilesMuted` and `doiResolver`.

The standalone validation and harness-availability reports above describe the source branches. This combined
branch has next's S0/S2 harness and retains the S4, S6 and S7 registrations at their original paths. No frozen
answer was changed, and no new browser-equivalence or live-density budget result is claimed here.

## 14. S11: phone and tablet layouts (branch `m10-s11`, based on `m10-line`)

Built over S3's map and S5's panels, against master's `Viewport`, `MobileChrome`, `Sheet` and its browser suite's phone
and tablet tests (`browser.test.mjs`: the phone timeline, the drawer swipes, the shared search draft, the folding key,
#4431 at tablet widths, the four places on a phone, Library in a narrow window):

- `web.layout.PageWidth`: Phone, Tablet or Wide, from the window's size and pointer and `/api/config`'s
  `narrowMaxWidthPx`, `narrowMaxHeightPx` (a coarse pointer only: a phone held sideways) and `tabletMaxWidthPx` (0: no
  tablet layout), limits inclusive as master's media queries were; Wide until the settings arrive. The shell reads
  the size again on every resize and carries `is-narrow` with `is-phone` or `is-tablet`, so every view lays itself out
  from one classification in `style.css`.
- `web.layout.MobileChrome` on Explore at phone and tablet widths: a bar with the Filters button (a badge counts the
  chips the drawer hides), the search field, the timeline button showing the span, and the Map and layers button; the
  Filters drawer (the query bar) at the left and the Map and layers drawer (base map, names, depth, language, motion,
  point layers and their filters) at the right, with a title, a close button and a scrim; one drawer at a time; Escape
  closes an open drawer before a window sees it, but not while typing in it; swipes in from the screen's edge strips
  open a drawer, a swipe toward its edge closes it, counted only for the pointer that started it and never after a
  cancel or from a control; the timeline is folded on a phone and shown on a tablet, the map giving and taking its
  room; a drawer closes when the page grows wide or Explore unmounts. On a wide page the drawers are the old toolbar
  and query bar in place (`display: contents`), so the desktop page is unchanged.
- `web.layout.Sheet`: the results as a bottom sheet on a phone (peek, half, full; at the right, `--sidebar-w` wide, on
  a tablet), its height the hash entry `sheet` (written only when not `peek`); a tap on the handle steps on, a drag
  follows the finger (`--sheet-live`) and settles at the nearest height; choosing a source's details lifts a peeking
  sheet to half, on a phone or tablet only. The swipe thresholds, the drag threshold and the sheet's stops are
  `style.css` tokens read when the gesture ends.
- `web.explore.SearchDraft`: the typed search is one draft the bar's field and the drawer's share, written to the
  filter after `ui.debounce.search-ms` and never overwritten by its own echo (master's "phone and desktop search preserve
  multiword input" test: a trailing space survives the round trip). Library's query bar has its own.
- Library at phone and tablet widths: the list or the reading pane alone, the pane with "← Back to list", My library's
  shelves as a scrolling row; on a phone the table's rows stack with the title over the rest. Research, Activity,
  Settings and the item pages: the section navigation becomes one scrolling row under the bar, panes take the width,
  tables scroll inside themselves. Windows take the whole screen on a phone and keep their frames on a tablet.
- Not built here: master's `PageWidth` proper, the Reading/Page-wide control of `/source` and `/article`, waits for
  those pages' script (S12; migration §6 row M10 S11). Master's folding legend button and terrain notice: next's key is
  already a `<details>` (`Key`), and next has no terrain notice yet (S3/S12). The decisions pill and agent status in
  the bar wait for M9's counters (S9/S10).

Tests (all uncached, on JDK 25):

| check | result |
|---|---|
| `web/testOnly *` | 42 suites, 42 passed (new: `PageWidthLawSuite` 8 tests, `GestureLawSuite` 13, `MobileChromeSuite` 7, `SearchDraftSuite` 2; `SidebarSuite` 6 with the sheet's classes; `UiStateLawSuite` 6 with the sheet in the generated state) |
| `architecture/testOnly *` · `web-kernel/testOnly *` · `server/testOnly *WebPageSuite *ServerPagesSuite` | 13 · 11 · 2 suites, all passed |
| `web/compile` (E-STYLESHEET: every new class and token named by code or a rule), `scripts/enforcement/format-check.sh` | passed |
| `node --test modules/web/test/{oracle,budget-paths,budget-figures}.test.mjs` (the registry with S11 in it) | 25 tests, 25 passed |
| `node --test modules/web/test/layout.test.mjs` (fastLinkJS page, S4's fixture server, Chromium on ANGLE Metal) | 4 tests, 4 passed, three runs in a row |
| gesture figures on the fixture (`layout-budget.mjs`, two frames after the tap, max of 10) | Filters 33.6–34.1 ms, Map and layers 33.5–34.1 ms, timeline 34.1–36.4 ms, sheet 33.8–34.3 ms; under SwiftShader the timeline took 86–142 ms (the map redraws at its new size in software), so there the suite asserts the drawers and the sheet and records the timeline |

Laws: the layout is monotone in the width, a fine pointer's height never decides, a coarse pointer is never laid out
wider, a tablet limit of 0 leaves no tablet layout; opening and closing swipes exclude each other and mirror between
the edges; a short or mostly vertical movement is no swipe; a gesture's travel is its displacement; a tap cycles the
sheet with period three, raising is idempotent and never lowers, a release settles at the nearest stop (a stop at its
own height), a grip drags only beyond its threshold either way, a dragged sheet never sinks below its peek; the sheet
reads back from the hash and is written only when not peeking.

Registered in `oracle/slices.json` as S11 (no frozen scenario of its own: the phone and tablet steps of every scenario
replay with their slice and are compared in S12), with `layout.test.mjs` and the budget path `layout-budget.mjs`
(100 ms, to be run at 390 × 844 on the restored live copy with every layer on). Replayed: 0. S4's fixture server
(`points-fixture.mjs`) gained the `tilesMuted` and `doiResolver` fields `/api/config` has answered since S3 and S8;
without them the page could not read its settings, and `points.test.mjs` still stops later, at its cluster proxies
(S4's, unchanged here).

Differences from master: migration §6, rows M10 S11 (proposed).

## 15. Owner questions

Q1 (Playwright in next and a CI job), Q2 (the map facade in E-NULL's list), Q3 (the S0 restored copy's name): plan §6.
S9's Kindlings optics prerequisite was approved by the owner on 2026-12-20 and is present on this branch.

S6: clarify whether Library needs a seen board or seen marks belong only to the existing activity boards. No
approval is inferred. The earlier DOM date dependency question is withdrawn: the implementation needs no new
dependency or enforcement change.

S7 question for M4: expose plugin defaults and credential descriptions
even when the settings file contains no overrides; Save already supports the writes.

## 16. S12: closure (branch `m10-s12`, 2026-12-22)

**First attempt (`f4374736d6`), superseded.** It stopped because a personal text width needed a schema change, and
because Chromium could not launch in its sandbox. The owner then decided (2026-12-22) that the width is a saved
setting through the existing settings service, with no migration (migration §6, row M10 S11, accepted).

**Built** (commits `8481d158d1`, `0153a14b68`, `f3a273411e`):

- **S4's browser test.** `points.test.mjs` failed for a real fault: MapLibre gives a vector tile feature's properties
  as an object without a prototype, and the facade's `instanceof Object` test read every tiled site, event and
  picture as absent, so period filtering dropped them all and no cluster formed. `JsValue` now reads any non-null
  object by `typeof` and `Object.keys` (law over generated prototype-less records and features). The test's own two
  races (counting requests before the debounced reloads settled; expanding the cluster from before the pictures
  arrived) wait for the right state; no assertion was dropped. `smoke.test.mjs` had failed since S3 added
  `boot.js`: its fixture now serves the boot script and the vendored files.
- **Server unreachable, every view.** `web.kernel.request.Reachability` taps the one transport the shell hands every
  view: a request the server does not answer raises one alert at the top of the shell; the next answer lowers it;
  "Try again" asks the version. Each view keeps its typed `Loaded` state and what it loaded before.
- **Themes from tokens only.** `ThemeTokensSuite` (server): every colour literal in `style.css` is a token on
  `:root`, and the `prefers-color-scheme: dark` block holds only `:root` tokens the light theme defines. The mark
  colours are tokens (`--mark-bg`, `--mark-ink`) in both.
- **The pages' script.** `/source` and `/article` load `main.js`, which installs `web.pages.ReadingPage` when the
  page has no `#app`; the pages carry the session's CSRF meta (issued or resumed as the app's page does, `no-store`;
  fragments carry neither). `n` (outside a field) and "next ▼" step through the server's `mark#hl…` in order and
  round again (`MatchNav` laws), scrolling the current one into view and outlining it.
- **Text width.** `histmersion.ui.page-width` (`HISTMERSION_UI_PAGE_WIDTH`, `reading` default, `wide`) in
  `reference.conf`, the settings contract and the configuration reference. The page reads it with
  `SettingsOperations.Read` (prefix the key) and writes it with `Save`, which already serves REST
  (`POST /api/settings`), MCP (`settings_write`) and the CLI (`config set`), so no operation, contract snapshot or
  CLI help changes. Reading unsets the key; a failed save says so and the page returns to the saved width. The
  control needs `settings.write`; a `settings.read` holder sees the saved width without it; anyone else reads at
  the reading width. The state is the class `is-wide` on the page; `style.css` lifts the measure.
- **`/article/index`** is the `index` article at master's address (`/articles` redirects there), already covered by
  `ArticlePagesSuite`; it now has the page script like every article.
- **Sanitised Markdown and CSP**: every Markdown path goes through `MarkdownHtml`/`Html.sanitised`
  (`SanitisedPropertySuite`, the hostile article of `ArticlePagesSuite`); the policy header is checked on every app
  route (`WebPageSuite`) and on source and article pages, found, missing and refused (`ServerPagesSuite`,
  `ArticlePagesSuite`). The pages' script is same-origin, so the strict policy admits it unchanged.

Differences proposed in migration §6 (rows M10 S12): no theme toggle (system theme only, G106), one unreachable
alert, the pages' script without master's top bar and previews.

**Checks** (pinned JDK 25.6.5.1, uncached `testOnly`):

| check | result |
|---|---|
| `web-kernel/testOnly *` | 12 suites passed (new `ReachabilityLawSuite` 4; `JsValueLawSuite` 10) |
| `web/testOnly *` | 45 suites passed (new `TextWidthSuite` 3, `MatchNavLawSuite` 3, `ReadingPageSuite` 4) |
| `server/testOnly *ServerPagesSuite *WebPageSuite *ThemeTokensSuite *ArticlePagesSuite *ArticleRenderSuite *OpenApiContractSuite *McpContractSuite` | 7 suites passed |
| `util-settings-config/testOnly *` (`SettingsContractSuite` with the key) · `cli/testOnly *CliHelpSnapshotSuite` | 11 · 1 suites passed |
| `architecture/testOnly *` | 13 suites passed |
| `scripts/enforcement/format-check.sh`; `ImportConventions.scala --check` on the 20 changed Scala files | passed; 0 need changes |
| `npm run test:browser` (`web/fastLinkJS`, Chromium 1248) | 34 passed, 0 failed, 11 skipped (10 budgets: no live server; replay: no cluster named), three runs in a row; `points.test.mjs`, `smoke.test.mjs`, `reading.test.mjs` among the passes |

`ResearchOracleReplaySuite` (DB-gated) changed only to strip the per-request session meta before comparing pages
with master's captures (`PageCapture.served`); it was not run here.

**Replay, fixture set.** `replay.test.mjs` on a fresh `histmersion_browser_replay_test` (cluster 55473, next's server
on the JVM, S0's seed through next's operations, all six writes taken) with `HISTMERSION_REPLAY_ALL=1`: all 69
scenarios captured at 390×844, 820×1180 and 1440×900 without a page error. Compared with the frozen answers by
`oracle/answer.mjs`: **0 of 69 match at any width**; differences in the settled address at 93 steps and in the
requests and the accessibility snapshot at all 207. `slices.json` therefore still lists only S3 as built: marking a
slice built makes its scenarios a gate, and none would pass. Closing the replays is per-view work against the
frozen answers (request shapes, addresses master settled on, the accessibility tree), slice by slice.

**Not done, with the reason:**

- **Live-density budgets and the live replay set**: both need the newest dump (8.7 GB) restored as a `*_test` copy
  (18 GB). The disk had 13 GB free at the start of this lane and 5.9 GB at its end, so no restore was attempted.
  `HISTMERSION_BUDGETS_SERVER_URL` was never set; the budget suites skipped.
- **Docs screenshots**: not regenerated; they follow the replays.
- **Every S0 scenario replayed as equal**: 0 of 69 (above).

No frozen answer or snapshot was re-recorded; the only database touched was the replay's own scratch
`histmersion_browser_replay_test`, which the suite drops; no native build ran.

## 17. S10: the automation surfaces (branch `m10-s10`, on the M9 stack with `m10-app-wide`, 2026-12-25)

Built on `origin/m9-stack` (`9a1bc05c04`) with `origin/m10-app-wide` merged, in `web.automation` behind one facade
(`Automation`) the shell, Activity and the goal page call:

- Research › Overview (`OverviewView`), State (`SchedulerView`), Decisions (`DecisionsView`) and Models
  (`ModelsView`), each against its M9 operations (autopilot, scheduler and focus, approvals and digest, models and
  quota, managers, goals); writes take `Allowed[research.write]` or `Allowed[settings.write]`, readers see none.
- `/run/{id}` (`RunPage`) and `/manager/{id}` (`ManagerPage`): new `Route` cases, served by the server's `WebPage`
  like `/job/{id}`; the windows `runs`, `run:{id}`, `models`, `approvals`, `managers`, `manager:{id}` (new
  `WindowKey.Run` and `WindowKey.Manager`).
- Activity's Running now, Agent work, Your actions and Every agent run over `RunOperations.ListRuns` (`RunsView`),
  with `runStatus` and `runPipeline` in the shared hash (`RunSelection`); goal schedules (`GoalSchedules`); the top
  bar's agents and decisions pills (`TopPills`).
- Polling uses `/api/config`'s `countersPollSeconds` (pills, managers, State) and `jobPollMs` (runs, a live run, a
  busy manager), and stops when the view unmounts or the item settles; lists keep rows keyed by id and page with
  the server's cursor.

NotYet: the background jobs tabs and window (no jobs list on this base: `JobsOperations.Page` is PR #740), UI
counters and seen marks (no operation on this base), the merged activity feed, master's per-item open-work history
on State (no M9 operation; the scheduler's view replaces it — a migration §6 row to add), and the smaller controls
listed per item in [missing-features.md](missing-features.md) (1–16).

Verification (JDK 25.0.5, sbt server at 4 GB):

| check | result |
|---|---|
| `web/compile` (E-STYLESHEET, E-FORMAT, E-ARG, E-INIT, capture and separation checking) | passed |
| `web/testOnly *`, `web-kernel/testOnly *`, `boundary-dom/testOnly *` | 72 suites, 435 tests, 0 failed; S10 adds `AutomationLawSuite` (13, generated laws at 300 cases) and `AutomationViewSuite` (9) |
| `server/compile` | passed (no server test source compiled) |
| `web/fastLinkJS` + `node --test 'modules/web/test/**/*.test.mjs'` (Playwright 1.64.1, chromium 1248) | 56 tests: 45 passed, 11 skipped (budgets without `HISTMERSION_BUDGETS_SERVER_URL`, the replay without `HISTMERSION_TEST_DB_URL`), 0 failed; `automation.test.mjs` adds 2 |
| `web/fullLinkJS` | not run to completion: the linker ran out of the 4 GB heap; the browser suites ran on `fastLinkJS` |
| `scripts/enforcement/format-check.sh`; `ImportConventions.scala --check` on 29 changed files | passed; 0 require changes |

The runs window's state filter updates the hash and asks the server within the click's own task (measured in the
browser suite, under 100 ms); live-density budgets were not measured (no restored copy). No frozen answer was
re-recorded; `WindowKeySuite` now expects `manager:<id>` to open a window, since M9 S11 brought the id.

## 18. Web port: Research (branch `web-port-research`, 2026-12-28)

The owner's verdict on the rewritten Research place was "unreadable"; this lane ports master's views
(`ResearchOverview`, `ResearchState`, `ApprovalsView`, `GoalsView`) onto next's wire and styling rules. Compared side by
side in Chromium at 1440×900 and 390×844: master is the live app (every non-GET request blocked), next is the
rehearsal copy `s2_20261228_test` on :18800 with this branch's `fastLinkJS` bundle and stylesheet served in place of the
candidate's (Playwright route), so no server was rebuilt or restarted. Screenshots: `.claude/notes/web-port/research/
<screen>/{master,next,next-ported}{,-phone}.png` (git-excluded).

| screen | master behaviour | next before | next now |
|---|---|---|---|
| Overview | page title; "N wait for you · M the agents will handle" line; agents' three-way control with master's words; the three OLDEST decisions with reason, proposer (`agent work 1234abcd`), evidence buttons, accept/reject and "N · oldest waiting X days"; the six latest top-level goals with stage badge, steps and progress bar, blocker line, "All N"; activity chips; managers | scheduler line, newest decisions, goals empty (first page held no top-level goal), no activity | ported, except the activity list's six rows and the managers' fold (see gaps) |
| State | the research state: totals, text filter, "Waiting for you" by next step, "Agents will handle" by now/today/later, acquisitions table, providers' attempts per item, hand a task over or take it back | the scheduler's queue | ported (`StateView` over `AcquisitionOperations.State`/`Why`, `QueueOperations.PatchItem`) |
| Needs your decision | digest line and kind buttons (pick a kind), state buttons with counts, kind chips with counts, subject filter, explanation line, select all/unselect/approve or reject selected, "Latest N of M approvals · …", rows with tick box, state badge, the change with source links, evidence, creator, quote, note, result, `#id · run … · kind · proposed …`, note field and Approve/Reject | digest table with accept/reject all per kind, state toggles, kind select, rows with question only | ported; bulk decisions go through next's one `DecideAll` (ids), confirmed first |
| Goals | page title, stage legend, badges with glyph and capitalised stage, tree | lower-case badges without glyph, no legend | ported |
| Activity | page title, tab chips, ONE merged feed of runs, jobs and worklog notes ("Waits for you", "Done · 11:36", "Note · 11:36") with cancel buttons | the structured request log under link-styled tabs | title and chips ported; the merged feed needs a server operation next does not have (master's `/api/activity`), so the tab still shows the structured log |
| Backlog, To acquire, AI models and limits | page titles; master's models page is plans with meters, a chains table, allowances, problems | panel headings; models as per-role cards | page titles and the full-width pane ported; the models layout not yet |
| run page, manager page, goal page | master's run head, facts, steps table and trace; manager and goal pages | different layouts | not yet |

Interactions checked on the copy: a kind chip and a digest button narrow the decisions list; a state button reloads
with its count; the state filter narrows every group as typed; "What the providers said" opens the attempts. Every
write (accept, reject, bulk, hand over) was left unclicked on live; on the copy only reads were exercised.

### 18.1 Research part 2 (branch `web-port-research-2`, 2026-12-29)

Same setup as above (live master read-only, every non-GET aborted; the copy on :18800 with this branch's bundle and
stylesheet routed in). Screenshots: `.claude/notes/web-port/research/<screen>/{master,next-ported}{,-phone}.png`;
decisions blocks in `decisions/{master,next-ported}-{plan,draft,decided-by}.png`.

| screen | master behaviour | next now | left out, with the reason |
|---|---|---|---|
| AI models and limits | refresh, check providers (doctor), plans with a used bar and floor marker per window, reset, reading age and source, hold/release, refresh; chains table (role, chain with each model's state, edit/reset, next call, from); allowances with change/remove and an add form; problems | ported | an allowance's used/left bar: next's allowance status carries no per-limit usage; the plan's refresh mode and plan type: not on next's wire |
| run page | "Agent run · <pipeline>", pin as window, run head with state, dry run, target and options, paused/waiting lines, goal, facts, controls, warnings, steps table (master's columns, failed attempts red, narrow cards), trace per step | ported (plus manager and parent links) | the resume budget field (next's resume takes none from the page); the queue items the run wrote (QueueView.ofJob) |
| manager page | title in words, badge, status, facts, pause / pause + runs / resume / stop, in flight and items with hold / priority / skip / release / reopen, status toggles, hints with retire, events, settings editor | ported, except the settings editor | the settings editor and the "today" spend line: next's manager record has no day spend; editing settings is next's UpdateManager, not yet in the page |
| goal page | head (crumbs, question, provenance, stage, steps done, currency schedule, check now, pause/resume, edit), Plan card, What it produced, History | ported; the facts, sub-goals, links and approved plan stay below | "on the map" and Library filtered by goal: next's filter has no goal field (foundation lane); History lists nothing until the merged feed exists (item 5, G8) |
| decisions: plan and draft blocks | rationale, sub-goals, queries, works (in corpus / to acquire), dropped; draft line, self-check, not used, the text; "decided by" chips | ported, read from the proposal JSON | none |
| Backlog, To acquire | show done / add item toggles and the count; one heading per topic; tick box, text, reason, check, goals, provenance, edit/delete | ported | Re-check all / Re-check now, Upload…, Link existing source…: no acquisition re-check operation on next's wire; source references show citekeys, not master's author-year preview labels |
| `--fs-2xl` | defined with `.page-title` | defined; `.page-title` uses it | no new colour token was needed: every colour used is an existing themed token |

Interactions checked: models — check providers shows the provider check, edit opens the chain as typed, cancel
closes it, add an allowance opens the form (copy only, nothing saved); decisions — "Plan a goal" and "Make an article
readable" chips show the plan and draft blocks on both sides, a "decided by" chip narrows the list (copy). Writes
(save chain, hold, pause, approve, tick) were left unclicked.

### 18.2 Settings (branch `web-port-settings`, 2026-12-29)

Live master at :8000 read-only (every non-GET aborted); next = the `s2_20261228_test` candidate at :18800 with this
branch's bundle and stylesheet routed in, every non-GET aborted. Screenshots:
`.claude/notes/web-port/settings/<section>/{master,next-before,next-ported}{,-phone}.png` for all twelve sections at
1440×900 and 390×844, plus `sources/next-typed.png`, `advanced/next-search.png`, `general/next-start-place.png`,
`keys/next-consent.png`.

| section | master behaviour | next now | left out, with the reason |
|---|---|---|---|
| side navigation | master's labels and slugs (`sources`, `ai`), "Rarely needed" group, "Run the setup again" | ported | none |
| page head | the section's title and one-line lead | ported | none |
| General | theme and map motion radios; "Where the map opens": last place or a chosen place, place search with hits, "Use the map's view now", the opening described, Save/Undo | ported | the first card is "How the page looks", not "In this browser": next keeps the theme as a server setting and map motion in the address (migration.md §6 rows 551, 557); "Use the map's view now" appears once the page's address holds a camera |
| Data and downloads | lead with the disk meter; Downloading now (pause, resume, cancel); Maps (background map: check for update, update/download, remove with "sure?"; sea depth); places, periods and events rows (counts, loaded dates, update/load); pictures rows (fetch new pictures, turned-off note) | ported | "Choose the area, the depth and detailed relief" (master's `MapRegionsView`): not ported in this item, listed as open |
| Where to look for sources | contact e-mail card; finders as plugin switches | ported; a plugin with no `enabled` key in the file gets its switch from its plugin state | none |
| AI agents | lead linking Research › AI models and Keys; research agents card; AI providers card | ported | none |
| Keys and passwords | this browser's key card; plugin keys as references (environment, KeePassXC, 1Password, Bitwarden, the value with consent), Save/Remove, the reference checked; keys kept in the environment | ported | the browser card opens next's key window (next keeps no key in browser storage, §6 row 308) |
| Calibre and files | Calibre library card, files on the server card | ported, plus next's collections card (reachability) | none |
| Backups | how many to keep; back up now; the list | ported (Download per backup kept from next) | none |
| Plugins | built-in plugins as switches with state and what each provides; added to this install: the plugin set's line (digest, jar count, mode, jar names, or "first-party plugins only") and one muted line per jar | ported (fix-plugin-set: `GET /api/plugins` carries the set the relink recorded); plus next's warnings and not-installed lines | none |
| People and access | one person, one key, link to Keys | ported | none |
| Advanced | lead, find a setting, the settings file, sticky Save/Undo, one folding block per section (count, doc), blocks open on a matching search | ported, plus "Read the settings file again" (next's Reload) | none |
| Credits and licences | data sources table | ported | "The base map shown now": next's credits carry no current-map line |
| About | refresh; server, health, job queue, store, storage sections | ported | master's "Backups" (last backup) and per-plugin rows: not on next's About wire |

Interactions (next, on the copy): typing in the contact e-mail marks the row changed, the button reads "Save the
change" and Undo restores the value — 18 ms per keystroke at most; "Find a setting" opens the matching blocks — 47 ms
per keystroke; the place search lists hits (19 ms per keystroke) and picking one describes the new opening; map motion
writes `#motion=never`; the key form's "value" choice shows the consent box and a password field, and an empty
reference is refused before anything is sent. No write reached the copy (every non-GET aborted; none was attempted by
these steps except the refused key, which the page stopped).

Tests: `SettingsSuite` (19: the generic controls on Advanced, save/undo/restart notice, reader, no read, the contact
card, the finder and plugin cards, the plugin-state default, save labels, block opening, row status, names, key
references, the start place's settings, geometry to view, the disk share, the side navigation),
`WizardSuite`, `DraftLawSuite`, `SetupLawSuite` and the shell suites pass; `npm run test:browser` passes 47 (10
skipped).

### 18.3 To acquire: re-check, upload and link (branch `web-port-settings`, 2026-12-29)

Closes the 18.1 gap. Screenshots: `.claude/notes/web-port/acquire-actions/{master,next}{,-phone}.png`,
`next-link.png`, `next-upload.png`.

| behaviour | master | next now |
|---|---|---|
| Re-check all | in the list's bar, hidden while the list is narrowed to a goal; says what it closed/found, or links the background job and Activity | ported over `acquire_recheck` with `all` |
| Re-check now | per open item | ported over `acquire_recheck` with the item's `id` |
| Upload… | opens the upload form filled from the item, the OCR job ticking it off | ported: the window `upload:<item>` (`WindowKey.UploadFor`) opens the form with the item chosen and its citekey, title, year and DOI filled |
| Link existing source… | searches the corpus (title, else author, else text), a hit ticks the item off with "ingested as [[citekey]]" | ported (the tick is next's queue patch: status done and the reason with the tag) |

Checked on the copy: 20 open items show the three buttons; "Re-check now" sent only the aborted POST and showed
"Could not re-check"; the picker listed corpus hits for the item's title; Upload… filled the form from item #475.
`UploadFormSuite`, `WindowKeySuite` (the `upload:<item>` round trip) and `ResearchLawSuite` (the re-check request, the
ingest tag, the picker's query) pass.

### 18.4 The goal filter and the goal page's links (branch `web-port-settings`, 2026-12-29)

Closes the 18.1 goal-page gap now that the shared search filter takes `goal` (#806). The web filter gains a goal chip
(`goal=<slug>` in the address, shown as "Goal: <slug>" among the active filters and removable like any chip); the
source searches send it as `goal` and the events list as its source facets' `goal`. The goal page's "Sources brought
in" row reads "N sources · on the map" as master's: each link narrows the filter to that goal alone and opens Library or
Explore. Side-by-side: `.claude/notes/web-port/goal-filter/{master,next}-{goal,map}.png` — both land on
`/explore#goal=abrahamic-scriptural-folklore-transmission` with the same active chip; next's requests carry `goal=`
(the copy's Dec-28 server predates #806, so its lists are not narrowed there yet). Tests: `PlacePickerSuite`,
`ResearchLawSuite`, `ResearchViewSuite`.

### 18.5 Unseen-activity dots and counts (branch `web-port-settings`, 2026-12-29)

Master's side links for Backlog and To acquire carry a dot while their board has something new and the count of what
waits, and opening the list marks its newest change seen. next now polls `GET /api/ui/counters` (#805) every
`countersPollSeconds`, shows the dot (`.has-news`, master's rule) and the count (99+ above 99) with a spoken summary,
and marks the board seen (`MarkSeen`) when Backlog or To acquire is the page shown. The copy's Dec-28 server has no
counters endpoint, so the comparison is master's live screen against `NoticesSuite` (boards per page, badge, spoken
text, when to mark); proved on a server with #805 by the next rehearsal.

### 18.6 Map regions, the setup page and the credits' base map (branch `web-port-settings`, 2026-12-29)

Master's `MapRegionsView` is ported as `settings/MapRegions`, behind Data › Maps › "Choose the area, the depth and
detailed relief": what is downloaded (the map's box and zoom with its size, "remove everything"; each relief focus
with "remove"), the region picker (the configured region, the server's named regions, a box of my own; typing a box
switches to "a box of my own"), the content (the map, every layer; or detailed relief for a named region), the
deepest zoom, "check the size" (a dry run whose layer sizes are listed) and "download", which only accepts the query
just checked and follows the job. Master's `setup/SetupPage` is ported as `setup/Wizard`: the page without the top
bar, the step list with numbers, ticks and "optional", the note and "Leave the setup without saving", the card with
"Step N of 7", the area cards with their sizes and free disk space, "Where should the map open?", the background
data, agents and Calibre steps, Back / "Skip the rest, use the defaults" / Continue / Finish, and the summary of
what will download; finishing writes only the changed settings plus `setup.completed`, then starts the downloads
(`Download.Area` fetches the chosen box). Credits shows "The base map shown now" from the credits of the map last
drawn (the Explore map's sources), or "No base map is drawn."

Side-by-side (live master, read-only, non-GET aborted; next = the `s2_20261228_test` candidate with this branch's
page swapped in), screenshots in `.claude/notes/web-port/setup/` (`master-stepN*-before.png` against
`next-stepN*-ported.png`, all seven steps at 1440×900 and 390×844, no step that writes completed), in
`.claude/notes/web-port/map-regions/` (the fold open, then a typed box and "check the size", whose POST was aborted on
both sides) and in `.claude/notes/web-port/credits/` (opened directly, and after the map was drawn). They match; the
remaining differences are data (the copy has no downloaded map region and draws only online tiles) and the
"Use the map's view now" button, which next shows only when the page knows a map view. Typing a box: 3–4 ms on both
sides.

## 18. Web port: foundation and Explore (branch `web-foundation`, 2026-12-29)

The owner's decision of 2026-12-28 (port master's page area by area; done means a side-by-side with the live app).
Chunk 1 ports, from master: the themes and every colour token of `style.css` (light, dark, the system's), the
controls (`.btn` and variants, `.field`, `.toolbar`), the icon set (`Icon`), the status badge (`StatusBadge`), the
period ramp (`Fmt.color` → `PeriodRamp`), the timeline's curve and colouring (`TimelineView`, `TimelineCurve` →
`Timeline`, `Curve`), the filters panel (`FilterBar`, `FilterChips`, `ChipInput` → `FiltersPanel`, `ChipField`,
`Filter.Active`), the period presets moved to the timeline (`Zoom to period`), and the top bar (`TopBar`).

Behaviours ported: theme cycle system → light → dark with master's icons, kept on the server; the dark palette
when the system asks for it and nothing is chosen; the period ramp on both timeline strips; the overview's dimmed
outside, handles dragged and the selection panned, a click outside centring the span; round-year marks; the hover's
ramp-coloured dot and its bucket's count; Show all time, Fold/Show timeline; filters Words (shared with the top
search), Place (gazetteer, Backspace removes the last), Period (typed years, BCE/CE, no year 0, refused out of
order), Topic, More filters (Authors, Status with its mark, Tags, Published between) opening by itself when one is
set; the active filters as chips (Period, Words, Title, Published, every chip) each removable, Clear all; folding to
a rail that counts them; the panel beside Library's Sources and Articles, with top and foot slots for Library.

Side-by-side (live master at :8000, read-only, non-GET aborted; next = the `s2_20261228_test` candidate at :18800
with this branch's page and stylesheet swapped in by the browser, its base map read from the live app by GET),
screenshots in `.claude/notes/web-port/explore/chunk1/` (`master*.png` / `next*.png`):

| screen / interaction | 1440×900 | 390×844 | result |
|---|---|---|---|
| Explore at start (top bar, filters panel, timeline) | yes | yes | pass: layout, palette, controls, timeline colouring match; map and results differ (chunk 2) |
| dark theme (system dark, nothing chosen) | yes | — | pass |
| More filters opened | yes | — | pass, except Published between: two year fields, not master's slider (its bounds were constants in master's code; a config key comes with chunk 2) |
| timeline hover | yes | — | pass: dot and count shown within the move (305 ms includes Playwright's 300 ms wait) |

Not yet (chunk 2, in progress): the map (base map choice and switching, master's glyph markers, clusters, hover
cards, legend, layers panel "Layers · n of 6"), the results panel (On the map / Everywhere, sort, title filter,
tabs with counts), the timeline's speed select and actions menu, saved views, `/api/config`'s `mapLanguage`,
`baseMapSource`, `agentsEnabled`, `plugins` (G10), the Library filters drawer on a phone.

Verification: `web/testOnly *` 60 suites, 389 tests, 0 failed (new: `CurveLawSuite` 8, `FiltersPanelSuite` 8,
`PeriodRampSuite` 5); `web-kernel/testOnly *` 12 suites, 0 failed; browser suite 57 tests, 46 passed, 11 skipped
(servers not given), 0 failed; format check and `ImportConventions --check` passed. `architecture/testOnly *` runs
out of the 4 GB heap on this machine; the pre-push queue runs it at 6 GB.

### 18.1 Chunk 2: the Explore map, results, saved views and phone drawers (2026-12-29)

Ported from master: the markers' and bubbles' colours (`MapView.colorFor`, `rampEnds`, `Certainty` → `MarkerPalette`,
`Certainty`; a spanning bubble's 135° gradient drawn as eight bands), the findings asked everywhere until a period is
chosen (`App.load`), the legend and its key (`MapView.addLegend`, `MapKey`), the layers panel with Boundaries and My
notes as layers and "States shown" (`ViewportToggle`, `MapLayer`), the base-map options popup (`BaseMaps.panel`), the
zoom buttons and the "⋯" map actions, the results head (`ResultsPanel`: On the map / Everywhere, Sort by, filter by
title, tab counts), saved views (`marks/SavedViews`), the playback speed (`TimelinePlayback.Speeds`), the phone
filters drawer on Library and every filter shown at once in the phone drawers. Fixed: "Style is not done loading"
on switching base maps (a Var read inside the transaction that set it) and the animated camera move that threw in
MapLibre (an own `duration: undefined`). Screenshots in `.claude/notes/web-port/explore/<item>/`:

| screen / interaction | 1440×900 | 390×844 | result |
|---|---|---|---|
| marker and bubble colours (`colours/`) | yes | yes | pass: mostly the ramp's oldest purple, as master; bubbles spanning the ramp show its gradient |
| legend, key opened (`legend/`) | yes | yes | pass: ramp with the span's years, certainty pips, key groups; folds to "legend" on a phone |
| layers panel, layers on with their options (`layers-panel/`) | yes | yes | pass; master's custom icon selects are native selects named "site type: all" and so on |
| base-map options popup (`layers-panel/*options*`) | yes | — | pass: same options, reasons and placement |
| zoom + / − and ⋯ (`zoom/`) | yes | yes | pass: placed right of the filters panel, zoom moves the map, ⋯ opens the actions at the centre |
| base map switched eight times (`basemap-switch/`) | yes | — | pass: no "Style is not done loading", markers redrawn |
| results head, title typed (`results/`) | yes | — | pass; typing echoes at once, the list follows after the search debounce |
| saved views, naming (`saved-views/`) | yes | — | pass (saving itself not exercised: the proxy refuses writes) |
| phone filters drawer, Explore and Library (`phone-filters/`) | — | yes | pass |
| timeline speed select (`timeline-speed/`) | yes | — | pass; the "⋯" timeline menu waits for the shared `ContextMenu` |

Still open: the timeline's "⋯" actions menu (lock, start the timeline at this span, add to my periods) needs
`widgets/ContextMenu` from `web-port-library` on this branch's base; the map's credits box (master's `map-foot`:
folded credits with the terrain notice; next still shows MapLibre's own attribution); the results rows (master's
compact DOI, title, year · status rows with bookmark and open icons); events and pictures not narrowed by the title
filter in next's queries (master's "Events 2" for "bronze"); a finding of unstated certainty drawn with a dashed
outline.

## 18. Web port: foundation and Explore (branch `web-foundation`, 2026-12-29)

The owner's decision of 2026-12-28 (port master's page area by area; done means a side-by-side with the live app).
Chunk 1 ports, from master: the themes and every colour token of `style.css` (light, dark, the system's), the
controls (`.btn` and variants, `.field`, `.toolbar`), the icon set (`Icon`), the status badge (`StatusBadge`), the
period ramp (`Fmt.color` → `PeriodRamp`), the timeline's curve and colouring (`TimelineView`, `TimelineCurve` →
`Timeline`, `Curve`), the filters panel (`FilterBar`, `FilterChips`, `ChipInput` → `FiltersPanel`, `ChipField`,
`Filter.Active`), the period presets moved to the timeline (`Zoom to period`), and the top bar (`TopBar`).

Behaviours ported: theme cycle system → light → dark with master's icons, kept on the server; the dark palette
when the system asks for it and nothing is chosen; the period ramp on both timeline strips; the overview's dimmed
outside, handles dragged and the selection panned, a click outside centring the span; round-year marks; the hover's
ramp-coloured dot and its bucket's count; Show all time, Fold/Show timeline; filters Words (shared with the top
search), Place (gazetteer, Backspace removes the last), Period (typed years, BCE/CE, no year 0, refused out of
order), Topic, More filters (Authors, Status with its mark, Tags, Published between) opening by itself when one is
set; the active filters as chips (Period, Words, Title, Published, every chip) each removable, Clear all; folding to
a rail that counts them; the panel beside Library's Sources and Articles, with top and foot slots for Library.

Side-by-side (live master at :8000, read-only, non-GET aborted; next = the `s2_20261228_test` candidate at :18800
with this branch's page and stylesheet swapped in by the browser, its base map read from the live app by GET),
screenshots in `.claude/notes/web-port/explore/chunk1/` (`master*.png` / `next*.png`):

| screen / interaction | 1440×900 | 390×844 | result |
|---|---|---|---|
| Explore at start (top bar, filters panel, timeline) | yes | yes | pass: layout, palette, controls, timeline colouring match; map and results differ (chunk 2) |
| dark theme (system dark, nothing chosen) | yes | — | pass |
| More filters opened | yes | — | pass, except Published between: two year fields, not master's slider (its bounds were constants in master's code; a config key comes with chunk 2) |
| timeline hover | yes | — | pass: dot and count shown within the move (305 ms includes Playwright's 300 ms wait) |

Not yet (chunk 2, in progress): the map (base map choice and switching, master's glyph markers, clusters, hover
cards, legend, layers panel "Layers · n of 6"), the results panel (On the map / Everywhere, sort, title filter,
tabs with counts), the timeline's speed select and actions menu, saved views, `/api/config`'s `mapLanguage`,
`baseMapSource`, `agentsEnabled`, `plugins` (G10), the Library filters drawer on a phone.

Verification: `web/testOnly *` 60 suites, 389 tests, 0 failed (new: `CurveLawSuite` 8, `FiltersPanelSuite` 8,
`PeriodRampSuite` 5); `web-kernel/testOnly *` 12 suites, 0 failed; browser suite 57 tests, 46 passed, 11 skipped
(servers not given), 0 failed; format check and `ImportConventions --check` passed. `architecture/testOnly *` runs
out of the 4 GB heap on this machine; the pre-push queue runs it at 6 GB.
## Web port: Library (branch `web-port-library`, 2026-12-28)

This follows the owner's decision of 2026-12-28 to port master's web UI area by area (`.claude/notes/brief-web-port.md`).
Master's Library is `modules/web/.../library/*`, `LibrarySection`, `SourceEditor`, `UploadView`, `MergeView`, the
`marks/*` that My library uses, and the Library rules of master's `style.css`. Next's version was rebuilt from master's
views and logic, using next's wire operations. The shared files (shell, filter panel, tokens, themes, icons) belong to
the foundation lane and are not changed here. The Library rules sit in one block of `style.css` and use only next's
existing tokens.

Side by side: master is the live app (GET only, every other method aborted). Next is this branch's page, served in front
of the rehearsal candidate on `s2_20261228_test` through a page-asset proxy. Both run at 1440×900 and 390×844, and the
screenshots are in `.claude/notes/web-port/library/{before,after}/` (git-excluded).

| master behaviour | state | comparison |
|---|---|---|
| Tabs "Sources · n" / "Articles · n" in the list head, counted under the filters | ported | pass (1,464 / 1,855 both) |
| "Add sources ▾" menu: Upload a file, Add by DOI, Merge another collection, the Calibre hint; closes on outside click and Escape | ported | pass |
| Add-sources page: back link, title, three tabs, the form, the Calibre hint | frame ported | pass for the frame; the forms differ (rows below) |
| Toolbar: range "1–50 of 1,464", Sort (Relevance, Newest publication, Oldest publication, Title, Period start), "‹ Previous" / "Next ›"; articles say "By kind, then title" | ported | pass; 50 rows a page (`--library-page`) |
| Table: title link with unread dot, the first three authors then "et al.", Year, status badge, Period; articles show regions, Kind, Period | ported | pass |
| Row: click or Enter chooses it; ↑/↓ (and next's Home/End) move the choice and focus; Enter on a title opens its page; context menu on right click and on the ContextMenu key | ported | pass (keyboard checked in the jsdom suites) |
| My library shelves with counts (Everything = all sources and articles, Bookmarks, My notes, Not read yet = unread sources and articles, Recently opened) | ported | pass (3,319 / 0 / 0 / 3,319 / 3 both) |
| Shelf lists: kind, title link with unread dot, line, when; Remove for a bookmark, Change and Delete for a note; "1–50 of 1,464 not read yet" with a pager; master's empty-shelf texts | ported | pass; "when" says "n days ago" like master (`web/time/Ago`) |
| My library on top of the shared filter panel; "Show these on the map" and saved views under it (the panel's top and foot slots) | ported | pass |
| Reading pane, empty: "Choose a source/an article to read it here." and the key hint | ported | pass |
| Reading pane, actions: Bookmark, Add note, Mark as read, ⋯ menu with icons; ← Back to list (narrow); Show on the map, Open in a new tab, Pin as window | ported | pass; Graph and Edit source show only in the pinned window (master's source window had them); the pane shows the row's head at once while the source loads |
| Reading head: kind · venue · year, title in reading type, authors, status, period, regions, summary, "Created by …" | ported | pass, the creation date included (`web/time/DateText`) |
| Hover card over a row | master shows none | pass: rows stop the shared hover card |
| Item menu (master `ItemMenu`): a floating menu at the pointer or under the ⋯ button, Open, Pin as window, Open in a new tab, Copy citekey/slug/link/Markdown, Bookmark/Remove bookmark, Mark as read/unread, Add note, Show on the map; Escape and outside click close it and focus goes back | ported (shared `widgets/ContextMenu`) | pass (`menu/`) |
| Source: first findings with period and region, "All n findings", your notes, "Read the full text", "What it cites (n)", "Who answers it (n)", "Cited in n articles" | ported | pass |
| Article: your notes, the first prose paragraph as plain text, "Read the article", "Sources cited (n)" | ported | pass |
| Phone: list or pane alone, Add-sources menu inside the screen | ported | pass; the "Filters" button that opens My library and the filters in a drawer is the foundation lane's (its chunk 2) |
| Show on the map fits the map to the source's findings and opens it in Explore's results | ported | pass (`map2/`): the map fits the findings and Explore's results open the item's card (`UiState.presenting`); next lands about one zoom level deeper |
| Explore's result card and rows carry master's item actions (Bookmark, Mark as read, Add note on the card; the bookmark toggle and context menu on source and article rows) | ported (`MyLibrary` in `Sidebar`) | pass (`explore/`) |
| Filter panel beside the lists | foundation lane (`FiltersPanel`) | pass |
| Upload form: acquisition item to fulfil (picked by its id, fills what is not typed, linked so its OCR job ticks it off), drop zone with name and size, citekey suggested from the file name, title, authors, year, DOI, OCR quality, store a duplicate; "Uploaded — OCR job … Follow it in background jobs." | ported | pass; authors are one field separated by ";" until a shared chip input exists; no upload progress bar (the shared request has no progress) |
| DOI form: intro, "DOI or arXiv id", "Add"/"Adding…", "Added:"/"Already in the library:" with the source link and whether a legal copy was found | ported | pass; the client no longer refuses what it thinks is not a DOI (the server judges, rule 2) |
| Merge (master `MergeView`): bundle upload, "from … into … · plan … · as of …", download/upload decisions, plan again; "n of m to decide" with the match counts; problems and unusable decisions; issue list grouped (to decide, decided, conditional, defaults, information) with a filter, information and matched sources; the review with here/bundle sides, why, the field table with its result column, the diff3 article view with the merged-text editor ("use this text" blocked while markers remain), span bars; decisions as radios, rename with an argument, suggested, take back; each decision kept in the server's session before planning again; apply after a confirmation, followed while running, with master's report | ported (`MergeView`) | pass for the empty screen (`merge/library_merge-*`); the plan screens were checked on next with a fixture plan served by the browser (`merge/plan-*`, `merge/place-*`) because master's live install is read-only; next keeps its "bundle on the server" digest box; the bundle stays in the address (`bundle=`, `UiState.merging`) so a reload reopens the review; the place mini map draws both geometries in the merge colours, fitted to them (`MergeMap` over the Explore page's `BaseStyle`) |
| Source and article windows (master `WindowManager`): the server's page fragment, titled by its heading; Graph and Edit above a source; author/topic/tag chips refine the filter; `/source/…` and `/article/…` links open windows, a link to the same page with a query (`?full=true`) reloads it in place; in-page anchors scroll | ported (`PageWindow`) | pass (`window/`); the article window's review/extend/enrich buttons belong to the research lane's article actions |
| Source editor (master `SourceEditor`): "Editing … — only what you change is sent", title, authors, year and status side by side, venue, DOI, topics, regions, tags, the period typed in BCE/CE with its echo ("= 1300 BCE"), summary; one patch with only the changes and the loaded version as its guard; "Nothing changed.", "Saved.", errors beside their field; a conflict says so and reloads the current version; save/saving…, revert; the window titled "Edit · title"; saving refreshes the open source window and pane | ported | pass (`editor/`); authors, topics, regions and tags are the shared chip input with the server's suggestions (the upload form's authors too); next keeps the notes field master's form lacked; the client no longer judges DOIs, year ranges or period order (the server does, rule 2) |

Tests: on the foundation head `d51a22e5bc`, `web/testOnly *` passes 410 tests in 62 suites. They include the new
`LibraryTableLawSuite` (authors, labels, range lines, a property for digit grouping, sort round trip, shelf rows, the ways
to add sources) and `AddFormsLawSuite` (item parsing in both shapes, the item's own DOI, a property for suggested
citekeys, fill-only-untyped, DOI and author input, file sizes), plus the article-opening properties in
`ReadingPaneLawSuite`. No frozen answer was re-recorded.

Timing on the copy at 1440×900, from a row click to the reading pane showing that item's title: master 25–60 ms. Next
took 313 ms on its first click, then 32–102 ms, before the row's head was shown at once; now 22 ms on the first click
and 26–52 ms after. Moving the choice with ↓ takes 4–19 ms on next and 6–25 ms on master.

With the windows (`PageWindowLawSuite`), the menu (`ContextMenuLawSuite`), the map fit (`FindingsViewLawSuite`) and the
relative times (`AgoLawSuite`, `DateTextLawSuite`), the editor's patch (`SourceEditorLawSuite`) and the merge review's
rules (`MergeViewLawSuite`, which replaces `MergeFormLawSuite`) and the mini map's geometry (`MergeMapLawSuite`),
`web/testOnly *` passes 490 tests in 76 suites, and `npm run test:browser` passes 46 (11 skipped without a database).
