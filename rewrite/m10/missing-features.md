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
