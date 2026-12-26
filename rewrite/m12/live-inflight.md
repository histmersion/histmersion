# M12 S1 prep: in-flight state in the live data, and whether next resumes it (2026-12-23)

This is the live-data half of [continuation-plan.md](continuation-plan.md). That plan listed the kinds of in-flight work
(C1–C37) from ledgers. This document counts what the owner's live database **actually holds today** and checks, for
every shape present, whether next reads it, registers its workflow at the stored version, and has a resume path with a
test.

**Method.** Read-only `query` MCP tool against the live database (SELECT only, small grouped queries), on 2026-12-23
between about 15:10 and 15:25 CET. The live server was running during the census, so run and approval counts move by
a few rows between queries. For example, compile run `0b964057…` was `waiting` on approval 3663, and three minutes
later it was `done` with 3663 auto-approved. The counts are a snapshot, not a cut-over census. Nothing was written.

**Code read.** `origin/next` at `dc2065c47b`, and the M9 stack `m9-stack` at `86f680f2b2` (225 commits ahead of
next: S7b–S13, including managers, scheduler, focus and autopilot). Paths below are on `m9-stack` unless marked
*next*. On `next` alone, every automation reader is still missing ([continuation-plan §1.6](continuation-plan.md)).
So every **Covered** verdict below assumes the M9 stack lands unchanged.

Verdicts:

- **Covered**: the reader accepts every live shape, the workflow and version are registered, and a resume test exists.
- **Gap**: something is missing. The gap names what.
- **Unknown**: this cannot be decided from code and SELECTs. S1 must check it on the restored copy.

## 1. Census

### 1.1 Jobs (`jobs`)

| kind | non-terminal rows | terminal rows (for scale) |
|---|---|---|
| `agent` (runs) | **65**: 59 `waiting`, 4 `paused`, 2 `running` (at 15:13; see 1.2) | 13 436 done, 27 failed, 5 cancelled |
| `ingest`, `reocr`, `media-import`, `events-*`, `site-types`, `basemap-fetch`, `init`, `vacuum`, `acquire_recheck` | **0** (no `queued`, `running` or `paused` one-piece job) | 1 441 done, 83 failed |

So the one-piece reconciliation questions (continuation plan §3 item 3 and §4.2 item 1, the `paused` one-piece jobs)
have **nothing to act on today**. They still matter at cut-over if a job is started in the meantime. The drain covers
that.

### 1.2 Runs in flight: pipeline, version, state

| pipeline | stored version | waiting | paused | running | origin | registered on the stack at |
|---|---|---|---|---|---|---|
| `plan-goal` | 1 | 58 | 1 | – | manager (seed) | `GoalPlanning.scala:87`, `Version(1)` |
| `compile-article` | 2 | 1 (transient) | 1 | – | manager (seed) | `CompileArticle.scala:139`, `Version(2)` |
| `review-article` | 6 | – | 2 | 2 | manager (review) | `ReviewArticle.scala:806`, `Version(6)` |
| `acquisition-sweep` | 1 | – | – | 1 (at 15:13) | manager (watch) | `AcquisitionSweep.scala:152`, `Version(1)` |
| `propose-articles` | 1 | – | – | 0–1 (it moves) | manager (seed) | `ProposeArticles.scala:73`, `Version(1)` |

Every version ever stored for these pipelines: `acquisition-sweep` 1, `compile-article` 2, `currency-check` 1,
`enrich-source` 2, `plan-goal` 1, `propose-articles` 1, `review-article` 1/3/4/5/6. The older review versions (1, 3,
4, 5) appear only on terminal runs, the newest from 2026-10-18. **Every live run's `pipeline_version` equals the
version the stack registers**, so no live run would be failed with `PipelineChanged` (continuation plan §4.2 item 2).
`currency-check` (v1) and `enrich-source` (v2) start many times a day and match too. `infer-filter` has no stored run.

All 65 runs have `origin = manager` and a `manager_id`. None has `resume_at`. `detail` is NULL. `params` uses only
the keys `fix`, `rounds`, `title`, `kind`, `query`, `tags`, `topics`, `chainReview`, `subGoals`, `autoIngest` and
`oaBacklog`. That is the union over 30 days of agent runs, and it is a subset of `RunOptions`
(`automation/model/.../agents/RunOptions.scala:10`; `RunOptionsParserSuite` "all retained parameter fields parse").
`creator` always has the keys `{agent, kind, plugin, surface, workflow}` (`StoredCreator.scala`; `StoredCreatorSuite`).

The four **paused** runs are old. Each was halted by a provider failure, which needs a person to resume it:

| run | pipeline | target | since | halted at | cause |
|---|---|---|---|---|---|
| `306672f9…` | plan-goal | goal `myth-comparison-evidence` | 2026-10-21 | `propose` (failed, attempt 1) | codex timeout 1800 s |
| `8a22544a…` | review-article | `toporov-comparative-reconstruction-and-evidence` | 2026-10-25 | `cold-reader-1` (one done, one failed attempt) | haiku output cap 16 000 |
| `f66d6e66…` | review-article | `vishap-symbolism-and-ritual-chronology` | 2026-10-25 | `cold-reader-check-2` (round 2 re-check) | haiku output cap 16 000 |
| `c4bebd5c…` | compile-article | `phrygian-inscriptions-and-attestation-limits` | 2026-11-23 | `extract-6` (failed; extract-1…5 done) | codex timeout 1800 s |

Their `error` has one shape: a one-entry array `{group: Run, case: Halted, data: {cause: Provider, why: {group:
Stored, case: Unrecognised, data: {text}, text}}, text}`. The failed step rows hold `Stored/Unrecognised` (no output)
or `Run/AtStep` (with output).

### 1.3 Checkpoints of the in-flight runs (`agent_steps`, `status = done`)

Step names, after collapsing `-<n>`, and the top-level keys of `output`:

| pipeline | step | output keys |
|---|---|---|
| plan-goal | `load` | children, linked, notes, periodEnd, periodStart, queries, regions, slug, tags, tags0, title, topics |
| plan-goal | `propose` | dropped, queries, rationale, subGoals, works |
| plan-goal | `verify` | dropped, goal, queries, rationale, subGoals, works |
| compile-article | `snapshot` | body, filter, kind, mode, query, reasons, slug, tags, title, topics, updatedAt |
| compile-article | `filter` | filter, sources, toExtract, total |
| compile-article | `extract-N` (up to 11) | citekey, claims, notUsed |
| compile-article | `evidence` | claims, disputed, edges, filter, notUsed, sources, total |
| compile-article | `draft` | cited, filter, kind, mode, notUsed, problems, reasons, section, slug, summary, text, title |
| review-article | `ledger`, `ledger-N` | entries, lessons, slug, task |
| review-article | `snapshot-N` | body, cited, coverage, critiques, kind, slug, title, truncated, updatedAt |
| review-article | `mechanical-N`, `proposals-N` | (JSON array) |
| review-article | `rules-N`, `skeptic-N`, `cold-reader-N` | checks, emptySlots, explainBack, findings, notMaterial, proposals, reviewer, spotChecks, verdict |
| review-article | `rules-check-N`, `skeptic-check-N` | checks, findings, lessons, reviewer |
| review-article | `merge-N` | deferred, emptySlots, explainBack, findings, proposals, round, verdict |
| review-article | `fixer-N` | applied, body, edits, notFixed, notes, pairsAside, reasons, rejected, repaired, repairs, setAside, unresolvedMoved, unverified, wontFix, wordsAfter, wordsBefore |
| review-article | `patch-N` | conflict, previousVersion, written |

Every attempt of an in-flight run is attempt 1. Over 14 days the other live pipelines write the following steps:
acquisition-sweep `discover, rank, seen, backlog, queue, ingest, close`; currency-check `load, assess, followups,
close`; enrich-source `load, metadata, classify, findings-N, geocode, notes, patch, refs, assess, status, close`;
propose-articles `load, propose, record, close`; compile-article also `approve, write, review, close`; review-article
also `cold-reader-check-N`, `record`. The stack names exactly these checkpoints: `Checkpoint.Name(...)` in each
workflow file, and `ReviewArticle.Step` (`ReviewArticle.scala:283–305`, `cold-reader-check-2` =
`recheck(ColdReader, 2)`).

### 1.4 Approvals (`approvals`)

| kind | open | decided | open: who opened it, run state |
|---|---|---|---|
| `edge` | **139** (134 challenges, 3 refutes, 2 updates) | 85 approved, 26 rejected | currency-check 106, review-article 33; all their runs `done` |
| `goal-plan` | **58** | 150 approved | plan-goal; all 58 runs `waiting`; `seq = 4` (the step after `verify`, seq 3), `subject` set |
| `status-change` | **11** (`status = contested`) | 17 approved, 2 rejected | enrich-source; runs `done` |
| `article-publish` | 0 (they are auto-approved within minutes) | 1 677 approved, 7 rejected | compile-article |
| `article-plan` | 0 | 1 437 approved | propose-articles |
| `hint-effect` | 0 | 0 | – |

Proposal keys: edge and status-change both have `{citekey, edgeKind, evidence, kind, quote, status, target}`.
goal-plan has `{dropped, goal, queries, rationale, subGoals, works}`. article-publish has the draft's keys (above).
article-plan has `{articles, dropped, goal, rationale}`. `creator` comes in two forms: `{kind: automated, surface,
workflow}` and the same plus `agent: {kind: model|code, model: null, provider: null, definition: null}` and `plugin`.

### 1.5 Managers, items, hints, events, schedules

| table | live content |
|---|---|
| `agent_managers` | 425, all `active`, none `pause_runs`: 1 `enrich` (config `{}`), 1 `review` (`{extendMinNew, maxRuns}`), 209 `seed:<goal>` (`{}`), 214 `watch:<goal>` (`{autoIngest, autoIngestPerDay}`). Every `cursor` is `{}`. Crons: seed 209 × `M H * * DOW`; watch 199 × `M H * * DOW`, 10 × `@weekly`, 5 × `M H DOM * *`. `next_tick_at` runs from 2026-12-23 15:40 to 2027-01-19. `creator` is `{kind}` only |
| `manager_items` | not settled: **plan-goal 59 active** (58 → waiting run, 1 → paused run); **article-review 5 active** (2 paused, 3 running runs); **article-compile 2 active**; **propose-articles 1 active + 138 pending** (80 with a `run_id` of a `done` run, 58 without); **acquisition-sweep 1 active + 36 pending** (each `run_id` → done); **currency-check 71 pending** (run_id → done). Settled: done 5 670, stopped 289 (240 oa-ingest sent to the acquisition list, 33 review "MAJORs did not go down", 16 compile "nothing compiled"), failed 1. **No `hold`** on any row. **No `not_before`** except on 1 stopped row. State keys: `history, reopened` on every row, plus `spec` (article-compile), `before, pairsBefore` (5 active article-review) and `oa` (oa-ingest) |
| `manager_hints`, `manager_hint_uses` | **0 rows** (the 3 `hint` events are from 2026-10-24) |
| `manager_events` | 634 k rows. Kinds: approval 520 k, starved 41 k, evaluated 20 k, autopilot 16 k, settled 15 k, started 13 k, swept 4.5 k, cron 3.8 k, held 943, ingested 585, paused 207, stopped 92, stall 19, hint 3 |
| `goal_schedules` | **0 rows**. The legacy conversion (continuation plan §3 item 5) has nothing to convert |

### 1.6 Autopilot, focus, goals, work lists, other state

| table | live content |
|---|---|
| `agent_autopilot` | `enabled = true`, `paused = {}`, `max_active_goals = 10`, `scheduler_strategy` NULL (the default), no drain. `last_ensure_at` 15:09, `last_backup_at` and `last_lint_at` 03:56, `last_digest_at` 08:00 (all 2026-12-23) |
| `goal_focus` | 13 rows, **all left** (`left_at` 2026-10-24, "the autopilot is off"). None active or pinned |
| `goals` | 214: 82 `seeding` (59 without a plan, the 58 waiting plus 1 paused plan-goal), 119 `reviewed`, 13 `compiled`. Every stored `plan` has the keys `{dropped, goal, queries, rationale, subGoals, works}` |
| `queue_items` (open) | acquire 449, tasks 108, log 20 635 (the log is never closed). Creator forms: `manual{kind, surface}`, `unknown{kind}`, `unknown{job, kind}`, `automated{kind, workflow}`, `automated{agent, kind, plugin[, surface], workflow}` |
| `candidate_watches` | 10 170 watermarks over openalex author/citing/query, arxiv, core, crossref and europepmc. 5 950 have a `last_error`: an array of `{group, case, data, text}` with `Stored/Unrecognised` and `Upstream/Http/Unasked/Unreachable` (europepmc has a NULL watermark on every row) |
| `plan_pools` | `claude-plan` (floors `five_hour=25, seven_day=40`), `chatgpt-plan` (`10080m=0, 300m=0`, plan type `prolite`). **Neither held**, no refusal |
| `agent_leases` | 1 row, `agents`, held by the live server (15-minute renewal) |
| `agent_allowances`, `agent_state`, `merge_sessions` | **0 rows** each |
| `agent_role_chains` | 8 rows |
| `review_ledgers` | 1 689 |
| `acquire_attempts` | 2 261 |
| `event_import_parts` | 29, all done |
| `event_link_candidates` | 4 435 `proposed`, 127 `confirmed` (a decidable list, not a running job) |
| `corrections` | 0 rows |
| `upstream_quota` | no row blocked now |

The acquire spool (`acquire.spool-dir`) and the live config value of that key are files, not rows. **Unknown** from
SQL (continuation plan §4.2 item 6). S1's census lists them.

## 2. Verdicts

| # | live in-flight state | reader that accepts it (+ test) | workflow + version | resume path (+ test) | verdict |
|---|---|---|---|---|---|
| L1 | 58 `waiting` plan-goal runs, each with a **master-opened** open `goal-plan` approval (seq 4, subject set), checkpoints load/propose/verify done | runs: `RunJobRow` (`util/jobs/infra/.../stored/RunJobRow.scala`; `PostgresRunSuite`); checkpoints: `GoalCheckpointsSuite` "master's goal-planning checkpoints read as their steps' values"; proposal: `ProposalWritingSuite` "a goal plan retains nested goals…" | `plan-goal` v1 | `Engine.resumeDue` (`Engine.scala:339`) → `RunApprovalStore.ready`/`forStep(run, seq)` (`approvals/RunApprovalStore.scala:29,37`); `RunApprovalContract` "blocking decisions survive restart…"; `GoalWorkflowReplay` `Start.MasterPaused` | **Covered** (2026-12-26, branch `m9-resume-gate`). `CurrencyWorkflowContract`'s five `L1:` cases on both twins (`GoalWorkflowReplay.resumeWaitingByMaster`). The Postgres twin writes the rows with master's own statements (`MasterWaitingRuns.Postgres`: `JobRepo.insertRun`, `agent_steps` for `load`/`propose`/`verify` at seq 1–3, `openForStep` at seq 4 with master's automated creator, the `waiting` transition with its progress line, `decide` and the wake). The cases: an open approval approved on next, an open one rejected on next, one master approved while the run still waited, and one approved or rejected and re-queued by master. Each run ends `done` with no model call or selection. It has one approval in all (master's, `approve` naming its id and note) and `approve`/`apply` at seq 4–5, each once. Approved, it creates the sub-goal and one acquisition item; rejected, it creates nothing. A later `resumeDue` changes nothing. The autopilot's max-unfinished-goals gate (`CheckedDecisionsContract` "goal plans wait untouched while more planned goals than max-unfinished-goals…") keeps them waiting, as on master |
| L2 | `waiting` compile-article runs on an `article-publish` approval (transient; auto-approved within minutes) | `CompileCheckpointsSuite` (snapshot, filter, extract, evidence, draft) | `compile-article` v2 | `CompileWorkflowContract` (fresh runs only) | **Covered** (2026-12-26, branch `m9-resume-gate`). `CompileWorkflowContract`'s three `L2:` cases on both twins. Master's `snapshot`…`draft` documents are at seq 1–6 and its `article-publish` approval at seq 7, whose proposal is the draft. The Postgres twin uses master's statements, as for L1. The cases: approved on next, rejected on next, and approved and re-queued by master. Each run ends `done` with no model call, one approval and `approve`/`write`/`review`/`close` at seq 7–10. Approved, it writes the article once, chains one review-article run, links the goal and logs once. Rejected, it writes nothing, chains no review and logs why. A later `resumeDue` changes nothing |
| L3 | paused plan-goal at a failed `propose` | `GoalCheckpointsSuite`; error column: `StoredEntry.canonical` (`StoredEntrySuite`, `RunServiceContract` "every former run problem…") | v1 | person resume: `Engine.control(Resume)`; failed-then-retried propose: `GoalWorkflowReplay` `Start.Fresh` (load, propose ✗, propose, …); `RunStepsSuite` "resuming a paused model starts fresh feedback…" | **Covered** |
| L4 | paused compile-article at a failed `extract-6` (extract-1…5 done) | `CompileCheckpointsSuite` "master's filter, extraction and evidence checkpoints…" | v2 | `CompileWorkflowContract` "a master compile run paused after extract-1 continues at extract-2…" | **Covered** (the same path, at index 6) |
| L5 | paused review-article at `cold-reader-1` (round 1) and at `cold-reader-check-2` (round 2 re-check) | `ReviewCheckpointsSuite` "a run paused at skeptic-check-2 reads every recorded step…", "…in every recorded version" | v6 | `ReviewWorkflowContract` "a master fix run paused at skeptic-check-2 asks only the skeptic's re-check…", "a master review run stopped after merge-1…" | **Covered** (the cold-reader cases are siblings of the skeptic case through `ReviewArticle.Step.panel`/`recheck`) |
| L6 | `running` runs at stop time (review-article, acquisition-sweep, propose-articles), origin `manager` | `RunJobRow` | v6 / v1 / v1 | `Engine.reconcile` (`Engine.scala:311`): paused `interrupted`, `resume_at = now + interrupted-resume-minutes` because `manager` is `Origin.Mode.Automatic` (`util/jobs/model/.../RunJobs.scala:143`); then `resumeDue`. `RunReplayContract` "frozen engine projection: unattended runs requeue after recovery…"; master-paused replays: `AcquisitionWorkflowReplay`, `ProposeWorkflowContract` "a master propose-articles run stopped after propose…" | **Covered** |
| L7 | open `edge` (139) and `status-change` (11) approvals from finished runs | `ProposalWritingSuite` "new source proposals use the retained reader…", "the retained source payload shape is still readable…" | n/a | decide: `ApprovalServiceContract` Q7, `ApprovalEffectsContract` "an edge proposal applies only its edge, and a status proposal only its status" | **Covered** |
| L8 | approval creators (the two forms in 1.4) and job and queue creators | `StoredCreator.creator` (`util/database/infra/.../stored/StoredCreator.scala`): `automated` with `agent.kind = model` and null model/provider maps to `Creator.Agent.RunModels(None)`, and `unknown{job}` maps to `Creator.Unknown(job)`; `StoredCreatorSuite` | n/a | n/a | **Covered** |
| L9 | 425 active managers: configs `{}`, `{extendMinNew, maxRuns}`, `{autoIngest, autoIngestPerDay}`; cursor `{}`; the three cron forms | `ConfigDocument` (every field optional; `automation/infra/.../stored/ConfigDocument.scala`), `StoredManagerShapesSuite`; crons `CronLawSuite` "macros and UTC… @weekly", "day-of-month OR day-of-week…" | kinds `enrich`, `review`, `seed`, `watch` registered (`EnrichKind`, `ReviewManagerKind`, `SeedManagerKind`, `WatchKind`; `Composition.scala` `managerKinds`) | `ManagerContinuationSuite` "one tick over master-shaped rows continues every manager, item, hold, cron…"; `CronLawSuite` "a due cron fires once however many firings were missed" | **Covered** |
| L10 | items: active items whose run is waiting/paused/running; pending items with a `run_id` naming a **done** run (187); state keys `history, reopened, spec, before, pairsBefore, oa` | `ItemStateDocument` (`StoredManagerShapesSuite` "every key of a stored item state is claimed by exactly one item kind's codec"); `spec`: `PlannedCompiles` test (commit `0580ca7e79`) | item kinds known: source-enrich, article-review/extend, article-compile, plan-goal, propose-articles, acquisition-sweep, currency-check, oa-ingest | `ManagerContinuationSuite` (active + done run → done; active orphan → requeued; pending with `not_before`); `ResearchKindsContract`, `LibraryKindsContract` | **Unknown.** The continuation suite runs scripted kinds over synthetic items. No test seeds a **pending item whose `run_id` names an earlier done run** (187 live rows), and none runs the registered kinds over census-shaped items. S1's tick on the restored copy decides it. A golden in `ManagerContinuationSuite` closes it beforehand |
| L11 | holds, hints, hint uses, goal_schedules | `HoldDocument`, `HintEffectDocument` (`StoredManagerShapesSuite`) | – | `ManagerContinuationSuite` | **Covered**, and nothing in the live data exercises it (all 0 rows) |
| L12 | autopilot row (enabled, empty paused list, max_active_goals 10, NULL strategy, last_* cadences, digest today) | `PostgresAutopilotRepository`, `PostgresSchedulerRepository.chosen` (NULL means no choice: the default strategy); `PostgresAutopilotServiceSuite` "continuation: master's stored switch, paused list, drain and cadences…" | – | cadences: `AutopilotUpkeepSuite` "ensure is due every ensure-minutes…"; digest: `AutopilotGatesLawSuite` "once written… not due again the same day", `ApprovalDigestTickSuite` | **Covered** |
| L13 | goal_focus: 13 left rows | `PostgresFocusRepository`; `FocusServiceContract` "a goal joins and leaves the focus once each, with when and why" | – | `GoalFocusLawSuite` | **Covered** |
| L14 | goals with and without a plan; 59 seeding goals waiting on L1 | `PostgresGoalRepository` (*next*, M9 S2); plan shape as goal-plan proposal | – | follows L1 | **Covered** (the read), and the outcome follows L1 |
| L15 | open work lists (acquire 449, tasks 108, log 20 635) | `PostgresQueueRepository` (*next*); `QueueFileSuite` | – | no resume needed (C19, C23) | **Covered** |
| L16 | candidate watch watermarks and `last_error` arrays | `WatchRow` + `IssueRow` (`library/infra/.../stored/WatchRow.scala`, `IssueRow.scala`), which take any `{group, case, data, text}` | `acquisition-sweep` v1 | `AcquisitionWorkflowReplay` | **Gap (small).** No test reads a stored `last_error` (no suite names `WatchRow` or `candidate_watches`). The decoder is generic and every live entry has the four keys, so the risk is low, but 5 950 rows depend on it. Add a golden with the four live `group/case` pairs and a NULL watermark |
| L17 | plan pools (not held), plan-quota pauses | `PostgresPlanPoolRepository` (S6) | – | a run paused on a pool resumes through `Halt.Pause(_, until)` → `resume_at` → `resumeDue`; the `PlanQuotaRunSuite` blocks are still `notYet` in `rewrite/m9/acceptance.md:255–264` (S9) | **Unknown.** No live run is paused on a pool and no pool is held, so there is nothing to resume today. It becomes a gap only if a pool is held at cut-over. S1 checks it with a held pool |
| L18 | one-piece jobs | `PostgresJobRepository` (*next*) | – | `Composition.recoverKinds` (*next*) | **Covered**, and nothing is in flight (0 rows) |
| L19 | lease | `LeaseService` (*next*) | – | `DurableWorkerContract` Q3, `LeaseKeeperSuite` | **Covered** |
| L20 | **registration at run time** of all seven live pipelines | – | the programs and definitions are registered only when their inputs are `Some`: `agentRegistry` (`Composition.scala:2200–2216`) is built from `currencyWorkflow`, `goalWorkflow`, `enrichWorkflow`, `acquisitionWorkflow` (`:1951–2045`) and the research ones (`:2082–2176`), each guarded by `modelChoice` (`:1792`, `None` without `modelSpending`) and by its settings | `resumeDue` and the worker skip unregistered pipelines (`Engine.scala:343`; `RunServiceContract` "a bounded worker queue selects only registered pipelines…"), so an unregistered run waits safely, but it never resumes | **Unknown.** S1 must start next on the owner's real `histmersion.conf` and show that `/api/agents` (or the run surface) lists all seven pipelines with the versions above. If one is absent, the 58 waiting plan-goal runs, for example, would sit there |

## 3. Gaps and what closes each

1. **L1/L2: resume from master's `waiting` state.** Add a `GoalWorkflowReplay` start, `Start.MasterWaiting`, that seeds
   the live shape. That is master's load, propose and verify checkpoints (seq 1–3, the 1.3 keys) and an open
   `goal-plan` approval with `job_id`, `seq = 4`, `subject` and the 1.4 proposal and creator. Then: decide it on next,
   `resumeDue`, execute, and assert no model call, one approval in total (the master one, now decided), and that the
   checkpoints `approve` and `apply` are appended at seq 4–5. Add the same for compile-article at `approve` with a
   master-opened `article-publish`. Owner slice: M9 S8/S9 follow-up on the stack. Without it, 58 runs (27 % of all
   goals) depend on an untested seq match. **Done 2026-12-26** (branch `m9-resume-gate`): see the L1 and L2 rows. No
   code change was needed; next's `RunApprovalStore.forStep` finds master's approval at the same seq.
2. **L16: candidate-watch error golden** (`library/infra`, beside `AcquisitionCheckpointsSuite`). It needs one row per
   live `group/case` pair and a NULL watermark.
3. **L10: a pending item with a stale `run_id`** added to `ManagerContinuationSuite`'s master-shaped rows. It must show
   the tick neither treats the done run as the item's live run nor settles the item from it.

No live run has a missing or mismatched pipeline version. No live row uses a shape the stack's strict decoders were
not written for. Hints, holds, goal schedules, allowances, agent state, merge sessions and in-flight one-piece jobs are
all empty in the live data.

## 4. What S1 still has to observe (Unknown)

- L20: all seven pipelines registered under the owner's real config (with `modelSpending` configured).
- L10: one supervisor tick on the restored copy, with the census of items by `(kind, status)` before and after.
  Expected: nothing settles except by its own rule, and the 187 pending items with old `run_id`s are scheduled, not
  closed.
- L17: if a pool is held at cut-over, a pool-paused run requeues at the reset.
- The spool directory and `acquire.spool-dir` (files).
- Run and approval counts at the actual cut-over. This census moved by several rows in ten minutes, so S1 takes its
  own census after the drain ([continuation plan §5 step 2](continuation-plan.md)).

## 5. For the owner

The four paused runs in 1.2 have waited 1–2 months for a person (two provider timeouts, two output caps). Next keeps
them paused, as master does, so nothing is lost. Before the cut-over, resume or cancel them. Their manager items stay
`active` until then, and each keeps its goal or article "in progress".
