# M10: the features next's page still lacks (written 2026-12-23)

The review of next's web UI against master (`.claude/notes/review-web-next.md` §1.9) counted 34 missing features
and 12 partial ones. This file turns that checklist into slice-sized items and names the M10 slice ([plan.md](plan.md)
§2) each belongs to, with the M9 (or M2) slice whose operation it waits for. The `web-fixes` lane fixed the review's
bugs and three of the items below (marked **done**); it built no other feature.

An item is one PR-sized piece: its view, its hash entries (if any), its laws or jsdom suite, and its row in
[acceptance.md](acceptance.md). "Needs" is empty where every operation is already on next.

## Missing (34)

| # | item | slice | needs | note |
|---|---|---|---|---|
| 1 | Research › Overview: pipelines and managers, the Research tab's entry page | S10 | M9 S7 (runs), S11 (managers) | **done** (`m10-s10`, `web.automation.OverviewView`: the scheduler's line linking to State; the agents card with Working / Finish / Paused (`AutopilotOperations.SetMode`, `research.write`) and the plans' weekly limit left (`ModelOperations.Quota`, only with `settings.read`); the three oldest open decisions with their reason, run and evidence links before Accept/Reject; the root goals with a progress meter from their managers' done items; the managers in detail); the Activity card links to Running and Agent work, since next has no merged feed (Partial: Everything feed) |
| 2 | Research › State: who acts next, why | S10 | M9 S12 | **done** (`SchedulerView` over `SchedulerOperations` ShowScheduler, ShowFocus, ShowStalls: places in use, strategy, started and waiting work with each one's reason, wait and manager link, work types, goals in focus, stalled goals with how to unblock them; polls on `countersPollSeconds`); master's per-item open-work list with history (`ResearchApi.state`) has no M9 operation, the scheduler's view replaces it (a migration §6 difference to record) |
| 3 | Research › Decisions: approvals and the digest, decide in place | S10 | M9 S8 | **done** (`DecisionsView`: the digest's count and kinds, Accept all / Reject all per kind behind a confirmation (`DecideAll`); state buttons and a kind menu over `ListApprovals`, paged; Accept/Reject per row with the refusal shown; the `approvals` window shows the same view); a decision's note field not yet |
| 4 | Research › Models: chains, allowances, quotas | S10 | M9 S6 | **done** (`ModelsView`: each role's chain with every model's standing, why and when it frees; save a chain typed `a > b`, go back to the configured one; allowances listed, set and removed; the plans' pools with a meter per window); `Doctor`, `Probe`, `Refresh`, `SetPool` and `SetFallthrough` controls not yet |
| 5 | Activity › Running now | S9 | M9 S2 (jobs list), S7 (runs) | partly (`m10-s10`: the queued, running and waiting runs, with their controls); the background jobs half waits for the jobs list (`GET /api/jobs`, PR #740 on `followups-a`, not on the M9 stack) |
| 6 | Activity › Agent work | S9 | M9 S7 | **done** over the runs, newest first; master's merged entries (worklog lines, decisions) wait for a merged feed |
| 7 | Activity › Your actions | S9 | M9 S7 | partly (`m10-s10`: the runs whose origin is `person`); the person's decisions and jobs wait for a merged feed |
| 8 | Activity › Every agent run | S9 | M9 S7 | **done** (`RunsView`: state buttons with the server's counts and a pipeline menu from its facets, kept in the hash as `runStatus` and `runPipeline`; paged with Show older; Pause/Resume/Cancel with `research.write`; polls on `jobPollMs`; the `runs` window shows it); master's manager, model, provider, time and text filters not yet |
| 9 | Activity › Background jobs and Every background job; the `jobs` window's content | S9 | M9 S2 | notYet: no jobs list on this base (`JobsOperations` has Show/Pause/Resume/Cancel only; `Page` arrives with PR #740) |
| 10 | `/run/{id}` page | S9 | M9 S7 | **done** (`RunPage`: facts, goal, manager and parent-run links, progress, error, warnings, result, controls, steps with their traces as text; polls while live; the server serves the shell at `/run/{id}`); job-to-run redirection not yet |
| 11 | `/manager/{id}` page | S9 | M9 S11 | **done** (`ManagerPage`: facts and settings, Pause/Resume and Stop behind a confirmation, work in flight with run links, items by state with More, live hints with add and retire, events; polls while work is in flight; the server serves the shell at `/manager/{id}`); settings editing, item actions (hold, release, priority) and enqueue not yet |
| 12 | Windows `runs`, `run:{id}`, `models`, `approvals`, `managers`, `manager:{id}` (`run:`/`manager:` are new `WindowKey` cases) | S10 | M9 S6, S7, S8, S11 | **done** (`m10-s10`: `WindowKey.Run`/`WindowKey.Manager`, wire `run:<uuid>` and `manager:<id>` with the id's colons kept) |
| 13 | Goal schedules on the goal page | S8 | M9 S11 | **done** (`GoalSchedules` over `ManagerOperations` ListSchedules, SetSchedule, RemoveSchedule: sweep, cron in UTC, on/off, run cap, next and last run) |
| 14 | Counters and seen marks per board | S9 | M9 S2 (counters), M2 (`POST /api/ui/seen/{board}`) | notYet: neither a UI counters operation nor the seen mark is on this base; the pills (15, 16) poll their own reads on `countersPollSeconds` meanwhile |
| 15 | Agents pill (working/paused) in the top bar, opening Activity | S9 | M9 S7 | **done** (`TopPills`: the autopilot's mode and the moving runs' count, opening Activity › Running) |
| 16 | Decisions pill with its count, opening Research › Decisions | S10 | M9 S8 | **done** (`TopPills`: the digest's total, marked when anything waits) |
| 17 | Global top-bar search (`#f-q`), Enter jumps to Library | S12 | | **done** (`m10-app-wide`: `TopSearch` over `SearchDraft`; Enter searches at once and opens Library › Sources from a page without results; hidden at phone and tablet widths, where each page has its search; `shell.test.mjs`) |
| 18 | `/` focuses the search | S12 | | **done** (`m10-app-wide`, with 17; not from inside a field) |
| 19 | Theme toggle light/dark/system | S12 | | **done** (`m10-app-wide`: a personal setting on the server, `histmersion.ui.theme`, like the text width, since the page keeps nothing in the browser (G106); the button points the stylesheet's `prefers-color-scheme: dark` token blocks at the system, always or never, so a theme is still only the block that redefines the tokens; the reading pages apply it too) |
| 20 | Help link (`ui.docsUrl`) | S12 | | **done** (`m10-app-wide`: shown when `docsUrl` is set; hidden on phones) |
| 21 | Link preview cards: hover/focus shows, click/Enter pins, Escape unpins, bounded cache | S12 | | **done** (`m10-app-wide`: `Preview` over every link to `/source`, `/article`, `/place`, `/event`, after `debounce.preview-ms`; a click on the card pins it; the cache holds a page of results' worth (`ui.page-size`); `PreviewSuite`, `shell.test.mjs`); pictures on the cards not yet |
| 22 | In-page find: `n` jumps to the next match | S12 | | **done** (`m10-s12`: the reading pages' script, `MatchNav`, `reading.test.mjs`) |
| 23 | Explore kept mounted across pages | S12 | | **done** (`web-fixes`: `.is-away`) |
| 24 | Phone/tablet layouts | S11 | | **done** (built on `m10-s11`, `layout.test.mjs` passes with this lane's top bar and map panel); live-density replay with S12 |
| 25 | Place picker by gazetteer id (hash `placeId`) | S5 | | **done** (`m10-app-wide`: `PlacePicker` over `PlacesOperations.Search`, read at the period's middle; the `Gazetteer` chip shows the place's label and is sent as a `place` word, which the server resolves to the place and everything inside it; the tree's region drill-down adds it too; `PlacePickerSuite`, `explore-keys.test.mjs`) |
| 26 | Results keyboard navigation: ↑↓ Enter/Space in the list, ←/→ in the tree (with kept expansion state) | S5 | | **done** (`m10-app-wide`: ↑↓ Home End move between rows, Enter/Space open a row; the grouped tree folds, ←/→ fold and unfold, the unfolded groups are kept across answers; `ResultsKeysSuite`, `explore-keys.test.mjs`) |
| 27 | My periods on the timeline | S5 | | **done** (`m10-app-wide`: in the Periods menu; period bookmarks through `PersonalOperations`: choose, keep the chosen span under a name, remove; `MyPeriodsSuite`, `explore-keys.test.mjs`); master also offered them in the timeline's own menu |
| 28 | Map settings fold panel (base map, names, depth, contours, motion, downloads, states shown), Escape closes | S3 | | **done** (`m10-app-wide`: one "Map and layers" panel with the base-map controls, the layers and the link to Settings › Data; Escape closes it and returns the focus; the drawer keeps them on phones and tablets); "States shown" waits for next's boundaries layer |
| 29 | Undated sites/events toggles outside period views (`sitesUndated`, `eventsUndated`) | S4 | | **done** (`m10-app-wide`: a period view is one with a chosen year (`from`/`to`); there the boxes are disabled and nothing undated is asked or drawn; `UndatedLawSuite`, `explore-map.test.mjs`) |
| 30 | Site type icons and circles (#1449) | S4 | | partly (`m10-app-wide`: the type menu lists the site types with marks and labels, the hover card names the type; `SiteKindSuite`); the per-type icons on the map not yet (MapLibre images, or glyphs the vendored fonts lack) |
| 31 | Map context menu: add a note here, bookmark this place, bookmark this view, lock the map | S4 | | **done** (`m10-app-wide`: `MapMenu`, writes only with `personal.write`; the facade gains `contextmenu` and the interaction handlers; `MapMenuSuite`, `explore-map.test.mjs`); master's "Start the map here" is not carried yet |
| 32 | Note markers on the map | S4 | | **done** (`m10-app-wide`, with 31: point notes drawn with their text on hover) |
| 33 | Delete-note confirmation | S6 | | **done** (`web-fixes`: `Confirmation`) |
| 34 | Bundled UI fonts (Source Sans 3, Source Serif 4) | S12 | | **done** (`web-fixes`: `@font-face`) |

## Partial (12)

| item | slice | needs | what is left |
|---|---|---|---|
| Everything feed | S9 | M9 S2, S7 | master's merged jobs + agents feed; next shows the structured server log |
| Hover cards | S3/S4 | | the link cards load the item (`m10-app-wide`, item 21); the map's region and point cards still show label, period and (sites) type, without pictures or counts |
| Settings presentation | S7 | | master's worded forms per section instead of every key under its setting name |
| Keys vault picker | S7 | M4 (secret-reference writes, if not in `SettingsOperations.Save`) | per key: environment variable / Bitwarden / KeePassXC, Remove |
| Plugin enable/disable | S7 | M4 | the plugin list is read-only |
| Event fade playback | S4 | | events appear and fade, boundaries over a range; Play steps the period today |
| Chip Backspace | S5 | | **done** (`m10-app-wide`: Backspace in the empty filter field removes the last chip; Escape closes the period presets) |
| Results width keyboard | S5 | | **done** (`web-fixes`: ←/→/Home/End with ARIA values); width not yet persisted in the hash |
| Citation counts column | S6 | | in the Sources table, not only in the reading pane |
| Places/Pictures tabs ignore period and chips | S5 | server: the places search and pictures list take the filter | today words only |
| Global unreachable banner | S12 | | built on `m10-s12`; pages also wait for the session (`web-fixes`) |
| `/source` search-term marking | S12 | | built on `m10-s12` (page script); replay notYet |

## Left from the review's bug list (not features)

- L1: `InstanceOperations.Config` is still read by each view (Explore twice); load it once in `Shell` and pass it
  down (S12).
- L3: the timeline measures its width on window resize only, not when the results are resized (a `ResizeObserver`
  in `boundary-dom`, which jsdom lacks; S5).
- L10: `getComputedStyle` per point-cloud recompute and per graph pointer move; read the tokens once per mount or
  theme change (S4, with 19's theme switch).
- M5 (rest): the map's `idle` handler still re-queries the rendered features on every idle; compare by tile set and
  camera (S4). The proxies themselves are keyed now.
- M13 (rest): the events geo request asks for one event to show its counts; a count operation or tile metadata
  would drop it (server, M9 or a catalogue slice).
- M14 (rest): an item menu's contents are still built with its row (its requests are not run until used); build them
  when the `<details>` opens (S6).
- H3 (rest): playback commits one period step per `mapTiles.playbackBucketSeconds`; moving only the period-dependent
  map layers during play, not the lists and tree, belongs with event fade playback (S4).
