# M10 plan: Web UI (written 2026-12-20)

The M10 row of [the roadmap](../roadmap.md): Explore (map, timeline, layers, filters, results), Library, Research,
Activity, Settings, Setup, windows, item pages, phone and tablet layouts. Acceptance is every line of
[the web inventory](../inventory/web.md), browser tests and budgets at live density, and screenshots for the docs.
M10 runs beside M9 so that the rewrite can close before the new year: a slice whose operations M9 has not landed
builds what it can, names the missing operation and its M9 slice, and stays `notYet` for that part.
[acceptance.md](acceptance.md) is the ledger; this plan establishes no web equivalence.

## 1. Sources and boundaries

Audit base: `origin/next` at `ef8e38772c`. Master read through `git show master:<path>` at `da330851a5` (the
specification; its Scala is read, never copied). Master's page is `modules/web` (288 Scala files: 164 at the root,
`map/` 54, `library/` 20, `marks/` 16, `settings/` 17, `setup/` 5, `ui/` 12) with its browser suite in
`modules/web/test/*.mjs` (Playwright 1.64.1 on `node --test`; budgets in `perf.test.mjs` and `budgets-*.mjs`; docs
screenshots in `docs-screenshots.mjs`).

Next already has the shell ([design/web.md](../design/web.md) §6): `web-kernel`'s one `Request` with `Loaded` states
and newest-wins, `Entitlements`/`Allowed[P]`, `route.Addressed`/`Router` over the History API, `markup.HtmlSink`,
`markup.Classes` over the generated `api.kernel.style.Class`/`Token` (E-STYLESHEET, E-CLASSTEXT), the build id and
reload prompt, the session cookie with the CSRF header and the key gate; `web.shell.Route` with every section; the
vendored MapLibre GL and contour plug-in under the server's `/web/vendor/`; the server pages `/source` and
`/article`. The page depends on every `*-wire` JS row, `web-kernel` and `boundary-dom` and nothing else
([design/modules.md](../design/modules.md)); every call is a generated client call of an operation (E-RAWREQ).

What binds every slice:

- **Styling lives in CSS** (AGENTS.md): states are classes, values from data cross as custom properties written
  through `boundary-dom` (`writeProperty`), colours are tokens; every control is `.btn`/`.field`/`.btn-group`/
  `.toolbar`. New rules go into `modules/web-kernel/src/main/css/style.css` with master's look and next's token names;
  a class no main code names, or one the code names and the sheet lacks, fails the build.
- **No primitives in the model of the page**: a hash entry, a window position or a width is a newtype or an enum;
  raw strings only at the `boundary-dom` edge and in `Addressed`/`Hashed` instances.
- **Entitlements**: a control that calls an operation with permission `P` takes `Allowed[P]`; a reader never sees a
  write control (G72).
- **No master-only shortcuts**: no `localStorage` key (G106), no `js.Dynamic` outside the map facade, no cast
  anywhere (E-CAST has no exception), no `innerHTML` but `HtmlSink`.
- **Laws beside replays** (brief): every building block gets law/property tests that outlive the oracle (hash
  round-trips, idempotent open/close, total window order, filter normalisation, paging composition, year-conversion
  round-trips); a master replay is never a piece's only proof.

## 2. Slices

Each slice is one PR into `next` (a short stack where it is large), carrying its inventory rows, its scenarios of the
S0 capture, its laws and its §6 differences. "Needs" names the operations a slice calls: **on next** means the
operation is in a wire catalogue at the audit base; otherwise the milestone slice that brings it.

| slice | builds (inventory rows) | needs | can start |
|---|---|---|---|
| **S0 — Capture master's page** | the oracle: master's browser suite and a capture script run in `.claude/worktrees/master-build` against a restored `*_test` copy on 55473; per scenario the requests the page made (operation, query, body), the accessibility snapshot after each step and a screenshot; master's budget figures at live density on this Mac (full speed and CPU ×3); frozen under `modules/server/src/test/resources/oracle/web/` (§3) | master-build's own `npm ci` and Playwright browsers (master's declared tooling, nothing added to next); a master server on the JVM (no native build) | **now** |
| **S1 — Windows and the hash state** | `route.Hashed` (one hash function per type, beside `Addressed`); the page's `UiState` hash with `open`; `WindowKey` with its wire form; the window manager (open, focus, close, minimise to the task bar, restore, move, resize, z-order) as a pure model with a Laminar view; the task bar outside the timeline's space (bug #96); restored from the hash; About as the first window (Windows rows; Routes: the hash row) | on next: `InstanceOperations` (Version, Health, Session); `StorageOperations.Read`, `AboutOperations` for About's figures | **now** |
| **S2 — Browser harness and budgets on next** | the node/Playwright suite that drives next's page: S0's scenarios replayed, the 100 ms budgets, the docs screenshots; a server started on port 0 against a `*_test` copy; the CI job that runs it beside the merge base | **owner**: Playwright as a dev dependency of next (Q1) and a CI job (`.github/` is not a lane's to change); S0's frozen scenarios | after Q1 |
| **S3 — Map and base maps** | the MapLibre facade (`@JSGlobal`, typed options, no cast), `readable`/`physical` vendored styles and the online OSM styles, map tone, labels with placement, regions, shapes and footprints, hover cards; `MotionPref` and map motion settings; map preferences in the hash state (Explore: map row, motion row) | on next: `BasemapOperations` (Status, Tile), `MapTilesOperations.Tile`, `PlacesOperations` (Geo, Footprints, Show), `InstanceOperations.Config` (`MapStart`, `MapTiles`); S1's `Hashed` for preferences; **owner**: the facade's E-NULL place (Q2) | **now** (facade first; Q2 before the first `null` at the JS edge) |
| **S4 — Point layers and the legend** | canvas point layers with accessible DOM proxies (ADR 0025): findings, sites, events, pictures, clusters and bubbles with spiderfy, tiled points, undated sites hidden in period views; layer toggles and per-layer filters, `MapKey`; media popup, lightbox and IIIF figures; the graph panel (Explore: point-layer, layer-toggle, media, graph rows) | S3; on next: `SearchOperations` (Spots, Feed), `EventsOperations.Geo`, `PictureOperations` (Geo, Facets, Thumbnail, File), `IiifOperations`, `LibraryOperations.ShowGraph` | after S3 |
| **S5 — Filters, timeline and results** | the filter bar (free text, chips with autocomplete, period presets, the viewport toggle) as one `Filter` the search, geo-when and histogram share; results list with paging, grouping (`AggregateBy`), detail, resizable width; sidebar tabs Sources, Articles, Events, Places, Pictures; the timeline (histogram, drag zoom, wheel/± zoom, named periods, play, fold, astronomical ↔ historical years, bug #153) (Explore: sidebar, filter, results, timeline rows) | S1; on next: `SearchOperations` (Sources, Labels, Timeline, Quick), `ArticleOperations.ListArticles`, `EventsOperations.Events`, `PlacesOperations.Search`, `PictureOperations.List`, `PeriodsOperations.Search`; S3 for the viewport and play on the map (joined at the end) | after S1 |
| **S6 — Library and My library** | Sources table (sort, keys, shelves, reading pane, citation counts), Articles list, Upload, DOI form, Merge (plan, sessions, resolutions); bookmarks, notes with drafts, read marks, saved views, item menus; the `source`, `article`, `graph`, `edit`, `upload`, `merge` windows (Library row, My-library row) | S1; on next: `LibraryOperations`, `SearchOperations.Sources`, `ArticleOperations`, `IngestOperations.Upload`, `MergeOperations`, `PersonalOperations`; M4 A2 (ingest by identifier) for the DOI form; M2's `POST /api/ui/seen/{board}` for the seen marks | after S1 |
| **S7 — Settings and Setup** | every setting in its section with typed controls, draft and save, restart notice; plugins, keys (secret references), Calibre, backups, people (one person, #168), credits, About; the setup wizard with its download jobs (Settings rows, `/settings`, `/setup` routes) | S1 (About window); on next: `SettingsOperations` (Read, Save, Reload, RestartServer), `PluginsOperations.List`, `CollectionsOperations`, `BackupOperations`, `CreditOperations`, `StorageOperations`, `BasemapOperations.Fetch`, `GazetteerOperations` (Fetch, Init), `PeriodsOperations` (Seed, Fetch), `JobsOperations.Show`; M4 for plugin enable/disable and secret-reference writes if not in `SettingsOperations.Save` (to confirm in the slice) | after S1 |
| **S8 — Research: goals and lists** | Goals (tree, goal page `/research/goals/{slug}` with links and schedules), Backlog and Acquire lists with item links; the `goals`, `goal:{slug}`, `tasks`, `acquire`, `log` windows (Research row, part; goal route) | S1; on next: `GoalOperations`, `QueueOperations`, `AcquisitionOperations`/worklist reads; M9 S11 for goal schedules | after S1 |
| **S9 — Activity and item pages** | Activity tabs with polled lists (Everything, Jobs, JobList, Worklog, Problems now; Running, Agents, Yours, Runs with runs), job page; counters and seen marks; item pages `/place/{id}`, `/event/{id}`, `/job/{id}` now, `/run/{id}`, `/manager/{id}` with their operations (Activity row, counters row, item-pages route) | S1; on next: `JobsOperations.Show`, `LogOperations` (Events, AroundProblem), `PlacesOperations.Show`, `EventsOperations.Show`; M9 S2 for the jobs list and UI counters, M2 for seen, M9 S7 for runs, M9 S11 for managers | after S1 |
| **S10 — Research: overview, state, decisions, models** | Overview (pipelines, managers), State (who acts next), Decisions (approvals, digest), Models (chains, allowances, quotas); `runs`, `run:{id}`, `models`, `approvals`, `managers`, `manager:{id}` windows (Research row, rest) | S1; M9 S6 (models, allowances, quotas), S7 (runs), S8 (approvals, digest), S11 (managers), S12 (state, why) | after those M9 slices |
| **S11 — Phone and tablet layouts** | `PageWidth`, the mobile chrome and the sheet over Explore, Library and Research; touch gestures master's suite covers (cross-cutting: phone/tablet row) | S3, S5 (the panels it lays out) | after S5 |
| **S12 — Cross-cutting closure and equivalence** | the server-unreachable state on every view, typed failures, theme light/dark from tokens only, sanitised Markdown and CSP checked on every page, the `/source` page's search-term marking script, `/article/index`; every S0 scenario replayed; budgets at live density; docs screenshots regenerated; inventory audit (cross-cutting and server-page rows) | every slice; S2 | last |

### 2.1 Order for three lanes

At most three M10 lanes run at once (the machine's four-lane limit counts M9's).

1. **Wave 1 (now):** **S1** (windows and hash: every later view opens into it), **S0** (the oracle: independent of
   next's code, in master-build), **S3** (the map: the longest pole and independent of S1 until the preferences join
   its hash, a rebase at the end).
2. **Wave 2 (as S1 lands):** S5 (filters, timeline, results) in S1's lane; S6 (Library) in S0's lane once the capture
   is frozen; S4 (point layers) follows S3 in its lane.
3. **Wave 3:** S7 (Settings and Setup), S8 (goals and lists), S9 (Activity and item pages, the parts on next).
   S2 starts the moment the owner answers Q1, in whichever lane is free, and from then every slice replays its
   scenarios through it.
4. **Wave 4 (after M9 S6–S12):** S10 and the M9-dependent parts of S8 and S9; S11; S12 closes.

The first three to start: **S1, S0, S3**.

## 3. S0: the oracle

- **Database:** restore the newest backup once onto 55473 as `histmersion_m10_master_test` (the `*_test` guard of the
  test DB refuses any other name); never the live database, never the live app. Record the dump's name and the
  restored counts (sources, findings, places, events, pictures, jobs, articles) as the density the budgets are judged
  at.
- **Server:** master-build's server on the JVM (`sbt server/run` with `HISTMERSION_DB_URL` naming that copy, a scratch
  `HISTMERSION_CONFIG`, a free port, `HISTMERSION_RUNTIME=false`, the base-map fixture of master's `test/fixtures`).
  No native image is built.
- **Scenarios:** master's `browser.test.mjs`, `marks.test.mjs` and `perf.test.mjs` run as they are (their pass list is
  the first evidence), plus one capture script in `scripts/dev/m10/` that walks every route, every window key, every
  sidebar tab, every Library/Research/Activity/Settings section and Setup, and records per step: the operations the
  page called (method, path, query, body, status), the accessibility snapshot (`ariaSnapshot`) of the view, and a
  screenshot (phone 390×844, tablet 820×1180, desktop 1440×900). Requests and snapshots are the frozen answers;
  screenshots are review evidence and the docs' source, not a pixel gate (fonts and GPU differ).
- **Budgets:** master's `budgets:local` at full speed and CPU ×3 on the restored copy, every layer on; the figures are
  the bar next must meet or beat on the same machine (migration §4.7).
- **Freezing:** answers are written once, hashed in acceptance §2, never re-recorded; a real difference is a
  migration §6 row.

## 4. Budgets and the owner's standing rules

- **≤100 ms** from a hover or a keystroke to the panel it changes (hover card, filter preview, results, histogram,
  layer counts), measured as master measures it (`answeredWithin`: the event's own work and the visible change), at
  live density, every layer on, on the restored `*_test` copy. A tiny fixture or a warm cache is not evidence.
- **Time views show dated places only:** in a period view the map shows a place only through a dated finding or a
  dated record; undated sites and events are hidden there (master's `sitesUndated`/`eventsUndated` toggles exist only
  outside period views). A law: for every period filter, every drawn point carries a date inside it.
- Long lists are virtualised (#102); the map's points are tiled and drawn on a canvas.
- Memory and frame budgets as master's `perf.test.mjs` (soak without a leak, frame drops), compared with S0's figures.

## 5. Laws carried by every slice

- Hash: `Hashed.read(Hashed.write(s)) == s` for every state; an unknown or malformed entry is dropped, never guessed;
  writing is deterministic (field order fixed, a list keeps its order, duplicates removed once).
- Windows: opening an open window focuses it (idempotent); closing is the inverse of opening on the open set; the
  order is total (a window has one rank); minimise then restore is the identity on the open list; every move or
  resize keeps the frame inside the work area and above the minimum size.
- Filters: the shared `Filter` the page sends equals the one the server normalises (M3's normalisation laws, on the
  page's side); presets and chips commute with the hash round-trip.
- Paging: concatenated pages equal the unpaged list in the server's total order; newest-wins drops every stale answer.
- Years: astronomical ↔ historical conversion is a bijection (no year 0 in historical, bug #153).

## 6. Owner questions

- **Q1 (JS tooling):** S2 needs a browser driver in next. Master uses Playwright 1.64.1 under `node --test`; next's
  `package.json` has only jsdom. Proposal: add `playwright` (exact pin) to the root `package.json` dev dependencies,
  browsers installed by `npx playwright install chromium` in CI and locally, and a `web-browser` CI job beside the
  merge base's server as master's `budgets` job does. Until then S1–S9 prove their pieces on jsdom and the replays
  wait.
- **Q2 (rule change):** design/web.md and enforcement.md say the map facade joins E-NULL's list of parts allowed a
  `null` at the edge "when it exists". The facade lives in `web-kernel` (package `web.kernel.map`): admitting that
  package is an enforcement-only PR the owner decides. E-CAST stays without exception (the facade is written
  cast-free with typed `js.native` traits).
- **Q3 (S0 database):** restoring the newest backup as `histmersion_m10_master_test` on 55473 for the capture and the
  budgets (the shared `histmersion_test` stays for suites).

## 7. Risks

- The map and its canvas layers (S3, S4) are the largest part of master (54 files in `map/` and ~40 at the root) and
  carry the strictest budgets; they hold the critical path.
- Without Q1 no replay or budget runs on next; jsdom proves structure, not latency.
- M9's late slices (S6–S12) gate S10 and parts of S8/S9; those rows stay `notYet` until then.
