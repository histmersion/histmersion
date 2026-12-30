# M12 capability audit of the server: master against next (2026-12-28)

What a person or an agent can do with master, checked against next before the cut-over. The bar is the owner's
functional parity (`../roadmap.md` "What parity means"): the same capabilities, no data loss, research continues; shapes
do not matter. Differences the owner already accepted are in `../migration.md` §6, `surface-renames.md` and the OWNER
lines of the coordinator's notes. The web page is out of scope here (the web-port lanes own it); where a server answer
the page reads is missing, the gap is listed for them.

## 1. How it was checked

| side | what | how |
|---|---|---|
| master inventory | `origin/master` `f232071fa7`: `contract/openapi.json` (283 operations), `contract/mcp-tools.json` (83 tools), `contract/cli-help.txt` (60 top-level commands), `../inventory/*.md` (background work, plugins, settings) | the inventory was taken at `4bbd94b98`; since then master changed only acquisition settings (CORE API downloads, InvenioRDM repositories, missing TLS intermediates, publicera.kb.se), all present on next |
| next inventory | `origin/next` `1649b70303`: `docs/user-guide/reference/openapi.json` (307 operations), the candidate's MCP `tools/list` (196 tools), `docs/user-guide/reference/cli.md` (72 top-level commands) | |
| master, live | the owner's app at `127.0.0.1:8000` | GET only; MCP read tools only; one CLI read (`/api/commands`, a GET) |
| next, candidate | the rehearsal candidate (`m12-rehearsal` `173b4a88e4`, next `936c59493a` + F1, JVM) on `s2_20261228_test` (data of 02:57 UTC), `localhost:18800`, started by the rehearsal lane and left running for the web-port lanes | GETs, MCP calls, the candidate's own CLI, and write round-trips (bookmark, note, reading mark, work-list item, agent state, source put/patch/rename/delete, goal put/delete, lint text, dry-run decisions, repair and sweep); every probe row was deleted again |

Mechanical diffs: operations by method and path (path captures normalised), query parameters per shared operation,
JSON request-body fields per shared operation, MCP tool names, CLI top-level commands, settings keys of `GET
/api/settings`, plugin ids, schema tables. About 150 REST reads and 56 MCP read calls were run on both sides, and 11
CLI commands on the candidate; the
live data is a few hours newer than the copy, so counts differ slightly in the work lists and candidates.

Evidence codes: **R** a REST read on both (same information; "=" byte-identical), **M** an MCP read on both, **L** the
candidate's CLI, **W** a write on the candidate read back, **C** next's code or registry only (not exercised: agents are
off on the candidate, or the operation is heavy or writes on live).

Status: **present** (same capability, perhaps another shape), **agreed** (different, an accepted §6 row or rename),
**different** (different and not agreed: needs a fix or an owner decision), **missing**, **slow** (present, over the
budget at live density).

## 2. Counts

| status | rows |
|---|---|
| present | 64 |
| agreed | 44 |
| different | 24 |
| missing | 3 |
| slow | 4 |
| **total** | **139** |

A row is one capability (several operations each), counted from the tables in §3. The 4 slow rows and §4 hold the
speed findings; G8 (the activity feed) is counted as agreed because §6 accepts it as interim.

Surface coverage: 274 of master's 283 REST operations exist on next by method and path; the other 9 are agreed
replacements (run/job/manager actions as named routes, autopilot on/off/drain as `mode`, `GET /api/bundle` as `POST`,
`/api/lint/markdown` as `/api/lint/text`) except `GET /api/ui/counters` and `GET /api/activity` (§3.1). All 83 master
MCP tools map to next's per `surface-renames.md`; 57 of the 60 CLI top-level commands keep their name, the other 3 are
renamed (`geo-when` → `geo when`, `activity` → `log`/`research_state`, `plugin …` kept but undocumented, §3.13).

## 3. Capabilities by area

### 3.1 Instance, settings, the log

| capability | master | next | status | evidence | note |
|---|---|---|---|---|---|
| version, health | `/api/version`, `/api/health`, `ping` | same, `version`/`health` tools | present | R M | |
| About: build, counts, storage, jobs, upstreams, acquisition re-check | `/api/about` | same | present | R | |
| About: agent lease holder, last backup and its age, plugin list | in `/api/about` | not in About; the backup in `/api/backups`, plugins in `/api/plugins`, no lease holder | done (G9 slice 9): About has `agentLease` (owner, until, expired, this server), in its Markdown and the web's About; the backup and plugins stay in their own reads | R | |
| the page's configuration (`/api/config`) | 28 keys | 27 keys: lacks `agentsEnabled`, `baseMapSource`, `mapLanguage`, `plugins` (adds `doiResolver`, `placeSearchLetters`, `tilesMuted`) | different | R | the settings exist (`ui.base-map-source`, `basemap.language`); the page cannot read them; foundation web lane |
| read every setting with its source and default | `GET /api/settings` (783 keys) | 845 keys | present | R | |
| plugin settings on the Settings page | section `plugins`: each plugin's declared settings (66 keys: `plugins.<id>.enabled`, Calibre paths, oabooks, scadu, unpaywall contact, vaults) | 12 plugin keys listed | done (G11) | R | every found plugin's declared settings are listed and typed, one card per plugin on the page; before: change them by editing the file; `POST /api/settings` with such a key not tried (it would rewrite the shared candidate file) |
| write a setting, reload, restart | `POST /api/settings`, `/api/config/reload`, `/api/server/restart`, `config` tool | same; `settings`, `settings_write`, `config_reload` | agreed | C | full keys only (§6) |
| instance id and label | `/api/instance` | same, byte-identical | present | R= | |
| board counters ("new since seen": goals, tasks, approvals, acquire, log) | `GET /api/ui/counters` | 404 | missing | R | §6 (seen marks) says the boards' owners add it; never added. The header badges need it |
| mark a board seen | `POST /api/ui/seen/{board}` | same | agreed | C | §6 |
| resolve any id (source, article, place) | `/api/resolve/{id}` | same | present | R= | |
| a problem's explanation | `/api/problems/{id}` | same | present | C | |
| the structured log | `/api/log`, `log` | same | present | R M | |
| the merged activity feed (jobs, runs, decisions; problems this week) | `/api/activity`, `activity` tool, `histmersion activity` | none; `log` and `research_state` instead | agreed | R M | §6 M10 S9 accepts it as interim, "incomplete parity"; the merged feed was left to M9 S2/S7 and is not built |
| the session and the command catalogue | – | `/api/session`, `/api/commands` | present | C | new on next |

### 3.2 Library: reading the corpus

| capability | master | next | status | evidence | note |
|---|---|---|---|---|---|
| full-text search with ranking and why | `/api/search`, `search` | same | present | R= M= | |
| list sources by every facet (q, tag, topic, author, status, place, bbox, publication years, period, sort, paging) | `/api/sources` | same | present | R= (8 filters) | |
| restrict any list to a goal's linked sources (`goal=<slug>`) | sources, facets, aggregate, findings, tiles, the page's filter | parameter absent and **silently ignored**: answers the whole corpus (live 17 KB, next 893 KB for one goal) | different | R | an agent asking for a goal's sources gets every source. Fix: `goal` in the library filter (a `goal_links` join) and the shared wire filter |
| facets (tags, topics, authors, places) with prefix | `/api/facets`, `facets` | same | present | R= M= | places facet 4 ms against live's 5 s |
| histogram and time/region trees | `/api/aggregate`, `search {groupBy}` | `/api/aggregate`, `histogram` | agreed | R M | adds `undated`; year-0 boundaries (§6); the MCP tree lists samples |
| findings and the findings page | `/api/findings`, `/api/findings/page` | same | present | R= | |
| contradictions | `/api/contradictions`, `contradictions` | same | present | R= M= | |
| citekeys, old citekeys | `/api/citekeys`, `/api/source-aliases` | same | present | R= | |
| one source: record, findings, formatting, illustration | `/api/sources/{ck}`, `get_source` | same | present | R= M= | |
| a source's view, articles citing it, passages, lint | `…/view`, `…/articles`, `…/passages`, `…/lint` | same | present | R= M= | |
| a source's note export | `…/export`, `export_source` | same, 8 more frontmatter lines | present | R M | |
| neighbours and the citation graph | `/api/neighbors`, `/api/graph` | same | present | R= M= | |
| geo-when: findings by place and time | `geo_when`, `histmersion geo-when` | `geo_when`, `histmersion geo when` | agreed | M= | |
| read-only SQL and the schema | `/api/query`, `/api/schema/tables` | same | present | R | |
| the schema lists every table | 92 tables | 88: hides `bookmarks`, `notes`, `read_marks`, `log_counts`, `log_events`, `log_writes` (adds `source_places`, `source_place_labels`) | different | R M | likely the access model (personal data, the log has its own read); propose a §6 row |
| the server-rendered source page | `/source/{ck}` | same | present | R | web lane compares the look |

### 3.3 Library: writing sources

| capability | master | next | status | evidence | note |
|---|---|---|---|---|---|
| write a whole source | `PUT /api/sources/{ck}`, `put_source` | same, `body` | present | W | |
| write a source fast enough for agents | ~instant | **80–95 s per PUT** (4 of 4) | slow | W | see §5 G2 |
| patch a source | `PATCH`, `patch_source` | same | present | W | |
| patch a source fast enough for agents | ~instant | **93–119 s per PATCH** (3 of 3) | slow | W | §5 G2 |
| patch with the revision it was read at | – | refused (`unknown key 'revision'`) | agreed | W | §6 "needed" row (G85), not built yet |
| rename a source; the old citekey answers as an alias | `…/rename`, `rename_source` | same | present | W | 0.45 s |
| delete a source with its blockers and aliases | `…/delete` | same | present | W | 0.34–0.63 s |
| strict formatting gate, formatting lint and fix | `lint_source`, `fix_source_format` | same operations, REST and CLI | agreed | C | §6 |
| import source notes (with figures) | `/api/sources/import`, `histmersion import` | same, `figures` | agreed | C | §6 M7 S8 |
| resolve edge targets | `/api/edges/resolve` | same | present | C | |
| attribution (`createdBy`, `via`) on writes | a body field on most writes | from the caller's key; kept in source bodies | agreed | C | §6 M9 S1 and the security decision of 2026-12-23 |

### 3.4 Acquisition and ingest

| capability | master | next | status | evidence | note |
|---|---|---|---|---|---|
| discover works, read a work's metadata, Wikipedia references | `/api/acquire/discover`, `meta`, `wikirefs`, `discover` | same; `work_meta`, `wikirefs` | agreed | C | upstream calls, not run on live |
| references and follow-ups (forward citations) | `refs`, `followups` | same, `body` | agreed | C | |
| assess a source; Retraction Watch refresh and status | `assess`, `/api/acquire/retractions` | same; `update_retractions`, `retractions` | agreed | R= | |
| new-source candidates per goal; mark; sweep | `/api/acquire/candidates`, `candidates` | same; `candidates_mark`, `candidates_sweep` | present | R M W (sweep dry run) | candidates 1.8 s warm (live 2.7 s) |
| the acquisition list: read, add, re-check, why | `/api/queue/acquire`, `queue`, `acquire_why` | `acquire_list`, `acquire_add`, `POST …/recheck`, `acquire_why` | agreed | R M | F9: `limit` ignored |
| ingest by identifier (legal-only), by file, from the local machine, an agent's ingest | `/api/acquire/ingest`, `/api/ingest`, `ingest_doi`, `ingest` | same; `/api/ingest/local`, `/api/acquire/ingest/agent` | present | C | |
| ingest attribution parameters (`byModel`, `byProvider`, `byWorkflow`, `byPlugin`, `byAgentDefinition`, `via`) | query parameters of `POST /api/ingest` | from the caller (run token) | agreed | C | as attribution above |
| archive.org: search, info, import | `archive` | `archive_search`, `archive_info`, `archive_import` | agreed | C | §6 A3 |
| collections (Calibre, archive.org): list, info, search, import, link, push, update, set, sync, audit, gaps | `collection`, `calibre …` | 15 tools; `library <verb> calibre` | agreed | R M | §6 A3; Calibre gaps byte-equal in shape |
| Calibre file paths in search answers | absolute paths | opaque format names | agreed | C | §6 A3 |
| cover stored on a collection import | `cover` | not stored | agreed | C | §6 A3 |
| repair the acquisition list into watchers' backlogs | `manager {action:"repair-acquire"}` | `repair_acquire` | agreed | W (dry run) | |
| upstream quotas | `/api/agents/quota` upstream part, About | About `upstreams` | present | R | |

### 3.5 Catalogue: places, periods, events, attestations, the map

| capability | master | next | status | evidence | note |
|---|---|---|---|---|---|
| place search while typing | `/api/places?q=` | same | present | R= | "san" 26 ms, "sant" 9 ms warm today (F6's 230 ms not reproduced) |
| place search with 1–2 letters | 2–14 s | the same reads | slow | rehearsal F7 | the page never sends them |
| a place's record, children, footprints, links, tree | `/api/places/{id}…` | same | present | R= | |
| the place card of a large polity | – | 374 ms warm | slow | rehearsal F8 | hover path |
| hand-added names, overrides, merge, remove, add, rename | `place_names`, `place_override`, `add_place` | `place_name_add/remove`, `place_merge`, `place_remove`, `add_place`, `place_rename` | agreed | M= | |
| gazetteer fetch, load, import, rebuild, hierarchy, site types | `/api/places/fetch`, … | same | present | C | |
| a gazetteer fetch as a dry run | `POST /api/places/fetch?dryRun` | no `dryRun` (adds `source`) | different | C | small |
| periods, PeriodO import, seed | `/api/periods`, `periods` | same | present | R= M | |
| events: list, search, period window | `/api/events`, `events` | same | present | R= M | |
| events attested by the sources a filter selects (`status`, `author`, `topic`, `goal`, bbox, `yearFrom/yearTo`) on the list, `/api/events/geo`, `/api/events/leads` and the events tile layer | honoured: `status=current` 42 events, `author=Renfrew` 1; events tile filtered (461 B, 0 B) | parameters absent and **silently ignored**: 4 247 events, the unfiltered tile (34 555 B) | different | R | `tag` and `q` still filter. Fix in the catalogue's events filter (the library-implemented `EventSourceFilter` port) |
| an event's record: datings, edges, participants, catalogue refs, sources, findings, candidates, leads, corrections, pictures | `/api/events/{id}` | same | present | R | |
| the articles citing an event | `articles` in `/api/events/{id}` (10 for `akhenaten_religious_revolution`) | always empty | missing | R | `articles = Vector.empty` in `EventsControllers.scala:1005` and `PostgresEventRepository.scala:433`; nothing fills it. The event card shows citing articles |
| event links (sources that may discuss it), corrections, catalogues | `event_links`, `event_corrections` | same | present | R= M= | |
| import, re-derive, find candidates, patch, rename, delete events | `/api/events/import`, … | same | agreed | C | `events-candidates` stoppable (§6 M8 S13) |
| attestations: list, put, delete | `attestations`, `put_attestation`, `delete_attestation` | same | present | R= M= | |
| vector tiles: sites, events, media, undated | `/api/tiles/{layer}/{z}/{x}/{y}` | same | present | R | feature order may differ (§6) |
| map change upkeep and undated counts | at tile request | once a second | agreed | C | §6 M8 S13 |

### 3.6 Media

| capability | master | next | status | evidence | note |
|---|---|---|---|---|---|
| pictures: list, facets, providers, one picture, thumb, file, by area | `/api/media…`, `/media/{uid}/…`, `/api/media-geo` | same | present | R (thumb and file byte-equal) | |
| a source's figures: list, detail, page, upload, patch | `/api/sources/{ck}/assets…`, `assets`, `patch_asset` | same; detail adds `uid`, `revision` | agreed | R= M= | §6 |
| what a picture depicts: list, create, delete | `asset_links`, `delete_asset_link` | `asset_links`, `create_asset_link`, `delete_asset_link` | agreed | R= M= | §6 |
| collection imports, covers, licences fill | `/api/media/import`, `covers`, `fill-licences` | same; MCP `media_covers`, `media_covers_job` added | agreed | C | §6 |
| IIIF image API | `/iiif/…` | same | present | C | §6 IIIF row |
| a source's cover: set from a file (`mime`) | `PUT …/cover?mime=` | `?key=&provider=` | present | C | master ignored `mime` and sniffed the bytes; next sniffs them too (`CoverFiles`), so an upload sets the cover without it (G14) |

### 3.7 Research: articles

| capability | master | next | status | evidence | note |
|---|---|---|---|---|---|
| list and search articles (q, text, kind, filter) | `/api/articles`, `list_articles` | same; master's MCP `query` is next's `text` | present | R= M= | |
| sort the article list | `sort=` | parameter absent, ignored | different | R | small |
| one article with backlinks, coverage, formatting, sources cited | `/api/articles/{slug}`, `get_article` | same | present | R M= | |
| event leads inside the article answer's coverage | 15 | 0 (the coverage read has all 15) | done (G14) | R | the article answer's coverage carries the same leads as the coverage read |
| coverage, critique, versions, review state, lint, export | `…/coverage`, `article_coverage`, `article_versions`, `article_review`, `export_article` | same | present | R= M= | F10: the coverage filter is rendered in master's argument names |
| write, patch, rename, delete an article; check edits; lint fix | `put_article`, `patch_article`, `rename_label`, `check_edits` | same; `rename_article` | agreed | C | |
| import an article note; where a note belongs | `/api/articles/import` | same; `POST /api/articles/note-placement` | present | C | |
| article and index pages | `/article/{slug}`, `/article/index` | same | agreed | R | §6 CSS-hook row |

### 3.8 Personal

| capability | master | next | status | evidence | note |
|---|---|---|---|---|---|
| bookmarks: list, add, rename, delete | `/api/bookmarks` | same | present | R= W | |
| notes: list, add, delete | `/api/notes` | same | present | R= W | |
| read marks, opened, unread list | `/api/reading…` | same | present | R= W | |

### 3.9 Automation: runs, approvals, managers, scheduler, autopilot

| capability | master | next | status | evidence | note |
|---|---|---|---|---|---|
| list runs by status, pipeline, goal | `/api/agents/runs` | same, paged | present | R | |
| one run: steps, usage, cost, transcript | `/api/agents/runs/{id}` (`messages`), `run_status` | steps with their `trace` | present | R M | 26 steps both; transcript per step |
| one run over MCP without `compare` | `run_status {id}` | refused until `compare: []` is given | different | M | the schema marks `compare` required; small |
| start, pause, resume (with a raised budget), cancel a run | `start_run`, `POST /api/agents/runs/{id}/{action}` | same as named routes; resume body `RunResume` | agreed | C | the OpenAPI shows the body as `{}` |
| compare runs of one workflow | `/api/agents/compare` | same | present | R | |
| approvals: list, counts by kind, decide, decide in bulk, digest | `/api/agents/approvals`, `list_approvals`, `decide_approval` | same; `decide_approvals`, `approval_digest` | agreed | R M W (bulk dry run) | §6 M9 S8 |
| the digest's goal plans waiting and items held for a person | `goalPlansWait`, `heldForPerson`, `lastWritten` | `kinds`, `total` | done (G9 slice 3, branch `fix-g9-spend-digest`): the digest carries `heldForPerson`, `lastWritten` and `goalPlansWait` (the autopilot's words), its Markdown says them as master's did, and Decisions shows the held items and why goal plans wait | R | readouts |
| managers: list, one, create, update, items, hints, events, pause (with runs), resume, stop, enqueue | `manager {action}` | 14 tools, named routes | agreed | R M | |
| a manager's spend today, tokens today, backlog, runs in flight | in `/api/agents/managers/{id}` | absent | done (G9 slice 2, branch `fix-g9-spend-digest`): every manager answer carries `spentTodayUsd` and `tokensToday` (its runs' steps finished since UTC midnight, `StepJournal.managed`) and a watcher's `backlog` with the days it drains in (master's `daysToDrain`); runs in flight were already `counts.inFlight`; the Markdown line and the managers' list and page show them as master's did | R | the review manager reads 70.8 M tokens today on live |
| goals: list, one, view, create, patch, rename, delete, links, schedules | `goals`, `put_goal`, `goal_links`, `goal_schedule` | same; `goal_view`, `goal_unlink`, `goal_schedules`, `goal_unschedule` | agreed | R M W | |
| a goal's schedules inside its view | `schedules` in `/api/goals/{slug}/view` | separate read | present | R | |
| list schedules of one goal over REST | `/api/agents/schedules?goal=` | parameter ignored (all 428 watcher sweeps) | different | R | `goal_schedules {slug}` on MCP filters |
| scheduler: the pass, strategy, why an item waits, stalls | `scheduler {action}` | `scheduler`, `scheduler_strategy`, `scheduler_why`, `stalls` | agreed | R M | |
| scheduler readouts: strategies offered, pools, items for a person, dry flag | in `/api/agents/scheduler` | absent | done (G9 slice 5): `strategies` with what each does, `pools` (used, cap), `forPerson`; the dry flag was already `mode`; on the scheduler page's heading | R | |
| stalls counted by reason | `byReason` | absent | done (G9 slice 4): `byReason`, most frequent first, on the stalls line | R | |
| autopilot: on/off, finish (drain), focus, repair | `POST /api/agents/autopilot`, `…/drain`, `…/focus`, `manager` actions | `…/mode` (working, finish, pause), `…/focus`, `…/repair-acquire` | agreed | C | §6 and next's CLI reference |
| autopilot dashboard: ingest cap and ingested today, backlog, acquisition re-check, library and upstreams, last backup and lint, auto-approval caps | one read, `/api/agents/autopilot` | cadences, decisions with caps, goal plans; re-check and upstreams in About; no ingest cap/today/backlog read | done (G9 slice 1): the autopilot read has today's legal ingests, the shared cap and the waiting backlog, shown on the Overview's agents card | R | owner watches it daily |
| model chains per role, allowances, quotas, probe, doctor | `/api/agents/models`, `quota`, `probe`, `doctor`, `agent_models`, `set_agent_models` | same | present | R M | |
| models: chains, pipelines, concurrent runs, enabled; quota cooldowns, metered; doctor online | in those reads | absent | done (G9 slices 6–8): the models read has `pipelines` and `maxConcurrentRuns` (chains were there; with agents off it answers "unconfigured", master's `enabled`); the quota read has `metered`; the doctor's `reach` is master's `online`; `cooldowns`: done (owner decision 2026-12-30): a model's reported limit rests it across runs in `model_cooldowns`, the picker passes it, and the quota read lists it (§6 row) | R | readouts |
| agent scratch state: list, read, write, delete | `agent_state`, `delete_agent_state` | `agent_state_list`, `agent_state`, `put_agent_state`, `delete_agent_state` | agreed | W | |
| research state: what waits for the owner, grouped by action | `research_state` (653 for you, 194 for agents; Decide, Download, Borrow, …) | flat list (234 for you, 605 for agents) | done (G12): grouped by action and by when again | M | the acquisitions count as the agents' until re-checked under next's provider generation |
| work lists (tasks, log): list, add, done, edit, delete, import, export | `queue`, `histmersion queue …` | `queue_list`, `queue_add`, `queue_patch`, `queue_delete`, import, export | agreed | R M W | the log is paged (live sends 13.6 MB) |
| the agent MCP endpoint and run tokens | `/mcp/agent` | same | present | C | agents off on the candidate |

### 3.10 Data management

| capability | master | next | status | evidence | note |
|---|---|---|---|---|---|
| backups: run, list, status, download | `/api/backup`, `/api/backups`, `backup`, `backups` | same | present | R M | not run (an 8.8 GB dump; 14 GiB free) |
| restore that quiesces and swaps | `POST /api/restore` | scratch database then rename | agreed | C | §6 restore row |
| vacuum, reindex, init, seed | same | same | present | C | |
| corpus lint (35 rules) and safe fixes; lint text | `/api/lint`, `/api/lint/fix`, `lint {text}`, `/api/lint/markdown` | same; `lint_text`, `/api/lint/text` | agreed | R W | §6 lint rows; 37 s for one rule (live 49 s) |
| bundles: export, download, verify, upload, import | `GET /api/bundle`, `bundle export <file>` | `POST /api/bundle`, `--output` | agreed | C | §6 S4 |
| merge: plan, sessions, apply and status, history, ledger | `merge_plan`, `merges`, `/api/merge…` | same; `merge_apply`, `merge_apply_status` on MCP | agreed | R M | §6 S7, S9 |
| Markdown mirror and goals export, work-list export | `export`, `/api/export/goals`, `queue export` | same; `/api/mirror` | present | R | goals export 1.44 MB both |
| data check before a migration; correct stored spans | – | `--data-check`, `--correct-spans` | present | rehearsal | new on next |

### 3.11 Jobs

| capability | master | next | status | evidence | note |
|---|---|---|---|---|---|
| list jobs by kind and status; one job | `/api/jobs`, `job_status` | same; `jobs`, `job` | agreed | R M | |
| list jobs by time window and subject (`since`, `until`, `subject`) | `/api/jobs?since=&until=&subject=` | absent, ignored | different | R | small |
| counts by kind in the job list | `job_status` header (`agent 14 770 · ingest 1 311 …`) | absent | done (G9 slice 10): the job list carries `kinds` (every job by kind, agent runs included) and its Markdown opens with them | M | readout |
| pause, resume, cancel a job | `job_control`, `/api/jobs/{id}/{action}` | `job_pause`, `job_resume`, `job_cancel` | agreed | C | |
| the 15 job kinds and the unknown kind | ingest … media-covers | all registered (`JobInfo`, `Composition`, the runners) | present | C | |

### 3.12 Background work

| capability | master | next | status | evidence | note |
|---|---|---|---|---|---|
| 9 workflows: enrich-source, review-article v6, plan-goal, compile-article v2, currency-check, acquisition-sweep, infer-filter, propose-articles, hint-effect | engine registry | each has its implementation (`AutoEnrichment`, `ReviewArticle`, `SeedManagerKind`, `CompileArticle`, `CurrencyCheck`, `AcquisitionSweep`, `InferFilter`, `ProposeArticles`, `HintEffect`) | present | C | no read lists the registered workflows (rehearsal L20) |
| 4 manager kinds and their items | review, enrich, seed, watch | same | present | R | 425 managers read back |
| the managers' tick, central scheduler, autopilot, auto-approvals, digest, ingest backlog | loops | same (`s11-s13-plan.md`) | present | R | ran on the copy with agents off |
| resume of in-flight runs after the switch | – | proved by tests (`live-inflight.md`) | present | C | not observed: agents off |
| stall watchdog, leases | – | §6 M9 Q3 | agreed | C | |
| acquisition re-check, storage figures, config reload, log writer | loops | same | present | R | About shows the re-check |

### 3.13 Plugins

| capability | master | next | status | evidence | note |
|---|---|---|---|---|---|
| first-party acquisition, event, gazetteer, media, Calibre and AI plugins | 30 | the same 30 (ai-opencode switched off, as on live) | present | R | |
| the owner's plugins oabooks and scadu | registered | registered after rebuild and approval (rehearsal T13) | agreed | rehearsal | F3 (grants) |
| **secret vaults: KeePassXC, 1Password, Bitwarden** | `plugin-vaults` | **absent**: the part `plugins-vaults` builds an empty jar (MANIFEST only); no vault in `/api/plugins` | missing | R C | the live settings enable `keepassxc` and `plugins.scadu.annas-archive-key` is a vault reference: scadu cannot read its key after the switch |
| what each plugin provides | `provides` per plugin | empty for the AI providers | different | R | small |
| local plugin management: add, rm, list, status, rebuild, rollback, approve, new, repo, kinds | `histmersion plugin …` | present in the CLI (`PluginInstall`, `PluginApproval`, `PluginProjects`); not in `cli.md`; `plugin api-jar` not found | different | C | document; check api-jar |

### 3.14 Command line

| capability | master | next | status | evidence | note |
|---|---|---|---|---|---|
| every operation as a command | 60 top-level commands | 72 | agreed | L | `surface-renames.md` |
| Markdown output for people | lists rendered as Markdown | `goals list`, `agent approvals`, `queue list`, `jobs`, `agent autopilot` print raw JSON | done (G13) | L | CLAUDE.md: every surface returns Markdown |
| the default server | `cli.server-url` = `localhost:8000` | same | present | L | a next CLI without settings talks to the live app: intended after the switch |

## 4. Speed at live density (warm medians of 5, same moment)

| read or write | live (master, agents on) | candidate (next) | note |
|---|---|---|---|
| source PUT / PATCH | – (not run on live) | 80–119 s (7 of 7) | G2 |
| `/api/agents/scheduler?limit=0` | 2 ms | 593 ms | page header (F12) |
| `/api/agents/runs?status=queued&status=running&limit=1` | 8 ms | 246 ms | page header (F12) |
| `/api/agents/approvals?state=open&limit=20` | 22 ms | 355 ms | page header (F12) |
| `/api/agents/approvals/digest` | 10 ms | 145 ms | page header (F12) |
| `/api/agents/autopilot` | 720 ms | 747 ms | page header (F12), slow on both |
| `/api/agents/stalls`, `/api/agents/autopilot/focus` | 450, 513 ms | 799, 731 ms | |
| `/api/queue/acquire?limit=5` | 126 ms | 312 ms | `limit` ignored (F9) |
| place search "san", "sant"; place card Rome | 29, 18, 9 ms | 26, 9, 5 ms | F6 not reproduced today; F8 (largest polity, 374 ms) stands |
| search, region histogram, places facet | 547, 4977, 4956 ms | 41, 96, 4 ms | next faster (live is busy) |
| corpus lint, one rule | 49 s | 37 s | F11 |

## 5. Gaps, in order

Size: S under a day, M one to three days, L more. Location is where the fix most likely goes.

| # | gap | kind | size | location |
|---|---|---|---|---|
| G1 | The secret vault plugins (KeePassXC, 1Password, Bitwarden) do not exist on next; the owner's scadu key is a KeePassXC reference with the vault enabled | missing, blocks the switch | M | a `modules/plugins/vaults` part (the `plugins-vaults` part is declared in `project/enforcement`), on the SPI's `SecretVault`; master's `plugin-vaults` is the specification |
| G2 | Every source PUT and PATCH takes 80–119 s on the copy (rename and delete under 1 s). While one runs, `pg_stat_activity` shows the gazetteer's geocode-candidates query (`PostgresGazetteerRepository.scala` l.985) issued back to back, each one fast on its indexes; the database is idle otherwise. Every enrich-source, compile and ingest write and every `put_source`/`patch_source` pays it | slow, blocks agents | M | the source write path in `modules/library` (what it runs after the write: formatting answer, placement or checks) and the geocode loop (`Geocoding.scala` l.107, `GazetteerService.geocodeCandidatesOf`); the cause is not established |
| G3 | Events ignore the source facets master honoured (`status`, `author`, `topic`, `goal`, bbox, publication years) on the list, geo, leads and the events tile layer, silently | different | M | the events filter in `modules/catalogue` and the library-implemented events-of-sources port |
| G4 | The `goal` filter (a goal's linked sources) is gone from sources, facets, histogram, findings, tiles, schedules and the shared filter, silently | different | S–M | the library filter SQL (a `goal_links` join), the wire filter, `/api/agents/schedules` |
| G5 | An event's citing articles are never filled | missing | S–M | `EventsControllers.scala:1005`, `PostgresEventRepository.scala:433`; a research-implemented port, wired in `server/Composition` |
| G6 | Unknown query parameters are accepted and ignored, so G3, G4 and the other dropped parameters (`sort` on articles, `since`/`until`/`subject` on jobs, `dryRun` on places fetch) give wrong answers without a word | different | S | the REST decoding in `modules/operations`/server routes: refuse an unknown parameter with Usage (owner decision: it changes every route) |
| G7 | `GET /api/ui/counters` (the header's board badges) is missing although §6 says the owners add it | missing | S | the work lists, approvals, goals and agents answer one count each; route in the server |
| G8 | The merged activity feed (jobs, runs, decisions, the week's problems) is still the interim `log` reading | server present (`GET /api/activity`, the `activity` tool and command, `domain.automation.activity`); the web's wiring follows on the Research port | M | the web's Research overview, Activity's Everything tab and the goal page's History card |
| G9 | Dashboard readouts dropped: autopilot (ingest cap, ingested today, backlog), manager spend and tokens today, backlog, runs in flight; digest goal plans waiting and held for a person; stalls by reason; scheduler strategies, pools, items for a person; models' chains and pipelines; quota cooldowns; doctor online; About's lease holder; job counts by kind | partly done (branch `fix-g9-readouts`): autopilot ingests, stalls by reason, scheduler strategies/pools/items for a person, models' pipelines and runs at once, quota metered, quota cooldowns (remembered across runs, branch `fix-model-cooldowns`), doctor online (present as `reach`), the lease holder and job counts by kind; open: manager spend/tokens/backlog and the digest's held plans (they wait for the speed lane's reads) | M | the automation answers (`modules/automation/surface`, `server/ServerAnswers`) |
| G10 | The page's configuration lacks `mapLanguage`, `baseMapSource`, `agentsEnabled`, `plugins` | different | S | `/api/config` answer; foundation web lane |
| G11 | Plugin settings are not listed on the Settings page and API | done (branch `fix-g11-plugin-settings`): the settings catalogue adds, at every read, the settings each found plugin declares in its own defaults (user plugins included, disabled ones too), through a port in util-settings-model (`Catalogue.Plugins`) the server implements over the live plugin set; they are typed (a switch, a number, a hidden reference) and checked on write like every other setting; the web's Plugins section shows one card per plugin, its switch first | S–M | `modules/util/settings/surface`: list each registered plugin's declared settings as master's `plugins` section |
| G12 | `research_state` is a flat list and counts unchecked acquisitions as the agents' (234/605 against master's 653/194) | done (branch `fix-g12-research-state`): grouped as master did, the owner's items by what to do and the agents' by when; the counts are not a bug: an item not checked under next's provider generation is the agents' on both, so they converge after next's first re-check pass (read again then) | S | group by the owner's action as master did; read again after the first re-check pass |
| G13 | CLI list commands print raw JSON | done (branch `fix-g13-cli-markdown`): the CLI's renderer list had 31 of the 55 rendered catalogues; it has them all, and a server test holds every command the server offers the CLI to a Markdown renderer | S–M | the generated CLI's renderers in `modules/cli` |
| G14 | Small surface faults: `run_status` needs `compare: []` for one run; F9 `queue_list`/`acquire_list` ignore `limit`; F10 coverage filter in master's names; the article answer's coverage lacks event leads; `provides` empty for AI plugins; `plugin api-jar` absent and the local `plugin` commands undocumented; cover upload by `mime` | done (branches `fix-f9-list-paging`, `fix-f10-coverage-filter`, `fix-g14-surface-faults`): `compare` is optional; F9 and F10 as the rehearsal says; the article answer's coverage has its event leads; AI providers list `ai-provider:<id>`; `plugin api-jar [--sources]` exists and the CLI reference lists the local `plugin` commands; `mime` was never used by master (it sniffed the bytes, as next does), so nothing to add | S each | the named operations |
| G15 | Page header reads 15–300× slower than master (scheduler, runs, approvals, digest; F12) | slow | S–M | the automation reads; an index or a narrower query each |
| G16 | F7 (place search with 1–2 letters, 2–14 s) and F8 (large polity card, 374 ms) | slow | S each | rehearsal recommendations stand |
| G17 | The schema read hides the personal and log tables | different | – | owner decision: propose a §6 row if intended |

Owner decisions needed: G6 (refuse unknown parameters everywhere), G17 (hide personal and log tables from the schema
and query), and whether G8's interim Activity may stay after the switch.

Not judged here: the web page (the port lanes), the installer and whole-bundle import (the rehearsal lists why), the
resume of in-flight runs on a live engine (agents off on the candidate), and writes to the settings file.

Setup note for the side-by-side session: the candidate's session profile has no base map (its `Basemap` store is
empty, `available: false`), so map comparisons show no background; next reads the same default directory as master
(`~/.cache/histmersion/basemap`), so the real switch keeps it.
