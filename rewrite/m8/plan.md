# M8 plan: Data management (written 2026-12-13)

The M8 row of [the roadmap](../roadmap.md): backup, restore with quiescing, vacuum, storage figures, streamed
bundle export (#139) and import, merge planning, sessions, apply and ledger, the Markdown mirror, seed, every
area's lint checks and safe fixes, and verified merge decisions and lifecycle. Acceptance is `oracle/data/*`,
`oracle/{data-tree,alias-tables,job-kinds}`, `MergePlanOracleSuite`, planner proofs and bidirectional backup/bundle
cross-reading ([migration §4.6](../migration.md)). Dependencies are M5, M6 and M7, with M4's library handoff.
This follows [M6](../m6/plan.md) and [M7](../m7/plan.md): each slice is a PR or short stack into `next`, carrying
inventory rows, named oracle steps, contracts on both twins and precise migration §6 differences.
[acceptance.md](acceptance.md) starts the evidence ledger; this plan does not claim M8 is implemented.

## 1. Sources, ownership and boundaries

Master was inspected through `git show origin/master:<path>` at `411ba5c21f77bb722d9e4423279904fb4d9ef256`.
The data, exchange, registry and planner answers listed in acceptance are byte-identical to the M4–M7 oracle pin
`4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21`. Next's audit base is
`3e23bbf55a464d437abbd38139346c40257e6809` (`next-base`, starting HEAD). It already has data credit/storage
operations, file reports and a store/cache `registry.Contribution`/`Registry`; extend these foundations. It has
catalogue and research exchange answers and library/research lint answers, but no dedicated data answers,
library/media exchange answers or merge-planner answer. Copied answers establish no execution evidence.

Master path abbreviations below: **V** = `modules/values/src/main/scala/com/histmersion`, **C** =
`modules/core/src/main/scala/com/histmersion`, **D** = `modules/db/src/main/scala/com/histmersion`, **F** =
`modules/files/src/main/scala/com/histmersion`, **S** = `modules/server/src/main/scala/com/histmersion`, **A** =
`modules/api/src/main/scala/com/histmersion`, **L** = `modules/cli/src/main/scala/com/histmersion`, **K** =
`modules/config/src/main/scala/com/histmersion`. Test suite names refer to the corresponding test roots.
Unqualified oracle paths mean `modules/server/src/test/resources/oracle/`; the planner answer is separately
`modules/core/src/test/resources/oracle/merge/plans.txt` on master.

Use the generated `util-data-{model,infra,wire,surface,config,verified}` parts and `util-data-verified-check`.
Keep feature packages `backup`, `exchange`, `mirror`, `checks`, `diagnostics`, `maintenance`, and the existing
`registry`, `storage`, `credits`. Model owns pure records/decisions, settings records, services with private
`Implementation` and public `InMemory`, and contribution ports. Infra owns private repositories/rows and public
store facades, bounded archive/file/process adapters. Wire owns separate wire records, operations and Markdown;
surface parses once and calls services; config reads settings. Verified owns only the decisions in §4.

| owned state | responsibility |
|---|---|
| `merges`, `merge_decisions`, `merge_ledger`, `merge_sessions` | util.data repositories, stored codecs, deterministic queries and compare-and-set/lifecycle writes; S7–S9 |
| Backups and Bundles stores, temporary reservations and storage cache | S2/S4/S12; safe keys, atomic publication, cleanup and expiry |
| domain tables, identity redirects/aliases/tombstones, jobs, log | their owners' ports and contributed operations; M8 never becomes a second SQL owner |
| mirror files | S10's generic client file projection and owner render/import services; sources/articles keep their single note renderers |

Follow [modules](../design/modules.md), [features](../design/features.md),
[persistence](../design/persistence.md), [capabilities](../design/capabilities.md),
[runtime](../design/runtime.md), [dependencies](../design/dependencies.md) and
[verification](../design/verification.md). `util.data` cannot import domain areas. Master's `BundleEntities`,
`MergePlanner`, importer and diagnostic cross-table SQL must be decomposed into lower-owned typed ports and
higher-owned implementations, registered by `server`. Likewise lower identity/jobs/log/database areas cannot
import data-model to register themselves: composition supplies their adapters over public owner services.
No raw SQL/table-name escape, `DataSource` in a controller, or copied master tolerance is authorised.

Services share one immutable `DataState` for the memory twin, with owner-state changes and trigger effects
published atomically. Shared contracts exercise populated owner ports, rollback, lost races, aliases and creator
provenance. Postgres transactions take the existing maintenance permit; no nested/escaping transaction or I/O
inside it. Adopt the existing schema unchanged. A demonstrated schema need follows migration §3 and a restored-copy
rehearsal; the cut-over release applies no migration. Issue #514 (§7) does not change this policy.

### 1.1 Rules every slice carries

- **Only the user's data must survive.** Live rows, existing backups/bundles, notes, original/figure bytes and
  settings are the compatibility stake. No published API/plugin/binary compatibility programme is added.
  Preserve master behavior except explicit owner decisions in migration §6; malformed stored data is a named
  problem, never skipped or decoded as a default. Backup, exchange and mirror have different coverage: none is
  advertised as a complete substitute for another.
- **One deterministic total order matching InMemory.** Retain primary ranks and null placement; add unique final
  keys. SQL text uses `COLLATE "C"` and the twin's code-point comparator. Test case, accents, punctuation and
  supplementary Unicode, tied clocks/scores/labels and different insertion orders. Cover archive entries, blobs,
  candidate lists, issues/decisions, histories, ledgers, fixes, storage tables and nested arrays. Hashes must not
  depend on map iteration. Oracle normalization never sorts arbitrary arrays to hide a difference.
- **Oracle answers are immutable.** No `HISTMERSION_UPDATE_ORACLE`, re-recording, hash waiver or hand-built final
  state. New supporting captures run pinned master with original comparisons enabled. An intentional difference
  needs an owner-decided migration §6 entry and a narrow assertion alongside the unchanged answer.
- **No rule loosening.** Keep warnings, capture/separation/null policy, compiler plugin, canaries, grants and
  library boundaries. Kindlings/Hearth gaps are fixed upstream. Any required enforcement prerequisite is its own
  enforcement-only PR before dependent code, with both integrity jobs green. A loosening conflict stops that
  slice for the owner in the milestone issue; no exception or alternative derivation routes around it.
- **Tests never touch the live database.** All database evidence uses isolated names ending `_test`, port 55473,
  per-suite directories and offline upstreams; reject other targets before connecting. Never ports 5432/55573.
  A missing cluster, backup fixture or client tool fails the relevant run rather than skips it. Restored data
  reports contain anonymised evidence, no personal data, credentials or absolute machine paths in the repository.
- **Interactive work stays interactive.** Admission, progress, session and ledger reads, About/storage and normal
  page reads meet ≤100 ms on a restored copy at live density. Expensive planning, scans, backup/export/import
  and maintenance may run as bounded background work, with prompt acknowledgement/progress. Any new job/surface
  shape is recorded explicitly; a cached tiny fixture cannot establish the budget.

### 1.2 Settings

Audit [config inventory](../inventory/config.md) against K's `BackupsConfig`, `BundlesConfig`, `MergeConfig`,
`MergeWeights`, `MaintenanceConfig`, `StorageConfig`, `LintConfig`, `InitConfig` and `reference.conf`.
Preserve defaults, environment keys, constraints and reload effects: backups dir/tools/timeout/request-wait/keep/
restore-drain (six); bundles dir/stale-minutes (two); merge thresholds, minhash, distance/overlap, weights and
apply-wait (32 inventoried); vacuum tables; storage TTL/wait/time/entry/top-table/free-space budgets (six);
lint max-items/suggestions (two); init auto/data-dir/fetch-sources (three), corpus root and asset-byte limits.
Keep paths/timeouts/limits in settings, not model constants. Existing `DataConfig` and storage reports are
foundations to reconcile, not permission to drop a master's setting. Document every changed effective value.

## 2. Slices and dependencies

Each slice carries the operations/reference pages it adds, generated OpenAPI/MCP/CLI/settings snapshots,
permission refusal tests and inventory accounting. Files below are specifications to port as behavior, never
Scala copied with their old exemptions. Evidence includes exact commands, revision, counts and limitations.

| slice | what it builds, by area and part; master files | equivalence evidence |
|---|---|---|
| **S0** fixture and replay ledger | server test harness and committed capture tooling; read `DataOracleSuite`, `DataTreeOracleSuite`, domain exchange suites and `MergePlanOracleSuite`; unchanged answers, scenario request lists, identities, provenance, one small base input per scenario and final row/file digests (§5) | every dedicated data and four domain exchange section assigned to a slice; pinned master's original comparisons pass; all artifact hashes/provenance checked; next rebuilds preconditions by replaying earlier steps on scratch test databases; no committed checkpoints |
| **S1** complete contribution protocol | util-data-model extends registry with tables/backup shares, carried records, merge rules, mirror, checks/fixes, caches/tasks and figures; typed detached snapshots and atomic owner-write ports; server defines mandatory owner bindings and dispatch protocol. Port S `DataContribution`, `DataContributions`, `OwnedTable`, `DataManagementData`, D `DataOwner`/`TableName`; preserve current store/cache conflict detection | `registries/data.txt`, alias/data-tree/job-kind ownership ledger; duplicate owner/table/store/cache/entry/check/task rejection; registry order and dispatch contracts; owner-table architecture check. Owner decision 2026-12-13: concrete owner behaviours belong to S5, S10 and S11; S1 establishes mandatory bindings and protocol only |
| **S2** backups | model BackupService/twin, naming/retention/status; infra process and reserved-file adapters through util-process/storage, database tool target through util-database; wire/surface create/status/list/download, config six backup settings. Port S `backup/{BackupService,PreparedBackup,BackupJobs,BackupShare,GuardedTable}`, D `BackupRepo`, S `server/BackupWiring`, A `backup/*` | `data/backup.txt` backups/pruning; `BackupServiceSuite`, `BackupSuite`, backup pure cases; real `pg_dump -Fc`, size/digest/download, same-second names, partial failure/timeout/no pruning on failed dump; twin contracts plus archive restore proof in S3 |
| **S3** restore and maintenance | model maintenance service/twin, exclusive permit and worker lifecycle integration; infra util-database drain/fence/evict/migrate/settings/read-only-pool/instance-lock operations, vacuum autocommit, owner reindex task; wire/surface restore/vacuum/reindex, config drain/default tables. Port S `server/instance/MaintenanceControllers`, `maintenance/{WriteGate,VacuumJobs,ReadOnlyPool,PgRelocation,MaintenanceTask,MaintenanceSlice}`, D `maintenance/VacuumRepo` | `data/backup.txt` restored result and true row equality; `BackupRestoreSuite`, `MaintenanceLockSuite`, `RestoreSafetySuite`, `PgRelocationSuite`, `MaintenanceRegistrySuite`; refusals, races and fault injection described below; real vacuum and reindex outputs, job-kind lines |
| **S4** bundle container/export/verify/upload | model manifest, record envelopes, scope/clocks/revisions and bundle service/twin; infra bounded tar/gzip reader/writer, staged blob streaming and storage reservations; wire/surface export/verify/upload/instance, config bundles. Port V `util/data/exchange/Bundle`, A `exchange/{Bundle,BundleMarkdown}`, F `exchange/{BundleFormat,BundleReader,BundleTar,BundleEntities}`, D `exchange/{BundleExport,BundleScope,BundleEntry,CarriedKind,CarriedKinds,CarriedOut,BlobOut,BlobSink,BundleRepo}` | `data/bundle.txt` whole/since, verify/upload controller and `BundleFormatSuite`/`CarriedKindsSuite`; manifests, NDJSON revisions, deduplicated blob hashes/bytes and content IDs; bounded-memory export at real volumes (#139), corrupt/truncated/duplicate/path/size refusals, disconnect cleanup; cross-read in S13 |
| **S5a** library exchange contribution | library-model pure source/finding match/fold/rename/field and re-anchor rules, infra carried rows/body/original blob adapters, mirror/repair ports; consume M4 W5 and W3. Port D `domain/library/LibraryExchange`, sources `SourcesCarried`, `SourceMergeRules`, `FindingMergeRules`, C `domain/library/LibraryPlan` and sources `MergeText` | `library/exchange.txt` setup mutations/whole/since projections, DOI/fingerprint matching, taken citekeys, aliases and final-row expectations; twin projection/decision contracts; M8 S6/S8/S9 execute every remaining import/plan/apply/ledger section |
| **S5b** catalogue exchange contribution | catalogue-model pure place/period/event/attestation plan and owner ports; infra owned carried/import/derive adapters and alias/site-type/correction/candidate/check records. Port D `domain/catalogue/CatalogueExchange`, feature `*Carried`/`*MergeRules`, C `domain/catalogue/CataloguePlan`/feature plans, including M6's deferred `PeriodPlan`, `PeriodsCarried`, `PeriodMergeRules` | `catalogue/data.txt` and `catalogue/exchange.txt` projections, place/period matching and all three planning rounds in S6/S7; twin contracts for aliases, historical ranges/geometries, event correction conflicts and attestation anchors; full imports/apply/final rows S8/S9 |
| **S5c** research exchange contribution | research-model article/version plan and three-way merge contribution; infra carried article/version/alias writes, history, links and derived coverage/reasons integration; consume M5 R17. Port D `domain/research/ResearchExchange`, articles `ArticlesCarried`, `ArticleMergeRules`, `ArticleVersionMergeRules`, C `domain/research/ResearchPlan` | `research/exchange.txt` projections and source mutations supplied by M4; clean/conflicting three-way text, renamed slugs, retained versions and UID redirects on both twins; every remaining import/plan/apply/ledger/final-state section runs in S6/S8/S9 |
| **S5d** media exchange contribution | media-model/infra finish and register M7 S10 Asset/AssetLink decisions, metadata and byte access; port D `domain/media/MediaExchange`, assets `AssetsCarried`/`AssetMergeRules`, links `AssetLinksCarried`/`AssetLinkMergeRules`, C assets `AssetPlan` | `media/exchange.txt` shared/later media entries and blob projections; source figures only, no covers/provider assets/thumbnails/media links/checks carried; two-twin name/hash/caption/link cases; both planning rounds, apply/ledger/incremental final rows executed by S6/S8/S9 |
| **S5e** worklists, goals and identity exchange | minimal automation-model/infra data services and carried Goal/QueueItem/goal-alias adapters, merge follow-ups; identity-owned tombstones/redirects and alias deletion clocks via public ports, composed in server. Port D `domain/automation/AutomationExchange`, goals `GoalsCarried`/`GoalMergeRules`, worklists `QueueCarried`/`QueueItemMergeRules`, S/D identity contribution and tombstones | goal deletion, task insertion, queue/goal folding and follow-up review/log rows in `data/{bundle,import,merge}.txt`; contracts on both twins, existing rows retained; alias-tables and job details. These data paths land in M8 without waiting for M9's engine |
| **S6** planner and verified decisions | util-data-model generic orchestration and service/twin, detached inputs/owner plan contributions and unverified similarity/diff; verified decisions and product adapters (§4). Port C `domain/MergePlanner`, `MergeSettings`, `util/data/exchange/{BundlePlan,PlanRun,PlanRuns,PlanRules,PlanQuestions,PairQuestions,PlanRelabels,PlanFolds,PlanMerge,SourcePair,SourceFate,MatchWeights,Diff3}` and D `MergePlans`/`MergeRuleSet` | complete `oracle/merge/plans.txt`, `MergePlannerSuite`, `PlanRunsSuite`, `Diff3Suite`, generated ordering/idempotence/rename/fold laws and cache-off Stainless report; domain plan rounds including conditional issues; no DB writes during planning |
| **S7** sessions, resolution files and history reads | model session/resolution/ledger services/twins and revision checks; infra four owned tables/JSON rows and stable queries; wire/surface plan/session GET+PUT, text resolution parser, list/show/ledger; config merge settings. Port S `exchange/{BundleService,BundleControllers}`, D `exchange/{MergeRepo,MergeRow,LedgerRow,MergeState,MergeRules}`, F `MergeResolutionsFile`, A `exchange/Merge*`/`Issue*`, L `MergeCmd` semantics | `data/merge.txt` session/plan/resolution file+readback, all four exchange plan rounds and read-only MCP; remembered/stale/malformed/conditional decisions, file precedence and unknown/prefix ambiguity; contracts, deterministic histories and read equivalence |
| **S8** import and dry run | util-data-model import service/twin with owner dispatch; infra staged validation/blob publication and coordinated owner transactions, original-file reservation cleanup; wire/surface direct/kept import and dry run. Port D `exchange/{BundleImport,BundleImporter,ImportOptions,ImportAbort,ImportStage,ImportRank,RowsIn}` | `data/import.txt` result AND all rows; every domain empty/incremental import and copy rows; scopes, FK/alias/tombstone/provenance/order contracts on both twins, repeated import, refused/dry-run state unchanged and fault rollback; write equivalence |
| **S9** apply jobs, ledger and lifecycle | util-data-model apply orchestration/twin and verified transition adapter; infra plan recheck, backup-first apply, merge/decision/ledger/session writes, follow-ups through owner ports; util-jobs registered `merge-apply` detail/status and single active run; wire/surface apply/status and CLI following. Port S `exchange/MergeApplyJobs`, D `BundleImporter.apply`/`MergeFollowUps`, S `util/jobs/MergeApplyRuns`, A `MergeApply*`/`MergeJobState` | `data/merge.txt` applied/list/show/ledger/home rows; library/research/media two-round and catalogue three-round complete scenarios; backup failure, stale hash, replay no-op, interruption/restart and concurrent writer contracts; post-apply replan zero changes; cache-off lifecycle proof; master cross-reads next writes |
| **S10** Markdown mirror and seed | model generic mirror placement/traversal and owner render/import ports; infra confined server seed tree and bounded figure reads; library/research keep renderers/importers, automation supplies queue files/goal export; wire/surface note/seed declarations and generic CLI file/directory workflows. Port S `mirror/Mirror`, F `mirror/{Frontmatter,MirrorPlacement}`, S `SourceMirrorNote`/`ArticleMirrorNote`, `server/{SeedNoteFiles,instance/SeedControllers}`, `domain/library/ingest/{SeedFolder,SeedNote,SeedImport}`, L `Cli`, `ArticleCli`, `Ops.writeMeta/readMeta` | `data/notes.txt`, research `links.txt` mirror notes, library/research note import/export oracles; `MirrorSuite`, frontmatter/placement and seed suites; byte-identical whole mirror tree, figure URLs/bytes, queues/meta and alias-file pruning, export→seed round trips and restored-copy file comparisons |
| **S11** global lint and fixes | model check runner/service/twin, typed shared-read context and ordered owner checks/safe fixes; infra owner adapters, guarded writes/reindex batches; wire/surface global lint/fix/markdown plus combined MCP/CLI routing; config lint. Port S `checks/{CheckRule,CheckRunner,CheckControllers,CheckOrder,CheckContext,SafeFix,FixWhen,FixRank,GuardedWrite}`, D `checks/{CheckInput,CheckRun}`, S `server/{OpsRoutes,OpsTools,MarkdownLint}`, L `Ops` | `data/lint.txt`, `library/lint.txt`, `research/lint.txt`, `catalogue/data.txt` lint, `media/pictures.txt` media-licence; all 34 rules, all eight fix registrations, reports/counters/final rows and two-twin stale-token/idempotence/no-op tests; complete public execution replaces test-side runners |
| **S12** diagnostics, counts and storage | model diagnostics service/twin and report cache; infra owner figures and util-database physical-stat port, bounded file measurement through util-storage; wire/surface existing storage plus server.views About, config storage budgets. Port S `diagnostics/{DiagnosticsService,DataCount,DataFigures,StorageFigures,StorageCache,StorageSpot,ShownStore}`, D `diagnostics/StatsRepo`; extend next FileStorageReports | `data/storage.txt` counts/jobs/storage, registries and full data-tree; `DiagnosticsServiceSuite`, `StorageFiguresSuite`, `StatsRepoSuite`; tied size sorting, no double-counted nested stores/volumes, partial/unreadable states, cold/warm expiry/restore invalidation and ≤100 ms copy measurements |
| **S13** end-to-end equivalence | server harness executes every sequence through real owner services and HTTP/MCP/CLI composition; cross-reading and performance report, inventory ledger and acceptance updated | all named captures and planner proof, read/write/file equivalence, both backup and bundle directions, native CLI/server smoke and architecture/integrity gates; no unexplained or unnamed `notYet` |

S0 and S1 start first; S2→S3 and S1→S12 can proceed independently. S4 defines the envelope/protocol;
S5a–e implement its owner contributions (a short stack per domain). S6 needs S1/S4 and all applicable S5 rules;
S7 adds persistence/surfaces over S6. S8 needs S4/S5/S6/S7 and S3's maintenance integration. S9 needs S2/S3/S7/S8
and the lifecycle proof. S10 needs S1 plus M4 note/seed, M5 R14/R15 and M7 figure ports; it can progress beside
exchange. S11 needs S1 and the actual M4/M5/M6/M7 checks/fixes. S13 joins all of them. A missing owner adapter
blocks its named steps; a milestone label or restored checkpoint does not make those steps equivalent.

### 2.1 Operations: master's surfaces, declared once

Read A `Api`, `OpsApi`, exchange/backup/maintenance/check records, S `HttpApi`, `McpTools`, `OpsTools`,
`BundleControllers`, `MaintenanceControllers`, `SeedControllers`, and L `Cli`, `BundleCmd`, `MergeCmd`, `Ops`,
`commandline/{BundleArgs,MergeArgs}`. Use one wire declaration and handler, projected to REST/MCP/CLI; generic
upload/download, file text/template and polling behaviors belong in descriptors/client infrastructure. CLI never
imports data-model/infra, opens Postgres, parses a bundle itself or duplicates a service.

| slice | REST on master | MCP on master | CLI on master |
|---|---|---|---|
| S2 | POST `/api/backup`; GET `/api/backup/status`, `/api/backups`, `/api/backups/{file}` | `backup`, `backups` | `backup` (optional local download), `backups` |
| S3 | POST `/api/restore`, `/api/maintenance/vacuum`, `/api/reindex` (`after`, `limit`) | `vacuum`; no restore or reindex tool | `restore <file>` (`--force`, confirmation/yes); `maintenance vacuum`, `reindex` |
| S4 | GET `/api/bundle?since=…`; POST `/api/bundle/verify`, `/api/bundle/upload`; GET/PUT `/api/instance` | none | `bundle export`, `bundle verify`, `bundle instance` (read/set label) |
| S7 | POST `/api/merge/plan`, `/api/merge/resolutions`; GET/PUT `/api/merge/sessions/{bundle}` | `merge_plan` (resolve, editions, all) | `merge plan <file>` uploads then plans, accepts resolutions/flags/edition policy and emits template |
| S7/S9 | GET `/api/merges` (limit), `/api/merges/{id}`, `/api/merges/ledger` (uid/merge/limit) | `merges` actions list/show/ledger | `merge list`, `merge show`, `merge ledger` |
| S8 | POST `/api/bundle/import` (uploaded bytes/dryRun), `/api/merge/import` (kept hash/resolutions/dryRun) | none | `bundle import`, with dry run and resolutions |

S8's requested next projection adds `bundle_import` on MCP through the JSON import operation, with
exactly one kept hash or base64 archive under `body`. The table above records master; the additive
projection is proposed in migration §6. The CLI exposes the streamed `bundle import <file>` and
the kept `merge import <digest>` through their shared operation descriptors.
| S9 | POST `/api/merge/apply`; GET `/api/merge/apply/{job}` | no apply tool | `merge apply <file>` (resolutions, expected plan, confirmation/yes), follows job |
| S10 | GET `/api/sources/{citekey}/export`, `/api/articles/{slug}/export`, `/api/queue/{list}/export`, `/api/export/goals`; POST `/api/seed`, owner note/queue import routes | `export_source`, `export_article`; no queue export/import, global seed or mirror tool | `export <dir>` (only/source/article/meta directories/no-meta), `seed <dir>`/force; owner article and queue export/import |
| S10/M6 | POST `/api/init` reference-data bootstrap through catalogue services, preserving the `init` job | none | `init`, including `--fetch` and configured fetch-source order; dataset loading remains its owner's service |
| S11 | GET `/api/lint` (rules); POST `/api/lint/fix`, `/api/lint/markdown`; owner source/article lint/fix routes | `lint` dispatches corpus/rules, article, source or text/field, optional fix | `lint` with rules/fix/article/source/file; preserve file frontmatter and loop bounded repairs |
| S12 | GET `/api/about` counts/jobs/storage; next already adds GET `/api/data/storage` | next's existing `data_storage` | `about` and its JSON/storage rendering; next's existing `data storage` |

Bundle export's master GET reserves/prunes files: implement the existing migration §6 **explicit action** decision,
with a named method/path and generated client changes in S4's surface proposal. No new mutating GET is allowed.
Planning does not change rows or refresh a kept upload's mtime behind a read-only operation. Expiry/housekeeping
is explicit background work. Combined MCP dispatch and descriptor syntax differences must be itemised in §6,
not silently introduced under parity. Restore and merge apply remain human operations, absent from MCP and the
agent toolbox; permission grants alone must not accidentally expose them. Test actual HTTP admission, discovery,
binary headers, failure exits, JSON output, stale revision/idempotency and absence of state changes on refusal.

## 3. Domain contributions and integration handoffs

The source of truth is S `domain/{library/LibraryData,research/ResearchData,catalogue/CatalogueData,media/MediaData,
automation/AutomationData,personal/PersonalData}`, feature `SourcesData`, `ArticlesData`, `PlacesData`,
`EventsData`, `PeriodsData`, `AssetsData`, S util owner `*Data` and D domain `*Exchange`/feature carried/rule files.
The inspected registry includes **util.log** before util.database, although the background inventory's shorthand
owner list omits it. Preserve composition order: automation, catalogue, media, library, research, personal,
util.data, util.jobs, util.identity, util.log, util.database. Protocol dependencies determine import stages/ranks;
they do not follow table enumeration or arbitrary registry order.

| contributor | registered data and what M8 must execute |
|---|---|
| library (M4 W5, W3 referrers) | 14 owned tables from LibraryData; IngestOriginals/Spool/CorpusFolder; guarded `sources` restore count; Source/Finding and auxiliary edges, unresolved edges, assessments, aliases; body/original content-addressed blobs; source/finding plans and referrers; source mirror/seed, reindex task, 23 checks and source figures/counts. Chunk rebuilding is a derived import stage. Source rename/fold uses the real referrer registry atomically. |
| research (M5 R17, R13–R15) | six tables (articles, aliases, critique reasons, links, versions, review ledgers); Article/ArticleVersion and article-alias entries, article/version rules, retained history/common ancestor and derived links; article mirror by kind, six corpus checks/counts. No separate disk store or new carried ReviewLedger kind. M8 closes remaining exchange, full mirror/seed and public lint sections, including final rows. |
| catalogue (M6) | 28 tables enumerated in M6 §1, gazetteer Extracts/Folder/Drop and Basemap stores; Place/Period/Event/Attestation plus place/event aliases, site-types, event-catalogue, corrections, candidates/checks auxiliary entries; matching/rules and derived relations/anchors through catalogue services. Caches: map-tiles (restore invalidation), undated-cells, relief/map/sea-floor caches; four checks and event/place/period figures. Bundle ownership does not imply exporting every table, reference land or basemap bytes. |
| media (M7 S10) | assets/asset_links/media_links/media_checks; Asset/AssetLink records and source-figure blobs, name/hash/link plan rules; thumbnails cache in assets, media-licence check; empty media-specific figures and no disk store. Provider pictures, covers, derived thumbnails and media link/check tables remain excluded from exchange. Mirror gets safe figure bytes/names from media. |
| automation (minimal M8 data seam; engine M9) | 23 AutomationData tables and AgentHomes/CodexSessions stores; Goal/QueueItem and goal aliases, goal/queue merge rules, follow-up review/task/log recording; queue meta import/export and export-only GOALS.md through services. No engine needed to preserve existing goals, queues, actors and records; no extra carried workflow/manager/run kinds. |
| personal (M2) | bookmarks/notes/read_marks/ui_seen included in database backup and restore, referable resolution and deletion policy through personal services; no carried kind or mirror/check contribution on master. Do not silently add private marks to shared bundles. |
| identity/jobs/log/database | identity's instance/uid_aliases/tombstones/alias_tombstones and carried tombstones (first import stage); source/article/event/goal/place alias tables in their owner order. Jobs owns jobs and lifecycle/detail integration. Log owns log_events/log_writes/log_counts: exclude their **rows**, retain schema in backups. Database owns flyway_schema_history/spatial_ref_sys and DatabaseCluster store. Adapters use owner APIs; data owns no SQL against these tables. |
| data management | four merge tables, Backups/Bundles stores, in-memory storage cache (`Expired`), empty figures; no extra carried merge/session kind or mirror record inferred. |

S1's executable registration test accounts for every table/store/entry/stage/rank/blob sink/cache/task/check and
figure in `registries/data.txt`, including empty contributions. Port ranked `Rows`, `AfterBlobs`, `Derived`
dispatch: identity/tombstones before owners, parents before children, source/asset blobs before anchors/asset
links, derived source chunks/article links last. Foreign keys, UID localization, deleted aliases, scope/since
and creator fields cross-check on both twins. Preserve secondary carried entries; twelve record kinds alone
are not the complete archive. No duplicate/unknown registration is silently ignored.

For lint, preserve the oracle's 34-name report sequence across owners, requested-name order/deduplication and
case/whitespace handling; unknown report rules refuse. The eight safe fixes are unresolved-short-citekeys (10),
stale-chunks (20), finding-geocode (30), finding-unplaced (40), place-kind (50), place-grid-point (60),
place-imported-point-area (70), article-critique-pairing (80). Only the first two are `EveryFix`; the others
are `WhenNamed`. Master's fix selection ignores unknown names and still runs `EveryFix`; test that separately
from report selection, or obtain a precise owner-approved change. Preserve report totals versus truncated
items, suggestions, counters, bounded repair continuation and stale guards. M5's mechanical pairing fix must
not become an unconditional corpus repair. Formatting-only source/article/text routes reuse the owner formatter.

The exact check registrations, with report order taken separately from `registries/data.txt`'s `lint report` row:

| owner | check names |
|---|---|
| library | dangling-edges, unresolved-short-citekeys, no-findings, no-period, no-regions, empty-summary, unassessed-status, duplicate-doi, duplicate-sha256, orphan-sources, stale-chunks, undated-findings, unlocated-findings, legacy-figure-links, non-canonical-tag, missing-year, year-citekey-mismatch, author-pipe, superseded-without-edge, note-markdown, finding-geocode, finding-unplaced, finding-placeholder |
| research | dangling-article-links, article-filler, article-uncited-paragraph, article-thin-summary, article-critique-pairing, article-markdown |
| catalogue | place-kind, place-grid-point, place-imported-point-area, event-correction-conflict |
| media | media-licence |

The corpus figures are library's `sources`, `findings`; research's `articles`; catalogue's `events`, `places`,
`periods`, `presets`, in that owner/feature order. Jobs contributes counts by job state; other contributions
return empty figures. Physical table sizes are a separate projection. S12 tests exact nouns and counts,
including stored runs distinguished from ordinary jobs under M1's adopted policy; empty figures must not erase
the owner's storage/table accounting.

## 4. Planner, apply safety and formal proof

S6 ports the pipeline: exact UID/redirect/ledger ancestry; work matching by DOI/fingerprint/scores; citekey/alias
collisions; conditional field questions; owned findings/assets/attestations; row three-way decisions, label
collisions, deletes/tombstones and missing-reference/schema problems. Preserve stable issue IDs tied to kind,
UIDs and revisions, decision alternatives, remembered answers, edition policy, text-file answers and full
conditional issue enumeration. The same input/resolutions produces the same plan and plan hash; stale answers
are reported rather than applied to a different question. Similarity/MinHash, Unicode/text, geometry and Diff3
stay unverified inputs to the proved decisions; the actual production path calls the verified functions.

`util-data-verified` proves the rename map injective and free of keys taken in either bundle or store, folds
acyclic/idempotent with no folded source serving as a fold target, and deterministic repeated planning.
S9 proves the merge lifecycle's terminal states have no exit, all states are reachable from its initial state
and repository compare-and-set transitions are allowed. Cover Running→Done/Failed/Interrupted and recovery
from an interrupted worker without inventing success. Extract a total decision with an explicit refusal for
invalid inputs, not public `require` or a precondition excluding difficult cases. Product adapters and generated
laws test the same properties in shipped bytecode and the pipeline, including permutations/ties and replay.

Follow D22–D25: one source tree, stable product compile plus generated Stainless check compile; check bytecode
is discarded. `StaticChecks` specifications only, no extern/ignore/library/assume/choose or proof escape.
All VCs and termination must be valid; timeout/unknown/invalid/vacuous proof fails M-VERIFY. Record cache-off
proof commands, source/compiler/solver versions, VC counts/verdicts and law results. A proof exceeding the
milestone allowance goes to the owner with evidence, never becomes a tested-only or half-verified promise.

Master's export writes a tar inside a repeatable-read transaction, and apply calls backup/blob I/O from its
transaction. The rewrite must preserve consistent snapshots and atomic results under the I/O rule: gather
detached records and immutable blob references under a consistent snapshot, stage bounded streams outside
transactions, then recheck revisions/plan inputs under the maintenance permit before committing owner writes.
Content-addressed files publish through reservations; a refused/failed write leaves no referenced partial file.
Handle orphan staged files explicitly on cleanup/restart. SQL bytea access belongs to its owner; no lazy cursor
escapes a transaction. S4 measures bounded memory with large NDJSON as well as large blobs, not just HTTP
streaming of a fully buffered archive. A new required storage/database primitive is a prerequisite at its owner.

Restore is not a transaction that can magically roll back `pg_restore`. S3 tests filename confinement, missing
archive and guarded-source/force refusal before destruction, backup/vacuum exclusion, worker admission stop,
drain deadlines, active permit/connection waits, stale-epoch fencing, pool eviction and advisory-lock renewal.
After restore: run/validate the adopted migration chain, database settings and read-only-role provisioning,
invalidate registered caches, reconcile interrupted worker rows and resume safely. Inject tool failure, migration
failure, reconciliation failure and worker/connection non-drain; report the exact resulting state and warnings.
Test no old worker writes into the restored database. Vacuum is autocommit through util-database, bounded to
registered existing tables, one table at a time; no arbitrary SQL identifier or VACUUM inside a transaction.

Apply serialises admissions, checks uploaded bundle plus expected plan hash again, refuses open/invalid/stale
resolutions or missing replacement text, and takes a backup before changes. A changed committing snapshot
requires revalidation/refusal; the backed-up preimage must correspond to the applied state. Commit owner changes,
redirects/tombstones, merge report/decisions/ledger and follow-ups atomically, then drop the completed session.
Test zero-change apply, replay idempotence, backup failure, final ledger failure, blob failure and concurrent
changes; no partial imported rows or false Done result. Restart marks unfinished jobs interrupted, preserves
inspectable sessions and committed work, and replan after a successful apply reports zero changes.

## 5. Capture, replay and restored-copy equivalence

S0 extends the existing library/catalogue tooling and research capture pattern. Read the actual scenario suites
and normalization before instrumenting pinned master; capture tooling/patch/input/output hashes and passing
JUnit reports. Generate supporting artifacts with updates disabled, fixed test clocks/IDs where possible,
port-0 HTTP servers and offline fixtures. Preserve original answer bytes, including normalized random IDs,
hashes, timestamps, measured sizes and original hash-ordered issue arrays; add raw deterministic-order assertions.

Capture method/path/query/body, relevant headers/binary hashes, direct-controller inputs, original/blob/mirror
file inputs, process fixtures and final row/file digests. Owner decision 2026-12-13: full captures stay under
`target/`; commit unchanged master's answers, ordered request lists, provenance and at most one small base
fixture per scenario. Rebuild each pre-request state by replaying earlier steps against next's own composition
on scratch `*_test` databases at port 55473. Requests consuming an earlier export consume next's actual export.
Keep direct setup operations explicit; never restore a later captured state. Compare answers and compact final
row digests rather than full dumps. Every setup mutation returns through the real owner service before a write
step becomes `same`. No handwritten desired final state. The original DataOracle
suite skips without DB/client tools: next's harness must fail missing prerequisites. Backup oracle normalization
masks pg_dump digests/sizes; independently verify real SHA-256, restore row equality and excluded log rows.

The executable ledger has one stable entry per real heading/request/table/archive section, with owner, dependency,
artifact hashes and `same`/`notYet`/`intended`. `intended` requires the exact owner decision and assertion. Acceptance
lists the initial heading families, including all library/research/media two-round and catalogue three-round
merges; S0 inventories actual nested steps. It must not infer completeness from a guessed step count.

For S13, use two copies of the same restorable, anonymised backup on port 55473 with M8-specific `_test` names,
isolated settings/directories and one server per database. Record backup hash/date, actual table/blob/store
counts, schema, app revisions, tool versions and machine/runtime. Run every read operation and scripted writes
(whole/since bundles, empty/incremental imports, conflicts, renames, folds, deletes, lint repairs, mirror/seed,
backup/restore and maintenance) through both apps. Compare sorted table projections and file trees, listing
only permitted volatile fields; preserve IDs/provenance in shared fixtures and assert them separately.

Cross-read next-written rows with master's reads/data check. **Both directions are required**: master backup
restored by next, next backup restored by master; master bundle imported by next, next bundle imported by master.
Check whole and incremental exports, content bytes and derived rows, not just verification reports. Also export
source/article notes from each and import through the other's supported note paths; queue import preserves
prose, and GOALS.md stays export-only. Seed obeys server corpus confinement, mtime skip/force, safe figure names,
MIME/byte limits and body asset normalization; full mirror export prunes only known alias files, restricted
`only` export does not prune unrelated files. Sources use `sources/`, articles their kind directories, meta the
three queue files plus GOALS.md. Master's global export writes note/meta files; source body asset URLs and seed's
neighboring figure files are verified through the media ports. Test local CLI seed over HTTP separately from
server `/api/seed` confinement and queue import. Preserve frontmatter bytes under D21's existing boundary choice.

Measure cold/warm p50/p95/max, query counts, sample/response sizes, concurrent reads during apply/backup/lint,
storage partial-budget behavior and progress latency at restored density. Interactive ≤100 ms and streamed
export memory are separate gates; report/fix misses. Clean only created scratch resources after recording
results. No restorable backup or missing required port is a passed check or permission to contact live data.

## 6. Inventory accounting and completion

| inventory | completing slices |
|---|---|
| [REST](../inventory/rest-endpoints.md), [MCP](../inventory/mcp-tools.md), [CLI](../inventory/cli.md) | §2.1 accounts for all util.data rows plus instance/reindex/seed/export/About joins; S2–S12 surface snapshots and permission matrices |
| [database](../inventory/database.md) | S1 ownership, S5 carried/stored shapes and existing derived effects, S7/S9 four merge tables; S13 restored-copy checks and rollback cross-reading |
| [background](../inventory/background.md) | S1/§3 complete owners/alias/carried/cache/task/check list; S2/S3/S9 jobs/quiescing and S10 mirror; retain storage loop and init reference-data job integration with M4/M6 |
| [config](../inventory/config.md) | §1.2/S2–S12 settings and reload/reference proof |
| [web](../inventory/web.md), [packaging](../inventory/packaging.md) | M8 supplies data/backup/merge/storage APIs and file/CLI workflows; M10 builds screens. S13 still measures those API interactions now and smokes native CLI/server with bundled PG tools |

Completion requires every ledger step accounted for, no unnamed `notYet`, both-twin contracts/laws, full oracle
replay, actual full-size read/write/cross-read/file evidence, valid proofs and required CI/architecture/native
checks. Run affected compile/test via `sbt --client "<project>/compile; <project>/testOnly *"`, fresh architecture
tests, `bash scripts/enforcement/format-check.sh` and `just -f docs/Justfile build`. Record concrete generated
project/check task names when implementation lands. Normal registry snapshot changes are reviewed separately
from immutable oracle answers. No requirement is moved to M9/M10 because a contribution is inconvenient.

## 7. Open design questions and implementation risks

**Owner idea, not decided: [issue #514](https://github.com/histmersion/histmersion/issues/514), versioned migrations
that also upgrade old export bundles on import.** The issue proposes either coded migrations (Flyway Java or
typed steps) describing a database-row and streamed bundle-record change once, or independently versioned
bundles with pure upgrade chains before normal import checks. Master already has formatVersion/schemaVersion
compatibility checks; those are not an upgrade chain. This plan adopts neither alternative.

The owner must settle shared versions versus a schema-to-bundle version mapping; whether each relevant schema
change must ship an upgrade with a build-failing completeness check; chain ordering, missing steps, unsupported
future versions, and how original checksums/revisions versus upgraded records affect planning/ledger hashes.
Keep **golden old bundles as immutable fixtures**, imported by every later supported version, with expected
current records, round-trip data/provenance and streaming-budget tests. Decide coverage in terms of actual user
data, not compatibility with every hypothetical historical service. Clarify interaction with the squashed V109
baseline, pinned V109–V116 and no-migration cut-over/rollback. A decision needs an ADR and corresponding
design/migration updates; it is not permission now to replace SQL migrations or rewrite oracle fixtures.
S4 makes version metadata/checks explicit so this question is reviewable; an upgrade implementation depends
on the owner's answer, while parity, preservation and other slices continue.

Other concrete risks: missing domain write/referrer/figure ports; staged filesystem publication versus DB atomicity;
large detached snapshots under #139; restore failure recovery; descriptor-driven multi-request file/confirmation
flows; and proof decomposition that must still drive the production planner. Resolve each with its named slice's
mechanical checks. If an edge/library/primitive conflicts with enforcement, take the evidence and proposed design
change to the owner in the milestone issue. This documentation change accepts no new behavior difference.
