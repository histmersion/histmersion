# M10 acceptance ledger (started 2026-12-20)

The M10 row of [the roadmap](../roadmap.md), split by [plan.md](plan.md). Audit base: `origin/next` at `ef8e38772c`;
master read at `da330851a5`. No master scenario was run, no answer captured and no budget measured by the planning
change: every row below is `notYet` unless it names its evidence. "Met" needs the named evidence on the landed head
and required CI; browser-only evidence waits for S2 (owner Q1).

## 1. Slice state

| slice | scope | state | evidence required before met |
|---|---|---|---|
| **S0** | capture of master's page | notYet | restored copy named and counted; master's suite pass list; every scenario's requests and accessibility snapshots frozen and hashed in §2; screenshots for the docs; master's budget figures (full speed, CPU ×3) |
| **S1** | windows and the hash state | built on `m10-s1` (§5); browser replay notYet (S2) | `Hashed` and window-model laws; jsdom suites of the view; the task bar outside the timeline; the hash reopens the windows; S0's window scenarios replayed (after S2) |
| **S2** | browser harness and budgets | notYet; waits on Q1 | the replay runner and budgets on next; CI job beside the merge base |
| **S3** | map and base maps | notYet | facade without casts; styles, tone, labels, regions, shapes, motion; scenarios and frame budgets |
| **S4** | point layers and legend | notYet | canvas layers with DOM proxies, tiles, undated hidden in period views (law), legend, media, graph; hover budget |
| **S5** | filters, timeline, results | notYet | `Filter` laws, paging laws, year bijection, timeline gestures; typing budget |
| **S6** | Library and My library | notYet | every section and window; personal writes on a `*_test` copy; DOI after M4 A2 |
| **S7** | Settings and Setup | notYet | every setting's control, draft/save/restart; wizard jobs; scratch settings file only |
| **S8** | research goals and lists | notYet | goals tree and page, backlog/acquire lists; schedules after M9 S11 |
| **S9** | activity and item pages | notYet | polled lists, job page, place/event/job pages; runs/managers after M9 S7/S11; counters after M9 S2, seen after M2 |
| **S10** | research overview, state, decisions, models | notYet; waits on M9 S6–S12 | each view against its M9 operations |
| **S11** | phone and tablet layouts | notYet | layouts and gestures at 390 and 820 px widths |
| **S12** | closure and equivalence | notYet | every row of §3 met; every S0 scenario replayed; budgets at live density; docs screenshots |

## 2. Oracle (S0)

Nothing captured yet. S0 fills this section with: the dump's name and restored counts; the suite's pass list per
file; one line per scenario (`oracle/web/<area>/<scenario>.txt`, its SHA-256, its slice).

## 3. Inventory ledger (every line of `inventory/web.md`)

### 3.1 Routes

| row | slice | state |
|---|---|---|
| `/explore` — the map × timeline | S3, S5 | notYet (route exists, placeholder page) |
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
| map: MapLibre over vendored and online styles, tone, labels, regions, shapes, footprints, hover cards | S3 | notYet |
| point layers on a canvas with DOM proxies, clusters, spiderfy, tiles, undated hidden in period views | S4 | notYet |
| layer toggles and filters, legend, map preferences persisted | S4 (S3 for preferences) | notYet |
| timeline: histogram, drag/wheel/± zoom, named period, play, fold, year conversion (bug #153) | S5 | notYet |
| reduced motion, map motion settings | S3 | notYet |
| media popup, lightbox, IIIF figures | S4 | notYet |
| graph panel | S4 | notYet |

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

None measured. S0 records master's figures; S2 and S12 compare next with them on the same machine, at live density,
every layer on, on a restored `*_test` copy (plan §4).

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

## 6. Owner questions

Q1 (Playwright in next and a CI job), Q2 (the map facade in E-NULL's list), Q3 (the S0 restored copy's name): plan §6.
