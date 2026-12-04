# Web UI: routes, windows, sections, server pages, behaviours

Sources: the web module's typed navigation (`modules/web/src/main/scala/com/histmersion/web/Route.scala`,
`WindowKey.scala`, `LibrarySection.scala`, `ResearchSection.scala`, `ActivityTab.scala`, `SettingsSection.scala`,
`ui/SidebarTab.scala`), the server pages (ADR 0016), the user guide (`docs/user-guide/exploring/*.md`) and the browser
tests (`modules/web/test/browser.test.mjs`, budgets in `budgets-*.mjs`); master `4bbd94b98`. The enums are mechanical;
the behaviours list is by hand from the guide and the file names (288 Scala files in `modules/web`).

## Routes (`Route`, every page has a real path)

- [ ] `/explore` — the map × timeline
- [ ] `/library/{section}` — sections: Sources, Articles, Upload, Doi, Merge
- [ ] `/research/{section}` — sections: Overview, State, Decisions, Goals, Activity, Backlog, Acquire, Models
- [ ] `/research/activity/{tab}` — tabs: Everything, Running, Agents, Jobs, Yours, Problems, Runs, JobList, Worklog
- [ ] `/research/goals/{slug}` — one goal's page
- [ ] `/settings/{section}` — sections: General, Data, Finders, Agents, Keys, Calibre, Backups, Plugins, People, Advanced, Credits, About
- [ ] `/setup` — first-run setup (welcome, open papers, maps, background data, agents, Calibre), re-runnable
- [ ] `/source/{citekey}` and `/article/{slug}` — server-rendered pages (below)
- [ ] `/place/{id}`, `/event/{id}`, `/run/{id}`, `/manager/{id}`, `/job/{id}` — item pages
- [ ] the hash carries open windows and filters, so a reload or shared link reopens the same view (`UiState`)

## Windows (`WindowKey`, wire form in the hash)

- [ ] `source:{ck}` Source · `article:{slug}` Article · `graph:{ck}` Citation graph · `edit:{ck}` Edit a source
- [ ] `jobs` Background jobs · `upload` Upload for OCR · `acquire` To acquire · `tasks` Backlog · `log` Worklog
- [ ] `key` API key · `about` About · `runs` Agent runs · `run:{id}` Agent run · `models` AI models and limits
- [ ] `approvals` Approvals · `goals` Research goals · `goal:{slug}` Goal · `merge` Merge another collection
- [ ] `managers` Agent managers · `manager:{id}` Agent manager
- [ ] windows move, resize, minimise to a task bar (bug #96: the bar covers the timeline), and are restored from the hash

## Explore: sidebar tabs and the map

- [ ] sidebar tabs: Sources, Articles, Events, Places, Pictures (`SidebarTab`)
- [ ] filter bar: free text, tags/authors/places/topics/status chips with autocomplete, period presets, bbox
      ("search this area" viewport toggle), shared with search/geo-when/histogram (the `Filter` contract)
- [ ] results list with paging, grouping by time/region (`AggregateBy`), result detail, resizable width
- [ ] map: MapLibre GL over vendored styles (`readable`, `physical` from the downloaded base map; online OSM
      standard/muted/dark), map tone, labels with placement, regions, shapes and footprints, hover cards
- [ ] point layers drawn on a canvas with accessible DOM proxies (ADR 0025): findings, sites, events, pictures,
      clusters/bubbles with spiderfy, tiled points from `/api/tiles`, undated sites hidden in period views
- [ ] layer toggles and filters per layer, legend (`MapKey`), map preferences persisted
- [ ] timeline: histogram, drag to zoom, wheel/± zoom, zoom to a named period, play (events appear and fade),
      fold; year conversion astronomical ↔ historical (bug #153)
- [ ] reduced-motion rule honoured (`MotionPref`), map motion settings
- [ ] media popup and lightbox; IIIF figures
- [ ] graph panel (citation graph, D3-like layout on a canvas)

## Library, research, activity

- [ ] Library › Sources table (sort, keys, shelves, reading pane, citation counts), Articles list, Upload (OCR), DOI
      ingest form, Merge (plan, sessions, resolutions)
- [ ] My library: bookmarks, notes (Markdown editor with drafts), read marks, saved views, item menus (`marks/*`)
- [ ] Research › Overview (pipelines, managers), State (who acts next), Decisions (approvals, digest), Goals (tree,
      goal page with links and schedules), Backlog and Acquire lists (queue items with links), Models (chains,
      allowances, quotas)
- [ ] Activity tabs (runs, jobs, worklog, problems) with polled lists; run page with steps and transcript; job page
- [ ] counters and "seen" marks per board (`/api/ui/counters`, `/api/ui/seen/{board}`)

## Settings and setup

- [ ] every setting of `settings.json` editable in its section with typed controls (`SettingControl`), a draft and
      save, restart-needed notice; plugins section (enable/disable, provider settings), keys section (secret
      references), Calibre section, backups section, people and access (one person today, #168), credits (data
      attributions), About (version, storage figures)
- [ ] setup wizard with download jobs (base map, gazetteer, periods, land)

## Cross-cutting behaviours

- [ ] page and server agree on the build id; a mismatch reloads (ADR 0015)
- [ ] key-required mode: the page asks for the key (G106 open: every request authorised the same way, key not
      readable by script)
- [ ] server-unreachable state; newest-wins requests; failures as typed states (G105/G107)
- [ ] theme (light/dark) from CSS tokens only; one control look (`.btn`, `.field`, `.btn-group`, `.toolbar`)
- [ ] phone and tablet layouts (`MobileChrome`, `PageWidth`)
- [ ] 100 ms rule for hover and typing (owner feedback "UI must be real-time"; budgets in `budgets-*.mjs`)
- [ ] sanitised Markdown and CSP on every page (G96/G104)

## Server-rendered pages (ADR 0016)

- [ ] `/source/{citekey}`: metadata, credits, the OCR'd body with figures, findings, cites/cited-by, backlinks,
      search-term marking of text only
- [ ] `/article/{slug}` and `/article/index`: the article with wikilinks resolved, "Sources cited" footer, coverage
      sections generated from the filter
- [ ] `/web/*` static assets: `index.html`, `boot.js`, `theme.js`, `style.css`, `styles/{readable,physical}.json`,
      vendored MapLibre and Noto fonts (ADR 0043)
