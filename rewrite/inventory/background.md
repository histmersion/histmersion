# Background work: jobs, workflows, agents, managers, scheduler, loops, data contributions

Sources: `modules/server/src/test/resources/oracle/job-kinds.txt`, `oracle/automation/workflows.txt`,
`oracle/registries/engine.txt`, `oracle/registries/data.txt`, `oracle/alias-tables.txt`, `oracle/data-tree.txt`, the
`lint` tool's description in `contract/mcp-tools.json`, `util/storage/Location.scala`, and the thread names in server
main (`grep -o '"histmersion-[a-z-]*'`); master `4bbd94b98`. The job kinds, workflows, manager kinds, lint rules and
alias tables are mechanical; the loops are by hand from the thread names and ADRs 0021, 0022, 0040.

## Job kinds (`util.jobs`, 17, with whether a person can stop one)

- [ ] `ingest` Bring in a source · `reocr` Read a source's text again
- [ ] `init` Import reference data (stoppable) · `merge-apply` Merge another collection · `vacuum` Clean up the database
- [ ] `agent` Agent run · `acquire_recheck` Check what to acquire again (stoppable)
- [ ] `basemap-fetch` Download the background map (stoppable)
- [ ] `places-fetch` Download a gazetteer · `places-hierarchy` Work out which places lie inside which
- [ ] `events-import` Import events (stoppable) · `events-candidates` Find sources for events · `events-rederive` Re-date events
- [ ] `site-types` Look up site types
- [ ] `media-import` Fetch pictures (stoppable) · `media-covers` Fetch source covers (stoppable)
- [ ] `unknown` — a stored kind this build does not know reads back as "Some new kind"

Each kind renders its detail line (the oracle's `none/init/plan/vacuum/media/events/about/recheck/citekey` rows); jobs
pause, resume and cancel (`/api/jobs/{id}/{action}`); an OCR job runs on the job pool with a spool for fetched copies.

## Workflows (9, the engine's registry)

| workflow | version | subject | roles: tools | compares outputs |
|---|---|---|---|---|
| - [ ] enrich-source | v2 | source | extractor: facets, search | yes |
| - [ ] review-article | v6 | article | reviewer, cold-reader, skeptic, fixer (tools in `mcp-tools.md`) | yes |
| - [ ] plan-goal | v1 | goal | planner: facets, get_source, search | no |
| - [ ] compile-article | v2 | article | extractor, writer: check_edits | no |
| - [ ] currency-check | v1 | goal | (no model) | no |
| - [ ] acquisition-sweep | v1 | goal | planner | no |
| - [ ] infer-filter | v1 | article | planner: facets, get_article, get_source, search | no |
| - [ ] propose-articles | v1 | goal | planner: article_coverage, facets, get_article, get_source, search | no |
| - [ ] hint-effect | v1 | manager | planner | no |

Their behaviour is pinned by the run transcripts in `oracle/automation/runs/*.txt` (17 suites: AgentEngine,
AutoEnrichRun, GoalAgentsRun, IngestBacklogDb, AcquireRecheckDb, ManagerAutopilot, ManagerPhase2/3, ManagerRun,
ModelChainRun, PlanQuotaRun, PlanRefreshRun, PluginAiRun, ProbeRetry, ReviewArticleRun, SchedulerDb, SchedulerRun).

## Manager kinds, scheduler, autopilot, approvals

- [ ] manager kinds: `review` (items article-review, infer-filter, article-extend), `enrich` (source-enrich), `seed`
      (propose-articles, article-compile, plan-goal), `watch` (acquisition-sweep, currency-check, oa-ingest; cron
      `@weekly`)
- [ ] the supervisor loop per manager: items, holds, retries, priorities, cron, hints and their effects, events
- [ ] the central scheduler: one admission decision per tick across managers (concurrency, unfinished-goals limit,
      allowance, plan quota, cron), `why` per item, strategies
- [ ] the autopilot: on/off, mode, drain/undrain, focus, acquisition repair; auto-approvals within caps
- [ ] approvals: subject kinds (source status, disagreement edge, goal plan, article filter `ArticleFilter`, hint
      effect), digest, decide-all, effects composed by `ApprovalEffects.of`
- [ ] objectives (goals) with progress contributed by the domains (`ObjectiveProgress`, 1 registered)
- [ ] model chains per role, allowances, plan quotas and pools (Claude plan readings), fallthrough per role, prices
- [ ] agent runtimes: HTTP providers (anthropic, openai, local) and command-line runtimes (claude-code, codex,
      opencode) with agent homes, run tokens (`hmrt_…`, TTL, bound to one agent), the agent MCP endpoint
- [ ] the stall watchdog: halt, interrupt, then kill (ADR 0021); leases; resume after restart; checkpoints
- [ ] probe and doctor; run comparison (`agent compare`) over workflow outputs
- [ ] the agent-definitions generator: canonical `skills/` and `agents/` rendered for Claude Code, Codex, opencode
      (`plugin/`, `.claude-plugin/marketplace.json`, `PluginTreeSuite`, `PromptTrimSuite`)

## Long-running loops and threads (server main thread names)

- [ ] `histmersion-server` (netty), `histmersion-access` and `histmersion-security-headers` (request gates),
      `histmersion-run-token` (token expiry)
- [ ] `histmersion-jobs` (job pool), `histmersion-converter` (OCR sidecar supervision)
- [x] `histmersion-pg-*` (bundled Postgres supervision and relocation, ADR 0005; next: `util.data.cluster.Supervisor`,
      ADR 0118)
- [ ] `histmersion-agents`, `histmersion-agents-resume`, `histmersion-agent-lease`, `histmersion-agent-managers`,
      `histmersion-continue`, `histmersion-probe-*`, `histmersion-claude-*`, `histmersion-codex-*`,
      `histmersion-opencode-*` (runtimes' process readers, ADR 0022)
- [ ] `histmersion-acquire` (re-check and candidates), `histmersion-storage` (storage figures cache)
- [ ] `histmersion-config-reload`, `histmersion-hot-*`, `histmersion-hot-drain` (the hot component graph, ADR 0040)
- [ ] `histmersion-log` (the structured log writer, ADR 0018-structured-log), `histmersion-local` (local token),
      `histmersion-pw` (password prompts)

## Data contributions (`util.data`, per owner)

- [ ] owners in order: automation, catalogue, media, library, research, personal, then data management, jobs,
      identity, database (`Deps.data`)
- [ ] carried kinds in a bundle (`.hmx`): Source, Finding, Article, ArticleVersion, Asset, AssetLink, Attestation, Event,
      Goal, QueueItem, Place, Period (`oracle/alias-tables.txt` bundle rows)
- [ ] alias tables (old ids stay aliases; reads and writes follow them): source citekey, article slug, event id, goal
      slug, place id
- [ ] merge rules per kind (planner stages, folds, questions, 3-way text) and merge follow-ups on the work lists
- [ ] Markdown mirror notes (sources, articles, queues, goals export) and seed import of a mirror tree
- [ ] lint (34 rules): dangling-edges, unresolved-short-citekeys, no-findings, no-period, no-regions, empty-summary,
      unassessed-status, duplicate-doi, duplicate-sha256, orphan-sources, stale-chunks, undated-findings,
      unlocated-findings, legacy-figure-links, dangling-article-links, non-canonical-tag, missing-year,
      year-citekey-mismatch, author-pipe, article-filler, article-uncited-paragraph, article-thin-summary,
      article-critique-pairing, superseded-without-edge, article-markdown, note-markdown, finding-geocode,
      finding-unplaced, place-kind, place-grid-point, place-imported-point-area, finding-placeholder, media-licence,
      event-correction-conflict; with safe fixes
- [ ] backup (pg_dump -Fc, SHA-256, housekeeping), restore that quiesces workers and holds writes (G89/G90/G123),
      vacuum/reindex, storage figures for About › Storage, one server per database (advisory lock)

## Named stores on disk (`util.storage.Location`)

- [ ] IngestOriginals, Spool, Basemap (vector, labels, terrain, bathymetry PMTiles and caches), Backups, Bundles,
      GazetteerExtracts/Folder/Drop/Seed, AgentHomes, CodexSessions, Plugins, RelinkKit, Install, Logs (structured
      JSON lines, 1 GB cap), UserConfig (`histmersion.conf` and `.bak`), Scratch, DatabaseCluster, CorpusFolder,
      Converter, Toolchain, Executables, Postgres, PostgresTools, CacheDirectory, DataDirectory
- [ ] binary data inside the database: `assets.bytes` and `assets.thumb` (bytea)
