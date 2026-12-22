# M12: data and continuation plan (written 2026-12-22)

This plan is what M12 S1 executes on a restored copy of the live database, under the owner's bar of 2026-12-22
([roadmap](../roadmap.md) "What parity means", [plan §0](plan.md)): **no data is lost** and **research in flight
continues**. Identical answers are not required. The old equivalence gates (§4.2, §4.4, §4.5 of
[migration](../migration.md)) are replaced by this plan's two inventories and one check procedure (§5). §4.6
(cross-reading) and §4.7 (budgets) still apply as written in [plan §3](plan.md#3-s1-full-verification-protocol).

Audit base: `next` at `c3864879f3`. Branches read: `m9-s7b`, `m9-s8`, `m9-s9-snap` (M9's unmerged stack, S7b → S8 →
S9 in progress). Master: `origin/master` (`da330851a5`). Nothing was run for this plan; no database, live or
restored, was opened. Live counts quoted below come from ledgers already in the repository.

States used throughout:

- **ready**: on `next` now, with the check named;
- **branch**: implemented on an unmerged branch (named); ready once it lands;
- **missing**: not found on `next` or on any branch; the owning slice is named.

## 1. Data inventory: tables

The schema is adopted unchanged: V109–V116 are byte-identical copies under
`modules/util/database/infra/src/main/resources/db/migration/`, and V117 (index-only) is
`modules/library/infra/src/main/resources/db/migration/V117__library_placed_finding_indexes.sql`. V109 creates 92 tables,
and V112 drops `acquire_checks` after copying its rows into `acquire_attempts`. So the live V116 database has **91 user
tables**, plus `flyway_schema_history` and PostGIS's `spatial_ref_sys`. That is the 93 tables M8 §70 counted.

**Next reads every table in place. No table needs a schema conversion.** The only one-time row change is the span
correction (§3). Rows change in other ways at the first start, either as accepted §6 behaviour or as start-time
reconciliation. Those changes are named in the last column, and nothing outside them may change.

Check codes used in the last column:

- **K**: row count and an order-free digest of every row equal the pre-start snapshot of the same copy, and the old
  copy's (the M8 §70 method: count plus `md5(string_agg(md5(t::text), '' ORDER BY md5(t::text)))`).
- **K′**: K, except for the listed expected changes. Each change is checked by its own query.
- **D**: every row decodes through next's stored types (the data check), with zero refusals.
- **S**: a sample is read through next's public operation (named), and its key fields equal the old app's answer.
- **gap**: next has no reader for the whole row. D cannot be shown until the named slice lands.

### 1.1 Library (`modules/library/infra`)

| table | next reader | read unchanged? | read-back check |
|---|---|---|---|
| `sources` | `PostgresSourceRepository` (`sources/stored/SourceRow`, `calibre_id` included) | yes | K, D, S: `GET /api/sources/{citekey}` for 15 sampled citekeys |
| `source_aliases`, `source_identifiers` | `PostgresSourceRepository`, `PostgresSourceExchange` | yes | K, D; S: an old citekey resolves (`/api/resolve`) |
| `source_chunks` | `PostgresSearchRepository`, `PostgresPassageSource` | yes | K, D; S: `/api/search?q=` with 10 sampled terms returns hits |
| `findings`, `finding_places`, `edges`, `unresolved_edges` | source/finding/edge repositories, `PlaceQueries` | yes (V117 adds two indexes) | K, D; S: `/api/sources/{c}` findings and `/api/neighbors` |
| `assessments`, `retraction_watch` | `PostgresAssessmentRepository` | yes | K, D |
| `source_candidates`, `candidate_watches` | `PostgresCandidateRepository`, `stored/WatchRow` | yes | K, D; S: goal candidates list; watermarks equal |
| `acquire_attempts` | `PostgresAttemptRepository` (`AttemptRow`) | yes | K, D (its `legacy` rows from V112 included) |
| `upstream_quota` | `PostgresUpstreamQuotaRepository` | yes | K′: a start may stamp its time column (§70 saw one timestamp) |

### 1.2 Research (`modules/research/infra`)

| table | next reader | read unchanged? | read-back check |
|---|---|---|---|
| `articles` | `PostgresArticleRepository` (`ArticleRow`, `CoverageStored`) | yes, after the span correction (1 row) | K′ (the corrected row), D, S: `/api/articles/{slug}` for 15 slugs |
| `article_aliases`, `article_links`, `article_versions`, `article_critique_reasons` | `PostgresArticleRepository`, `PostgresArticleExchange` | yes | K, D; S: article versions list |
| `review_ledgers` | `review/PostgresLedgerRepository` | yes | K, D (every `ledger` jsonb); S: the review state of every article with a ledger |

### 1.3 Catalogue (`modules/catalogue/infra`)

| table | next reader | read unchanged? | read-back check |
|---|---|---|---|
| `places`, `place_footprints`, `place_names`, `place_relations` | `PlaceQueries`, `PlaceWriteQueries`, `PostgresGazetteerRepository` | yes, after the span correction (19 + 19 + 3 + 6 rows) | K′ (corrected rows only), D, S: 10 place cards |
| `place_aliases`, `place_descriptions`, `place_links`, `place_overrides`, `place_removals`, `place_types` | as above | yes | K, D |
| `gazetteer_sources`, `land`, `seed_versions` | `PostgresGazetteerRepository`, `PostgresPeriodRepository` | yes | K |
| `periods` | `PostgresPeriodRepository` | yes, after the span correction (2 rows) | K′, D, S: `/api/periods` answers 200 |
| `events`, `event_aliases`, `event_catalogue`, `event_datings`, `event_edges`, `event_participants`, `corrections` | `PostgresEventRepository`, `PostgresEventExchange`, `PostgresCatalogueAuxiliary` | yes | K, D, S: 10 event cards |
| `event_import_parts` | `PostgresEventImportRepository` | yes (a per-part progress record of an import) | K |
| `event_link_candidates`, `event_link_checks` | `PostgresEventLinkRepository` | yes | K, D |
| `attestations` | `AttestationRow`, `PostgresAttestationRepository` | yes | K, D |
| `site_undated_cells`, `site_undated_build` | `UndatedSiteRepo` | derived cache | K′: next's once-a-second upkeep writes its `site_undated_build` row (§6 accepted) |
| `map_changes` | `TileRepo`, `UndatedSiteRepo` | derived | K′: the upkeep compacts each group's rows into one (§6 accepted). The check is that each group's summed weight is equal |

### 1.4 Media (`modules/media/infra`)

| table | next reader | read unchanged? | read-back check |
|---|---|---|---|
| `assets` (bytea, 6.1 GB) | `AssetRepo` | yes | K (with `md5(data)` per row, not `t::text`), D; S: 10 figures through IIIF, decoded extent equal |
| `asset_links`, `media_links`, `media_checks` | `AssetLinkRepo`, `CardRepo`, `ImportRepo`, `CoverCandidateStore` | yes | K, D |

### 1.5 Personal (`modules/personal/infra`)

| table | next reader | read unchanged? | read-back check |
|---|---|---|---|
| `bookmarks`, `notes`, `read_marks`, `ui_seen` | `PostgresBookmarkRepository`, `PostgresReadMarkRepository`, `PostgresSeenRepository`, notes | yes | K, D; S: `/api/bookmarks`, notes, reading |

### 1.6 Automation (`modules/automation/infra`, `modules/util/jobs/infra`)

| table | next reader | read unchanged? | read-back check |
|---|---|---|---|
| `goals`, `goal_aliases`, `goal_links` | `PostgresGoalRepository` (`GoalRecordRow`, `StoredGoal`) | yes | K, D, S: `/api/goals` and each goal's view |
| `goal_schedules` | `PostgresGoalRepository` | yes (read and shown). Firing them is **missing**: S11/S12 | K, D |
| `queue_items` (acquire, tasks, log) | `PostgresQueueRepository`, `PostgresQueueItemRepository`, `PostgresOpenWorkRepository` | yes | K, D, S: the three lists' open counts and 10 items each |
| `agent_state` | `PostgresAgentStateRepository` | yes | K, D (free JSON by contract), S: `/api/agent-state` |
| `agent_role_chains`, `agent_role_fallthrough`, `agent_allowances` | `PostgresModelSettingsRepository` (`StoredLimit`) | yes | K, D, S: `agent models` |
| `plan_pools`, `plan_quota_readings`, `plan_quota_refreshes` | `PostgresPlanPoolRepository` | yes | K′: a start with plan reading enabled may add readings and refreshes. S1 runs with plan reads off, so K applies |
| `agent_leases` | `PostgresLeaseRepository` | the old holder's row is taken over after it expires | K′: one row's `owner`/`until` change at next's first lease |
| `jobs`, one-piece kinds | `PostgresJobRepository`, `stored/JobTable` | yes | K′: at start every `queued`/`running` row of a controlled kind becomes `failed` with entry `Run/Interrupted` (`Composition.scala:587` `recoverKinds`, `ingest/Worker.scala:89`). Master's `JobRepo.failInterrupted` does the same, including `paused` rows |
| `jobs`, `kind = 'agent'` (runs) | on next: counted apart (`JobTable.Report.runs`). **branch**: `PostgresRunJobRepository`/`RunJobRow` on `m9-s7b` | yes (§14.12 of the M9 ledger keeps every adopted column) | K′: `running` → `paused`, error `interrupted`, `resume_at` set for automatic origins (§2.1). D on the branch only |
| `agent_steps` | on next: spend and snapshot reads (`PostgresSpendHistory`, `PostgresSubjectRepository`). **branch**: `PostgresStepRepository`/`AttemptRow` (21 columns) | yes | K; D on the branch only (former-problem and checkpoint golden reads still open, M9 §14) |
| `agent_messages` (0.8 GB) | **branch**: `PostgresStepRepository` (`TraceRow`) | yes | K; D on the branch only. Pruning is a risk (§4, item 3) |
| `approvals` | on next: open-work counts. **branch**: `PostgresApprovalRepository`, `StoredProposals` on `m9-s8` | yes | K, D on the branch (all seven proposal kinds) |
| `agent_managers` | on next: a goal's watcher config only (`stored/GoalWatch`). Full: **missing**, S11 | yes | K; D of `config`/`cursor` **gap** (S11) |
| `manager_items`, `manager_events` | on next: counts (`PostgresSubjectRepository`). Full: **missing**, S11 | yes | K; D of `hold`/`state` **gap** (S11) |
| `manager_hints`, `manager_hint_uses` | none (listed for backup/bundle carriage in `AutomationProtocol`) | yes, carried | K; D **gap** (S11) |
| `goal_focus` | none (carriage only) | yes, carried | K; D **gap** (S12) |
| `agent_autopilot` | on next: `enabled` and `drain_since` only. Full: **missing**, S13 | yes | K; D **gap** (S13) |

### 1.7 Supporting areas (`modules/util/*/infra`)

| table | next reader | read unchanged? | read-back check |
|---|---|---|---|
| `merges`, `merge_decisions`, `merge_ledger`, `merge_sessions` | `PostgresHistoryRepository`, `PostgresSessionRepository`, `StoredApplyJournal` | yes. Next writes absent optionals where master wrote `null` (§6 accepted). Both apps read either form | K, D, S: `/api/merges` and each open session's resolutions |
| `instance`, `uid_aliases`, `tombstones`, `alias_tombstones` | `PostgresOriginRepository`, `PostgresAliasHistory`, `IdentityTables` | yes; the instance id is unchanged | K, D; S: `/api/instance` id equal |
| `log_events`, `log_counts`, `log_writes` | `PostgresLogRepository`, `stored/StoredEvent` (it has its own `unreadable` check) | yes | K′: new rows only, from next's own requests. Every pre-start row is unchanged (compare `WHERE at < start`) |
| `flyway_schema_history` | Flyway | yes | K′: exactly one new row, version 117, success |
| `spatial_ref_sys` | PostGIS | yes | K |

**Data check (§3 of migration).** The `histmersion-server --data-check` command does not exist on next.
`histmersionServer.scala:28` accepts only `--self-check` and `--correct-spans`, and `scripts/dev/data-check.sh` only
compares the schema. So S1's `data-check` adapter has to assemble the D column from each owner's read. For the rows
marked **gap**, D is open until S7 (`agent_messages`, the full `agent_steps`, runs), S8 (`approvals`), S11 (managers,
items, hints), S12 (`goal_focus`) and S13 (`agent_autopilot`) land. §4 lists this as a gap.

## 2. Data inventory: file-backed stores

Next mounts the stores in `server/Serving.scala:441–485`, and reports them through `server/data/InstalledStores.scala`
(the `Location` enum in `util/storage/model/.../Location.scala` keeps master's names). Master resolves them in
`server/StorageLocations.scala` and `server/Supervisor.scala` (the runtime layout).

**Check codes.** **M** is a file manifest (relative path, size, SHA-256) of the store, taken before next starts and
again after the S1 run. Every pre-existing file must still be there with the same bytes, apart from the expected
changes listed. **A** means About's storage figures for the store are equal between the two apps on the same directory
(next lists never-written stores as existing with 0 files: §6 accepted).

| store (`Location`) | master's path (bundled runtime) | next's owner and reader | unchanged? | read-back check |
|---|---|---|---|---|
| `DatabaseCluster` | `<data>/pg` | server runtime supervision (M1) on the bundled PostgreSQL. Next pins `postgresql = "18.*"` and `postgis = "3.6.*"` (`runtime/postgres/pixi.toml`), as master does | yes, the same cluster | `PG_VERSION` equals the bundle's major version; `postgis_full_version()` is no older than master's |
| `IngestOriginals` | `<data>/uploads` (`Supervisor.scala:41,199`); `converter.spool-dir` without the runtime | library ingest, `StoredOriginals` (`Serving.scala:441`, the same rule) | yes | M, A; S: `reocr` of three sampled sources finds its original |
| `Spool` (fetched copies waiting for ingest) | `acquire.spool-dir`, default `java.io.tmpdir` | `StoredOriginals.acquired` (`Serving.scala:445`) | yes. The default lives in a temporary directory: §4, item 6 | M; the census lists every copy no ingest has taken yet |
| `Backups` | `<data>/backups` | `BackupWiring` (default `local.data / "backups"`, `Serving.scala:621`) | yes; next restores master's backups (M8 §70) | M (every old backup is still there, unless the retention setting says otherwise); S: `/api/backups` lists them all |
| `Bundles` (+ merge resolution files) | `<data>/bundles` | `BundleWiring` | yes; next imports master's bundles (M8 §70, §71) | M; S: one dry-run import of the newest kept bundle |
| `Basemap` (PMTiles, sea tiles) | `basemap.dir`, default `$XDG_CACHE_HOME/histmersion/basemap` | `BasemapMounts` | yes (M6 S5) | M; S: `/api/basemap` status, one tile per layer |
| `GazetteerExtracts`, `GazetteerFolder`, `GazetteerDrop`, `GazetteerSeed` | `GazetteerPaths` (cache, legacy, `lpf`, `init.data-dir/places`) | `GazetteerMounts` | yes; next creates the empty `gazetteer/` and `gazetteer/lpf/` folders (§6 accepted) | M; an import never removes a drop-folder file |
| `CorpusFolder` (Markdown mirror) | `corpus.dir` | M8 S10 mirror | yes | M; S: `histmersion export` to a scratch copy equals the old app's |
| `Logs` (JSON lines, rolling, 1 GB cap) | `<data>/logs/structured` (`Deps.scala:113`) | `LogConfig.recording`, `JournalFiles` (`Serving.scala:450`) | yes; the same format | M′: older files unchanged; new lines only appended or rolled |
| `AgentHomes` (generated trees) | `agents.runtimes.dir`, default `<data>/agents` | the agent generator (`generateAgentTrees`, `Composition.scala:603`) | regenerated at start; only generated files change | M′: only the generator's own manifest entries change |
| `CodexSessions` (CODEX_HOME: login, config, sessions) | `agents.providers.codex.home`, default `<runtimes>/codex/home` | `CodexHome` retention (S5) | yes. `auth.json`, `config.toml` and profiles are never touched | M′: `auth.json`, `config.toml`, profiles byte-equal; sessions removed only past the retention age, which equals master's |
| `UserConfig` (`histmersion.conf`, `.bak`) + the LaunchAgent's `EnvironmentVariables` | `HISTMERSION_CONFIG` / `XDG_CONFIG_HOME` | config layers (fixed in M8 §71 to read the same variables); installer M11 S5 (ADR 0006) | yes; 703 keys possible, and next adds keys (§6) without renaming any | the file is byte-equal after install. Next's `--self-check` on the real file accepts every key. Every effective value on the settings page equals the old app's |
| `Plugins` (+ `plugins/lib`), `RelinkKit` | `<data>/plugins`, `<home>/kit` | the plugin host; the relink kit is M11 S3 (**missing**) | first-party plugins ship with next. **The owner's own plugins must be rebuilt** against next's SPI (M11 §2.6) | M (no jar deleted); every user plugin is listed, and either loads or is refused by name |
| `Install`, `Converter`, `Postgres`, `PostgresTools`, `Toolchain` | `<home>/…`, `<data>/toolchain` | the installer | replaced by next's bundle; the old bundle is kept for rollback | the old bundle starts after rollback (plan §4) |
| CLI settings (`Credentials`) | the CLI's settings directory | `cli/UserSettings.scala:75` | yes | the CLI reaches the server with the existing settings |
| Calibre library (external) | `histmersion.collections.calibre.*` + `sources.calibre_id` | `plugins/calibre`; `SourceRow.calibre_id` | the column is unchanged, and the library is never written without a push | S: the collection status lists the same linked sources |
| research workspace (`CLAUDE.md`, skills, hooks, `.mcp.json`) | owner's workspace | not app data | updated in the cut-over commit for §6 names (plan §4 step 7) | outside S1 |

## 3. One-time cut-over conversions

Only these change stored data at the cut-over. Each one names its check.

1. **Span correction (D5).** `histmersion-server --correct-spans` (`util/database/infra/.../SpanCorrection.scala`,
   `server/SpanCorrecting.scala`). On the 2026-12-19 copy it changed 50 rows: 1 `articles`, 2 `periods`, 19 `places`,
   19 `place_footprints`, 3 `place_names` and 6 `place_relations` (M8 §71). Check: before it, the four reads answer 409
   `UncorrectedSpan`. Afterwards, exactly the reported rows differ from the snapshot, with one `Written` event each, and
   a second run changes 0 rows. **ready.**
2. **V117** (two indexes, no row change). Check: `flyway_schema_history` gains only 117, and the schema diff against a
   fresh V109–V116 is exactly the two indexes. **ready.**
3. **Start-time reconciliation of unfinished one-piece jobs.** At its first start, next fails every `queued`/`running`
   row of a controlled kind with `Run/Interrupted` (`Composition.recoverKinds`, `Worker.recover`). Master does the same
   on every restart, and also fails `paused` rows (`JobRepo.failInterrupted`). This is not a format change, but it does
   end in-flight work. Mitigation: drain before stopping (cut-over step 4). Check: the census (§5 step 2) before and
   after. **ready** (but see §4, item 1, on `paused` rows).
4. **Reconciliation of runs left `running`.** They become `paused` with `interrupted`, and automatic origins get
   `resume_at = now + interrupted-resume-minutes`. This is master's `Engine.reconcile` (`Engine.scala:297–331`) and
   next's `Engine.reconcile` on `m9-s9-snap`. **branch.**
5. **Legacy `goal_schedules` → a goal's paused watcher.** Master's supervisor converts them on each tick
   (`ManagerSupervisor.scala:245` `migrateSchedules`; `SchedulerRunSuite` "migration: … logged, once"). The live
   database may still hold unconverted rows. Next must either run the same conversion once (M9 S11's plan says it does)
   or show that the census finds zero rows. **missing** (S11).
6. **Master's bundles and backups.** Next imports and restores them once. Next's own bundles stay at
   `schemaVersion` 116 while V117 is the only migration. No file is rewritten. **ready** (M8 §70, §71).
7. **The owner's plugins.** Rebuild them against next's SPI (M11 §2.6, S3/S4). Nothing in the database changes.
   **missing** (M11 S3/S4).

No other conversion is allowed. In particular, next must not rewrite stored JSON on read. Its strict decoders refuse a
value rather than drop keys (ADR 0026), so an unreadable row is a refusal, never a loss.

## 4. Continuation inventory

"Continues" means: after next starts on the restored copy, the item is in the same state as it would be after
master's own restart, and the next action that master would take happens on next. Each item has a check that runs on
the restored copy (§5, step 8).

| # | in-flight work (tables) | what "continues" means | slice | state on next | check on the restored copy |
|---|---|---|---|---|---|
| C1 | queued runs (`jobs` agent, `queued`) | dispatched by the worker in creation order, within pool width | M9 S7 | **branch** (`m9-s7b`, §14.9, `Engine`, `DurableWorker`). Only registered programs dispatch; unregistered pipelines stay queued, untouched | after start, each queued run with a registered pipeline reaches `running` with the scripted provider. The rest keep `queued` with their row unchanged |
| C2 | runs left `running` at the stop | paused `interrupted`; automatic ones resume by themselves at `resume_at`, a person's wait | M9 S7 | **branch** (`Engine.reconcile`, `resumeDue`) | every census `running` run is `paused` after start. Automatic origins (`scheduler`, `run`, `ingest`, `manager`) have `resume_at` = start + setting; with a fake or advanced clock they requeue |
| C3 | runs paused by a person or a stop | stay paused; resume or cancel by the person | M9 S7 | **branch** (run surfaces §14.20) | `POST` resume on two sampled paused runs: `queued`, then `running` |
| C4 | runs paused on an allowance (`resume_at`) | requeued once the window frees | M9 S7/S6 | **branch** (`resumeDue`, §14.35 budget recovery from attempts) | a run with a past `resume_at` requeues on the first tick; one with a future `resume_at` does not |
| C5 | runs paused on a plan pool (`plan-quota`) | re-picked when the pool's hold releases (master's `resumeFreed`/`pausedWaiting`) | M9 S6/S7 | **missing**: no equivalent of master's `resumeFreed` was found on `m9-s9-snap` | a pool-paused run with the hold released requeues without a person |
| C6 | steps, checkpoints, attempts (`agent_steps`, `agent_messages`) | a resumed run replays each finished checkpoint without calling the model again, and continues at the first unfinished step with its saved attempt count | M9 S7 | **branch** (`verified/lifecycle/Replay`, §14.27–§14.29). Two conditions are not yet proved on master's real rows: the checkpoint **names** and output shapes master wrote for each pipeline, and `pipeline_version`. A stored version that differs from the registered one fails the run (`PipelineChanged`, §14.37) | for every census run, `pipeline`/`pipeline_version` match a registered program, and every finished checkpoint decodes (golden reads of master's rows). Resume one run per pipeline: provider calls = unfinished steps only; finished attempts' rows unchanged |
| C7 | runs waiting for an approval (`jobs` `waiting` + `approvals` open with `job_id`) | the decision, even one made before the wait, resumes the run at the step after it | M9 S8 + the workflow (S9/S10) | **branch**: S8 (`m9-s8`, §15.1: run recovery through `forStep`); goal-plan (S9, `m9-s9-snap`). **missing**: review-article and compile-article continuations (S10) | decide one sampled approval per kind that has a waiting run: the run goes `queued` → next step. The other waiting runs keep their state |
| C8 | open approvals (`approvals` with open status; 201 on the 2026-12-04 copy, M4 §6) | decidable. The effect runs once, atomically (Q7) | M9 S8 | **branch** for `status-change`, `edge`, `article-filter` and `goal-plan`. **missing**: the `article-publish` effect (S10), and `article-plan` and `hint-effect` consumption (S11). Today the decision is recorded but nothing consumes it | list count = census count, by kind; approve one and reject one of each ready kind; the owner rows change once |
| C9 | approval digest and automatic decisions (`agent_autopilot.last_digest_at`) | the UTC day's digest fires once; decide-by dates are kept (#72, #148) | M9 S13 | **missing** (pure partition on `m9-s8`; unattended activation disabled) | no second digest on the same UTC day; decide-by dates are unchanged |
| C10 | managers (`agent_managers` state, cursor, `next_tick_at`) | active managers keep ticking from their cursor; paused ones stay paused | M9 S11 | **missing** | every active manager ticks at its `next_tick_at` and its cursor advances; paused ones stay untouched |
| C11 | manager items (`manager_items`: status, attempts, failures, `not_before`, `run_id`) | an item with a live run follows that run; a lost run is requeued once (master's `ManagerRepo.requeue`); retries back off as before | M9 S11 | **missing** | items whose `run_id` is still a run keep it; an orphan is requeued once with master's outcome text; `not_before` is respected |
| C12 | holds (`manager_items.hold`: date, source, approval) | held items stay held until their condition clears | M9 S11 | **missing** | the census holds are still held after start; clearing one releases exactly that item |
| C13 | hints (`manager_hints`, `manager_hint_uses`) | standing hints stay in force; one-shot hints used once retire | M9 S11 | **missing** | no hint is retired by the start; a one-shot hint is used at most once |
| C14 | cron and goal schedules (`agent_managers.cron`/`next_tick_at`, `goal_schedules`) | due ones fire once (UTC, OR-day semantics); missed ones fire once, not once per missed slot | M9 S11/S12 | **missing** (rows read and shown on next) | with the clock past `next_tick_at`, each fires exactly once; legacy `goal_schedules` are converted per §3 item 5 |
| C15 | scheduler (`agent_autopilot.scheduler_strategy`, the starts it admits) | the same strategy and limits; a tick never blocks reads | M9 S12 | **missing** | strategy read back equal; a dry tick writes nothing |
| C16 | focus (`goal_focus`) | the active and pinned goals keep their priority and `since` | M9 S12 | **missing** (no reader) | focus list equals the census |
| C17 | autopilot (`agent_autopilot`: enabled, paused kinds, drain, `last_*_at`) | the same switch, paused kinds and drain state; housework cadences continue from `last_*_at` | M9 S13 | **missing** (only `enabled` and `drain_since` read) | `histmersion state` shows the same switch, mode and drain; no housework runs earlier than its last time plus its cadence |
| C18 | ingest backlog (watchers' picks past the daily cap, in `manager_items`/`manager_events`) | drained first under the shared daily cap; legal fetch only | M9 S13 | **missing** (counted only) | backlog count equal; a day's drain takes backlog items before new ones |
| C19 | work lists (`queue_items` acquire/tasks/log) | open items stay open with notes, priority and creator; the log keeps its days | M8 S5e, M9 S2 | **ready** (`QueueService`, `PostgresQueueRepository`) | each list's open count and 10 items per list equal; one task closed and one added |
| C20 | goals (`goals`, links, plans) | status, links and plan unchanged; status history starts with V118 after the window (§6) | M9 S2 | **ready** | `/api/goals` equal; a goal view for each active goal |
| C21 | agents' scratch state (`agent_state`) | values readable and writable by agents | M9 S2 | **ready** | every key reads back; one write and delete |
| C22 | reviews in progress (`review_ledgers`, review runs, the review manager kind) | the ledger is read; an article in review continues to its next round | M5 R10 (ledger), M9 S10/S11 (continuation) | ledger **ready**; continuation **missing** (S10 review-article, S11 review kind) | each ledger's round and verdicts read equal; a waiting or paused review run resumes at its next round (after S10) |
| C23 | acquisition list and its attempts (`queue_items` acquire, `acquire_attempts`) | open items keep their history; a person's `ingest` of one continues | M4 A4 | **ready** | open count equal; the attempts per item are equal |
| C24 | acquire re-check job (`jobs` `acquire_recheck` with its checkpoint in `detail`) | resumes from its checkpoint | M4/M8 S13 | **ready** (`Rechecking.recover`, `Composition.scala:589`) | a census re-check job resumes from its checkpoint, not from the start |
| C25 | candidate watches (`candidate_watches` watermarks) | the next sweep starts from the watermark | M4 A4 (read), M9 S11 (the watch kind that fires sweeps) | read **ready**; firing **missing** | watermarks equal; a manual sweep starts at the watermark |
| C26 | acquisition-sweep and enrich-source runs (library workflows) | as C1–C7 for those pipelines | M9 S9 | **branch** partly: `currency-check` and `plan-goal` on `m9-s9-snap`, enrich-source being built. **missing**: acquisition-sweep and the ingest hook | as C6, for each library pipeline in the census |
| C27 | fetched copies in the spool | ingested by the next person ingest or backlog drain | M4 W6, M9 S13 (backlog) | ingest **ready**; backlog **missing** | every spooled file is either ingested or still listed |
| C28 | ingest/OCR jobs (`ingest`, `reocr`) | failed `interrupted` at start (as master). The original stays, so `reocr` re-runs it | M4 W6 | **ready** | each census job is `failed` with `Run/Interrupted`; its original exists; one `reocr` succeeds through the stub converter |
| C29 | media imports and covers (`media-import`, `media-covers`, `media_checks`) | failed `interrupted`; a new run skips what `media_checks` marks done | M7 S7 | **ready** | each census job is failed. A rerun with replayed HTTP does not re-fetch checked records |
| C30 | catalogue jobs (`events-import` + `event_import_parts`, `events-candidates`, `events-rederive`, `places-fetch`, `places-hierarchy`, `site-types`, `basemap-fetch`) | failed `interrupted`; a rerun skips the parts already done | M6, M8 S13 | **ready** | `event_import_parts` unchanged; a rerun (replayed upstream) does not re-fetch finished parts |
| C31 | merges (`merge_sessions` + resolutions, `merge-apply` jobs, `merges`) | an open session keeps its resolutions; an interrupted apply fails, and re-planning and applying again is safe (apply → replan = zero) | M8 S7/S9 | **ready** (`MergeApplyRuns.interrupted`) | every session's resolutions read equal; replan of one session gives the same questions |
| C32 | init, vacuum and backup jobs | failed `interrupted`; runnable again | M8 | **ready** | census jobs failed; one backup succeeds |
| C33 | the structured log (`log_events`, `log_counts`, `log_writes`, JSON-line files) | old events readable; new events append under the same kinds | util.log | **ready** (the activity list itself is **missing**: M9 S2) | every pre-start row reads (`StoredEvent.Row.unreadable` empty); counts per kind and day equal for days before the start |
| C34 | model settings, allowances, plan pools (`agent_role_*`, `agent_allowances`, `plan_*`) | the same chains and limits; window spending recovered from attempts; a stale reading cannot clear a hold | M9 S6 (+ S7 recovery) | settings **ready**; spending recovery **branch** (§14.35) | `agent models` equal; today's and this month's spend equal to the old app's |
| C35 | lease (`agent_leases`) | next takes over after the old holder's expiry, and never while it is live | M9 S7 | **ready** (`LeaseService` on next) | the first lease comes no earlier than the stored `until` |
| C36 | generated agent trees and Codex sessions | regenerated, with the login and sessions kept | M9 S3/S5 | **ready** (generator), Codex retention on S5's branch | the M′ check in §2 |
| C37 | board seen-marks (`ui_seen`) | the board's "new since" counters do not reset | M8, M9 S2 counters (**missing**) | marks **ready**; counters **missing** | marks equal; counters equal once S2's counters land |

### 4.1 Gaps, with the slice that owns each

1. **M9 S7 lands** (`m9-s7b`): C1–C4, C6 and C35's dispatch. It also needs **golden reads of master's live checkpoints**
   and step names per pipeline, and a decision for runs whose `pipeline_version` differs from next's. Today such a run
   fails with `PipelineChanged` (§4 risks, item 2).
2. **M9 S6/S7: plan-pool resume (C5)**, master's `resumeFreed`. Not found on any branch.
3. **M9 S8 lands** (`m9-s8`): C7 and C8 for the four ready kinds.
4. **M9 S9 rest**: enrich-source, acquisition-sweep and the ingest hook (C26).
5. **M9 S10**: review-article, compile-article, infer-filter and propose-articles continuations, and the
   `article-publish` effect (C7, C8, C22).
6. **M9 S11**: managers, items, holds, hints, retries, cron, the legacy `goal_schedules` conversion, the watch kind's
   sweeps, and the consumption of `article-plan`/`hint-effect` (C8, C10–C14, C25). This also closes the D gap of
   `agent_managers`, `manager_items` and `manager_hints`.
7. **M9 S12**: the scheduler and focus (C15, C16); the D gap of `goal_focus`.
8. **M9 S13**: autopilot, digest, automatic decisions and the ingest backlog (C9, C17, C18, C27); the D gap of
   `agent_autopilot`.
9. **M9 S2 rest**: the activity list and the board counters (C33, C37).
10. **M12 S1 / M8: the `data-check` adapter.** One read of every row of every table through the owners' stored types,
    with the **gap** rows filled in as their slices land. No `--data-check` command exists (§1).
11. **M11 S3/S4/§2.6**: the relink kit, rebuilding the owner's plugins, and the installer keeping the config and
    environment (§2, §3 item 7).

### 4.2 What could lose data or in-flight work

1. **Paused one-piece jobs.** Master's restart fails `queued`, `running` **and `paused`** one-piece jobs. Next fails
   `queued` and `running` (`PostgresJobRepository.unfinished`), so a `paused` row stays paused with nobody to resume it.
   That is not a loss, but the work sits idle. S1 counts them; the owner decides whether next should match master.
2. **Runs that next cannot resume.** An unregistered pipeline is left queued (safe). A **version mismatch fails the
   run** (§14.37). Running next before S10 registers review-article would therefore end master's waiting and paused
   reviews. Rule for the cut-over: no census run may have a pipeline that is missing or mismatched. Otherwise the
   cut-over waits for that slice.
3. **Trace and session pruning.** Next prunes run traces (`RunRetention`, §14.38) and Codex sessions (`CodexRetention`)
   by its settings. If a default is shorter than master's, the first start deletes `agent_messages` rows or session
   files that master would have kept. Check: next's defaults equal master's, and the M′ manifests (§2).
4. **Log and backup retention.** The same question applies to `log_events` pruning and the backup directory's keep
   count. Check that the defaults are equal, and that no pre-start log row or backup file disappears in S1.
5. **Agent-tree pruning.** The generator removes files it no longer generates. It must never touch `auth.json`,
   `config.toml`, profiles or sessions. That is the M′ check on `CodexSessions`.
6. **The acquire spool in a temporary directory.** With `acquire.spool-dir` unset, fetched copies sit in
   `java.io.tmpdir`, and a reboot during the cut-over loses them. Check the live config. If it is unset, drain the spool
   (ingest or let the backlog take it) before the stop.
7. **User plugins.** A plugin built against master's SPI will not load in next. Its settings and data stay, but its
   function is gone until it is rebuilt (M11 §2.6).
8. **Strict decoders on rows nobody reads yet.** The **gap** rows (§1.6) are carried by backup and bundle, but not
   decoded. A malformed value there surfaces only when S11–S13 land, after the cut-over if they land late. The cut-over
   should wait for D on every table.

## 5. Check procedure for M12 S1 on a restored copy

This runs through the existing runners (`scripts/dev/m12/rehearse.sh`, `rollback-rehearse.sh`; plan §3). Their adapter
set (`scripts/dev/m12/rehearsal.py:21`) should gain two adapters: `stores` (§2's M and A) and `continuation` (§4's
checks). Under the 2026-12-22 bar, the `oracles`, `reads` and `writes` adapters are reduced to the S samples above.
Port 55473, `*_test` names, and scratch under `target/` only. Nothing is committed from the copy.

1. **Stage.** The V116 backup (record its SHA-256), master's bundle at the pinned commit, next's candidate bundle, and
   scratch copies of every §2 store whose check is M. Leave the cluster out (the restore replaces it). Copy the owner's
   `histmersion.conf`. In both copies, set the AI providers to the scripted `hello-ai` fixture, turn upstream fetching
   off or route it to replayed HTTP, turn plan reads off, and set a fake clock where a check needs one. Check free disk
   (≥ 10 GiB left after both restores).
2. **Restore and take a census.** Restore into `m12_old_test` and `m12_next_test`. On both, before any server starts,
   record:
   - per table: the count and the order-free digest (K). For `assets`, digest `md5(data)`;
   - the store manifests (M);
   - the in-flight census, which the queries below save as CSV:
     - `SELECT kind, status, count(*) FROM jobs GROUP BY 1, 2`
     - `SELECT id, pipeline, pipeline_version, status, origin, resume_at, goal_slug, manager_id FROM jobs WHERE kind = 'agent' AND status NOT IN ('done', 'failed', 'cancelled')`
     - `SELECT job_id, seq, max(attempt), bool_or(status = 'done') FROM agent_steps WHERE job_id IN (<those runs>) GROUP BY 1, 2`
     - `SELECT kind, status, count(*) FROM approvals GROUP BY 1, 2`
     - `SELECT kind, state, cron, next_tick_at FROM agent_managers`
     - `SELECT manager_id, status, count(*), count(hold), min(not_before) FROM manager_items GROUP BY 1, 2`
     - `SELECT count(*) FILTER (WHERE retired_at IS NULL), count(*) FILTER (WHERE standing) FROM manager_hints`
     - `SELECT * FROM goal_schedules`, `goal_focus`, `agent_autopilot`
     - `SELECT list, status, count(*) FROM queue_items GROUP BY 1, 2`
     - `SELECT bundle, updated_at FROM merge_sessions`
     - `SELECT * FROM agent_leases`
     - the spool's file list
3. **Data check, before.** Run the `data-check` adapter (read-only role) on `m12_next_test`. Zero refusals except the
   D5 spans, which must be exactly the 50 kinds of row in §3 item 1, and the **gap** rows, which must be listed as
   unread rather than passed.
4. **Correct the spans.** `histmersion-server --correct-spans` on `m12_next_test`. Compare with the snapshot: only the
   reported rows differ, there is one `Written` event per row, and a rerun changes 0.
5. **Start both apps.** Old on `m12_old_test`, next on `m12_next_test` (Flyway adds 117 only), each with its own
   scratch stores and ports. Wait for the first lease and one worker tick.
6. **Compare with the census.** Recompute K. Every table equals its pre-start digest except the K′ tables, and each K′
   change matches its rule in §1: corrected spans; `flyway_schema_history` +117; `jobs` reconciliation per §3 items 3
   and 4, compared row by row with the old app's own restart on `m12_old_test`; `agent_leases`; the `map_changes`
   weights; the `site_undated_build` row; `upstream_quota` timestamps; log rows only after the start. Any other
   difference fails.
7. **Data check, after.** Run `data-check` again on `m12_next_test`: zero refusals, and the gap list only shrinks. Then
   take the **S samples** of §1 through REST and MCP on both apps. Compare key fields (ids, citekeys, titles, counts,
   states), not the bytes.
8. **Continuation.** Run the `continuation` adapter: each check of §4 (C1–C37) on next, and the same action on the old
   app as the reference. Each check is **pass**, **fail**, or **blocked by <slice>** when its state is missing. The
   adapter exits nonzero on any fail, and on any blocked item once the cut-over is being decided. For the run checks
   (C1–C7, C26), the scripted provider records every call. Pass needs: no call for a finished checkpoint, and the
   attempt counts carried over.
9. **Stores.** Run the `stores` adapter: the M manifests again, compared with step 2 under the §2 rules, and About's
   storage on both apps over the same directories (A).
10. **Cross-read and rollback.** As in plan §3 (§4.6): old reads and checks next's written database after the §5
    rollback step; backups and since-bundles are exchanged both ways.
11. **Report and clean up.** Save the census, the diffs, each C-item verdict and the gap list (counts only, no personal
    content) in the evidence directory outside git. Drop both databases and the scratch trees.

**S1 passes when:** K/K′ and M/M′ hold with no unexplained difference; `data-check` reports zero refusals and no
**gap** row; every C item passes; and §4.2's items 1–4 are settled, either by a check or by an owner decision recorded
in [migration §6](../migration.md#6-intended-differences-filled-during-the-rewrite-decided-by-the-owner).

## 6. Questions for the owner

1. Should next also fail `paused` one-piece jobs at start, as master does (§4.2 item 1), or keep them paused?
2. For runs whose stored `pipeline_version` differs from next's registered one: does the cut-over wait until every
   census pipeline has a matching program (recommended), or may next fail such runs, with the owner restarting them by
   hand?
3. Must every **gap** table be decoded (S11–S13 landed) before the cut-over, as §5 requires, or is carrying the rows
   without decoding them acceptable for a release that does not run managers?
