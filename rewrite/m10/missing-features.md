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
| 1 | Research › Overview: pipelines and managers, the Research tab's entry page | S10 | M9 S7 (runs), S11 (managers) | today "not built yet" |
| 2 | Research › State: who acts next, why | S10 | M9 S12 | |
| 3 | Research › Decisions: approvals and the digest, decide in place | S10 | M9 S8 | |
| 4 | Research › Models: chains, allowances, quotas | S10 | M9 S6 | |
| 5 | Activity › Running now | S9 | M9 S2 (jobs list), S7 (runs) | |
| 6 | Activity › Agent work | S9 | M9 S7 | |
| 7 | Activity › Your actions | S9 | M9 S7 | filter of the runs and jobs by caller |
| 8 | Activity › Every agent run | S9 | M9 S7 | with master's run hash filters (`runs`, `runPipeline`, …) |
| 9 | Activity › Background jobs and Every background job; the `jobs` window's content | S9 | M9 S2 | with the job hash filters (`jobs`, `jobKind`, …) |
| 10 | `/run/{id}` page | S9 | M9 S7 | a new `Route` case |
| 11 | `/manager/{id}` page | S9 | M9 S11 | a new `Route` case |
| 12 | Windows `runs`, `run:{id}`, `models`, `approvals`, `managers`, `manager:{id}` (`run:`/`manager:` are new `WindowKey` cases) | S10 | M9 S6, S7, S8, S11 | today "This window is not built yet." |
| 13 | Goal schedules on the goal page | S8 | M9 S11 | |
| 14 | Counters and seen marks per board | S9 | M9 S2 (counters), M2 (`POST /api/ui/seen/{board}`) | |
| 15 | Agents pill (working/paused) in the top bar, opening Activity | S9 | M9 S7 | uses 14's counters |
| 16 | Decisions pill with its count, opening Research › Decisions | S10 | M9 S8 | uses 14's counters |
| 17 | Global top-bar search (`#f-q`), Enter jumps to Library | S12 | | Shell; shares `SearchDraft` |
| 18 | `/` focuses the search | S12 | | with 17 |
| 19 | Theme toggle light/dark/system | S12 | | the dark block exists as `prefers-color-scheme` only; a class on the root redefines the tokens |
| 20 | Help link (`ui.docsUrl`) | S12 | | `UiConfig.docsUrl` is already served |
| 21 | Link preview cards: hover/focus shows, click/Enter pins, Escape unpins, bounded cache | S12 | | sources, articles, places, events; cards load the item |
| 22 | In-page find: `n` jumps to the next match | S12 | | `/source` page script has its own marks (S12) |
| 23 | Explore kept mounted across pages | S12 | | **done** (`web-fixes`: `.is-away`) |
| 24 | Phone/tablet layouts | S11 | | built on `m10-s11`; live-density replay with S12 |
| 25 | Place picker by gazetteer id (hash `placeId`) | S5 | | a chip kind of its own, with the Places search behind it |
| 26 | Results keyboard navigation: ↑↓ Enter/Space in the list, ←/→ in the tree (with kept expansion state) | S5 | | |
| 27 | My periods on the timeline | S5 | | personal periods; `PersonalOperations` |
| 28 | Map settings fold panel (base map, names, depth, contours, motion, downloads, states shown), Escape closes | S3 | | replaces the flat toolbars |
| 29 | Undated sites/events toggles outside period views (`sitesUndated`, `eventsUndated`) | S4 | | law: never in a period view |
| 30 | Site type icons and circles (#1449) | S4 | | `PointLayers.Field.SiteType` offers nothing yet |
| 31 | Map context menu: add a note here, bookmark this place, bookmark this view, lock the map | S4 | | `PersonalOperations` |
| 32 | Note markers on the map | S4 | | with 31 |
| 33 | Delete-note confirmation | S6 | | **done** (`web-fixes`: `Confirmation`) |
| 34 | Bundled UI fonts (Source Sans 3, Source Serif 4) | S12 | | **done** (`web-fixes`: `@font-face`) |

## Partial (12)

| item | slice | needs | what is left |
|---|---|---|---|
| Everything feed | S9 | M9 S2, S7 | master's merged jobs + agents feed; next shows the structured server log |
| Hover cards | S3/S4 | | load the item (pictures, counts, findings) as master's `Preview` cards; today label and period |
| Settings presentation | S7 | | master's worded forms per section instead of every key under its setting name |
| Keys vault picker | S7 | M4 (secret-reference writes, if not in `SettingsOperations.Save`) | per key: environment variable / Bitwarden / KeePassXC, Remove |
| Plugin enable/disable | S7 | M4 | the plugin list is read-only |
| Event fade playback | S4 | | events appear and fade, boundaries over a range; Play steps the period today |
| Chip Backspace | S5 | | Backspace in an empty chip field removes the last chip; also Escape closes the period presets |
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
