# M9 S11–S13 plan: managers, the scheduler and focus, the autopilot (written 2026-12-22)

This plan details three rows of [the M9 plan](plan.md) §2: **S11** (managers, supervisor, hints, holds, retries,
cron), **S12** (the non-blocking scheduler and goal focus) and **S13** (autopilot, drain, automatic decisions,
housework). A build lane can start from it as soon as S9 and S10 are on the stack. It changes no code.

The bar is the owner's of 2026-12-22 (`git show parity-functional:rewrite/m12/plan.md` §0, the roadmap's "What
parity means"): every capability of master, or its agreed replacement; no data lost; research in flight resumes after
the cut-over. Answers and REST/MCP/CLI shapes need not match master. The proof is law, property and contract tests,
not replays of master's transcripts. Where `acceptance.md` §2.1 lists transcript sections for these slices, they are
read as a **specification of behaviour** (Q4, #626). A lane writes its own scenario test for each one. Comparing
transcripts is no longer the gate. A forward migration (V118+) may ship with the cut-over if it is rehearsed on a
restored copy and has its data check (migration §2/§3 as amended in the pending M12 plan).

References: **M:** is master at `origin/master`, with roots `C` = `modules/core/src/main/scala/com/histmersion`,
`S` = `modules/server/src/main/scala/com/histmersion`, `D` = `modules/db/src/main/scala/com/histmersion`, `A` =
`modules/api/src/main/scala/com/histmersion/api`, `L` = `modules/cli/src/main/scala/com/histmersion/cli`, `K` =
`modules/config/src/main/scala/com/histmersion/config`. **N:** is the M9 stack at `m9-s9-snap`. `am`, `ai`, `aw`,
`as`, `ac` and `av` are `modules/automation/{model,infra,wire,surface,config,verified}`.

## 0. What the stack already gives these slices

| on N | what it is | what S11–S13 do with it |
|---|---|---|
| `am/.../workflows/ManagerKindDefinition.scala` | **a stub**: `kind`, `items`, `cron`. `Workflows.of` refuses duplicate kinds and item kinds | S11 replaces it with the full protocol (§1.2). The registry checks stay |
| `am/.../workflows/ObjectiveProgress.scala` | stub: `objective` only | S12 extends it with batched goal facts (§2.2). S10 implements research's side |
| `am/.../workflows/ApprovalEffect.scala` (`Transactional`) | S8's effect port; atomic final decision (Q7, ADR 0099) | S11 registers `hint-effect` and the article-plan consumer. S13 uses it for automatic decisions |
| `am/.../approvals/{ApprovalService,DecisionPolicy}` | atomic decide, automatic/person buckets (#148), `deadline` (#72); **runtime automatic authority is empty**, so no unattended decision is possible | S13 adds the system principal (Q5) and the sweep |
| `as/.../approvals/ApprovalControllers` | list, decide, digest, decide-all on REST/MCP/CLI | S13 adds the once-a-day digest worklog tick only |
| `am/.../agents/{Engine,RunService,LeaseService,RunSupervisor}` | durable runs. `RunService.start(lease, request)` inserts a **queued** run inside the ambient transaction, fenced by the lease. `RunJobs.Specification` carries `goal`, `manager`, `managerItem`; `RunJobs.Origin` has `scheduler`/`manager`/`ingest` as automatic | the dispatch transaction (§1.3). Commit-before-submit comes free: the engine's worker executes queued runs |
| `am/.../subjects/{Item,Autopilot,SubjectService,Subject.Repository}` | M4's **read ports** over `manager_items` and `agent_autopilot` (the library's recheck reads `Autopilot.Facts`: enabled, draining, oa-ingest backlog, ingested today) | stay as narrow read ports. S11/S13 own the writes; one table, one writer |
| `am/.../goals/{GoalService,StoredGoal}`, `ai/.../stored/GoalWatch.scala` | goals with `schedules` **projected from the watcher managers' config** (`GoalWatch.read`) | S11 makes goal-schedule writes manager operations; the projection stays |
| `modules/library/model/.../acquisition/{Recheck,Rechecking}.scala` | the acquisition list's legal re-check (M4), already on a `Scope.retrying` worker (`N:modules/server/.../Serving.scala` ~1905), already under `Recheck.shared(Autopilot.Facts, …)` | S13 checks it against the drain and the shared allowance; nothing is ported again |
| `modules/library/model/.../workflows/AutoEnrich.scala` (S9) | the ingest hook's decision | S11 delivers its "item, no run" path into the enrich manager |
| `modules/util/settings/config/src/main/resources/reference.conf` lines ~1735–2010 | every `agents.managers.*`, `agents.scheduler.*`, `agents.autopilot.*`, `agents.approvals.*`, `agents.seed.*`, `agents.review.*`, `agents.enrich.*` key, carried from master | no config **readers** exist yet (`ac` has none for managers/scheduler/autopilot); each slice adds them |
| `V109__schema.sql` + `V115`/`V116` | `agent_managers`, `manager_items`, `manager_hints`, `manager_hint_uses`, `manager_events`, `agent_autopilot` (singleton), `goal_focus`, `goal_schedules`, `jobs.manager_id/manager_item`; creators on managers/hints/schedules | adopted unchanged (§4.2) |
| `domain-kernel/.../principal/Principal.scala` | `Person`, `Local`, `Anonymous`. **No system principal.** Automation writes run under `Granted.ResearchWrite` | Q5 adds a system principal before any unattended pass (§4.1) |

Not on N, and owned here: the manager model, service, repository, supervisor, cron, hints and four kinds (S11); the
scheduler policy and service, the focus service, the stall report (S12); the autopilot switch/mode/ensure/advance,
drain, the automatic decision sweep, the digest tick, the ingest backlog, repair-acquire, sourceless seeding and
housekeeping (S13). Master's stored-shape goldens (`M:modules/db/src/test/resources/stored-shapes/{agent-managers-config,
manager-items-hold,manager-items-state,manager-hints-effect,approvals-proposal-hint}{,-dropnulls}.jsonl`) are not on N
yet. S11 copies them.

## 1. S11 — managers, supervisor, hints, holds, retries, cron

### 1.1 Capabilities on master

| capability | master source |
|---|---|
| Manager records: id, kind (`review`, `enrich`, `seed:<goal>`, `watch:<goal>`), goal, state active/paused/stopped, `pause_runs`, saved config over the kind's defaults, cron, `next_tick_at`, status line, creator | `M:S/domain/automation/managers/{ManagerService,ManagerRecord}.scala`, `M:D/domain/automation/managers/ManagerRepo.scala`, `M:A/automation/Managers.scala` (`ManagerConfig` l.200, `ManagerInfo` l.560) |
| Library-wide `review` and `enrich` created **paused** at start (idempotent); a goal's `seed:`/`watch:` created paused | `ManagerSupervisor.ensureDefaults/ensure` (`M:S/.../managers/ManagerSupervisor.scala` l.144–172) |
| CRUD: create (with checked cron), update (config replaced, cron), delete, pause / pause with its runs / resume / stop (cancels its runs and open items), list, detail (items in flight, hints, events) | `ManagersControllers.{create,update,delete,action,get,list}` (`M:S/.../managers/ManagersControllers.scala` l.169–660); `M:A/automation/ManagersApi.scala` |
| Items: kinds `article-review`, `infer-filter`, `article-extend`, `source-enrich`, `propose-articles`, `article-compile`, `plan-goal`, `acquisition-sweep`, `currency-check`, `oa-ingest`; status pending/held/active/done/stopped/failed/cancelled; priority, attempts, failures, `not_before`, hold, kind state, outcome, origin (selection/person/chain/hint/ingest/cron); unique per (manager, kind, target) | `Managers.scala` l.51–115, `ItemState` l.671, `Hold` l.614; `ManagerRepo` |
| Add/enqueue: on one manager, or `POST /api/agents/enqueue` routed to the right manager (review/extend/enrich/seed); a settled item reopened; priority raised to the greater; the kind expands targets and says what it skipped | `ManagersControllers.{addItem,enqueue}` l.728–850, `ManagerKindDefinition.{target,expand,added}` |
| Item patch: hold (until a date, until a source exists, reason), release, skip (cancels its run), reopen (counters reset), priority | `ManagersControllers.patchItem` l.855–1015; `M:L/commandline/ManagerArgs.scala` l.200–222 |
| The tick, in this order: goal-schedule conversion; autopilot; automatic approvals (not while draining); digest; per manager evaluate then release holds; each kind's housework; per live manager cron then refill; focus; the central scheduler's dispatch; plan-pool refresh; drain; hourly event pruning (`keep-events-days`). One failing manager or item never stops the tick | `ManagerSupervisor.tick` l.241–298 |
| Evaluate exactly once per run (`evaluated_run`): a run row gone → requeue; else the kind's `evaluate` over `ManagerPolicy.evaluateStep` → Again / Done / Stop with a task / Retry with backoff / Wait on an approval | `ManagerSupervisor.{evaluate,evaluateStep,retry}` l.326–500; `M:C/domain/ManagerPolicy.scala` l.259–375 |
| Retries: `backoff = base·2^(failures−1)` minutes capped at `max-backoff-minutes`; stop after `max-failures` | `ManagerPolicy.backoff` l.283 |
| Holds released by date, by the source existing, by the approval being decided (approved → done; an approved plan becomes compile items; rejected/failed → stopped) | `ManagerSupervisor.{releaseHolds,settleOnApproval,applyPlan}` l.556–672; `ManagerPolicy.released` l.477 |
| Cron: five fields in UTC or `@daily/@weekly/@monthly`; checked against `min-interval-minutes`; due → fire once (a firing missed while paused fires once), `next_tick_at` moved on; never scheduled → record the first firing; the enrich manager has none | `M:C/domain/Cron.scala`, `ManagerPolicy.{cronStep,checkCron}` l.192–231, `ManagerSupervisor.fireCron` l.742 |
| Dispatch as ONE transaction (run row, item CAS to active, the hints the run reached, the event), submitted after commit; the manager's model overrides go to the roles its pipeline uses | `ManagerSupervisor.start` l.910–985 |
| Never on a target another unsettled run writes; a review waits for its article's open infer-filter item | `ManagerPolicy.{blocks,waitsFor}` l.383–406 |
| Daily cap: a manager's metered spend today against `dailyUsd` (else `agents.managers.daily-usd`); said once; raised → it goes on | `ManagerPolicy.{dailyCap,dailyBlock}` l.234–255 |
| Status line and events (`started`, `settled`, `evaluated`, `stopped`, `escalated`, `held`, `hint`, `paused`, `stall`, `starved`, `swept`, `ingested`, `cron`, `migrated`, `approval`, `autopilot`), keyset paging | `Managers.Feed` l.70–92, `ManagerPolicy.statusNote` l.501 |
| Hints: standing or once, manager-wide or about one item; a run's notes are the live standing hints plus unconsumed once-hints (`manager_hint_uses`); retire; a person's hint may carry an action (prioritise/hold/skip), a model may also propose `config`; nothing a model proposes applies before a person approves the `hint-effect` approval, which is re-checked against the manager as it is then | `ManagersControllers.{addHint,checkEffect,proposeEffect,applyProposal,applyEffect,deleteHint}` l.1016–1365; `ManagerPolicy.{matches,notesFor}` l.536–559; `M:C/domain/HintProposals.scala` |
| `hint-effect` v1 workflow (planner role, no tools; load · propose · record · close; dry records the approval it would open) | `M:S/.../managers/HintEffectPipeline.scala` |
| Goal schedules are watcher sweeps: list a goal's schedules, set one (checked cron, creates the paused `watch:<goal>` with that sweep), remove one (its open item cancelled); legacy `goal_schedules` rows converted to paused watchers, one transaction per goal, DELETE … RETURNING, idempotent, logged | `ManagersControllers.{goalSchedules,setSchedule,removeSchedule}` l.1367–1530; `ManagerSupervisor.migrateSchedules` l.674–735 |
| `POST /api/goals/areas`: a research area in one operation (goal, links, its managers) | `ManagersControllers.createArea` l.316–424 |
| Kinds: `enrich` (an enriched source settles without a run unless a person asked; an ingest adds an item, no run) | `M:S/domain/library/workflows/EnrichManagerKind.scala` |
| `watch:<goal>` (acquisition-sweep + currency-check items re-opened by cron, an open one left to finish; `@weekly` default; afterDone writes the sweep's event; auto-ingest per day). Its housework and backlog are S13's | `M:S/domain/library/workflows/WatchManagerKind.scala` |
| `review` (selection: open MAJORs, never reviewed, stale last; an infer-filter item first for an article with no filter; prioritise hints; low water and refill batch; stop rules: max runs per article, no progress, omission churn vs open critique pairs, reopen limit, escalation; extend; chain review) | `M:S/domain/research/workflows/ReviewManagerKind.scala`, `M:C/domain/research/workflows/ReviewManagerPolicy.scala` |
| `seed:<goal>` (plan-goal item first; propose-articles → article-plan approval → one compile item per approved article in plan order, idempotent → review item and goal link; a rejected plan compiles nothing; Extend queues the next proposal) | `M:S/domain/research/workflows/SeedManagerKind.scala` |
| Surfaces: REST `/api/agents/managers/**`, `/api/agents/enqueue`, `/api/goals/{slug}/schedules/**`; MCP `manager`, `goal_schedule`; CLI `agent manager …`, `agent enqueue`, `goal schedule …`; `run_status --manager` | `ManagersApi.scala`, `M:S/.../agents/AgentsTools.scala` l.276, l.445; `M:L/ManagerCmd.scala`, `ManagerArgs.scala` |

### 1.2 Where it goes in next

All automation code stays in automation parts and sees util only. Library and research implement the kinds. The
server only registers them.

- **am `domain.automation.managers`**
  - `Manager` (record; companion: `Id`, `Kind`, `State` enum, `PauseRuns`, `Config`, `StatusLine`)
  - `Manager.Item` (record; `Id`, `Status` enum with `transition(from, to)`, `Priority`, `Attempts`, `Failures`,
    `Origin` enum, `Outcome`, `Hold`, `State`). `State` is an **opaque canonical document plus the generic run marks**
    (below)
  - `Manager.Hint`, `Manager.Event` (with a `Feed` enum)
  - `ManagerService` (trait, private `Implementation` over `Transactor` + `Manager.Repository`, public `InMemory`
    over `SharedState[ManagerState]`), `ManagerState`, `Cron` (a `kindlings-parser` grammar; model parts may use
    `L.parser`, `project/enforcement/Architecture.scala` l.159), `CronStep`, `Supervisor`
  - `hints.{HintEffect, HintProposals, HintEffectWorkflow}`. The last is the automation-owned `WorkflowDefinition`
    `hint-effect` v1, plus its `ApprovalEffect.Transactional` for subject `hint-effect`
  - `Schedules`: a goal's sweeps as watcher operations, plus the legacy `goal_schedules` conversion
- **am `domain.automation.workflows.ManagerKindDefinition`**: the full protocol, in the shape of master's
  (`M:S/.../managers/ManagerKindDefinition.scala`) but with typed ports instead of `ManagerContext` + `WritePermit`.
  Members: `kind`, `creator`, `items: Vector[ItemKind]`, `cron`, `defaults`, `settingsKeys`, `fire`, `refill`,
  `evaluate`, `facts`, `afterDone`, `dispatch` (returns a `Start` request or a settle-without-run decision; it never
  starts a run itself), `target`, `added`, `expand`. Each `ItemKind` declares its `pipeline` (or `Runless`, #11), its
  job type, whether it uses a model, and its roles. The housework and status members move to S13's `Housework`
  contribution. The kind reaches the engine through `ManagerKindDefinition.Site` (add item, settle, retry, chain an
  item into another manager, event, approval facts), which the supervisor implements over `ManagerService`.
- **ai `domain.automation.managers`**: `PostgresManagerRepository` (`private[managers]`, `(using DbCon)`), keyset event
  paging, `pruneEvents`. **ai `domain.automation.stored`**: `ManagerRow`, `ConfigDocument`, `ItemRow`,
  `HoldDocument`, `ItemStateDocument` (envelope), `HintRow`, `HintEffectDocument`, `EventRow`. Each `jsonb` decodes
  strictly. An unreadable value is `DatabaseProblem.Unreadable(table, column)`, as `GoalWatch` does, with the
  goldens above.
- **aw `api.automation.managers`**: wire records plus `ManagerOperations` (descriptors from which REST, MCP and CLI
  are generated, as `RunOperations` does) and Markdown. **as**: `ManagerControllers` (the one parse boundary,
  maintenance guard, `Caller`/creator), `ManagerHandlers`. **ac `config.automation`**: `ManagersConfig` (enabled,
  tick-seconds, keep-events-days, backoff, max-backoff, max-failures, daily-usd, min-interval-minutes from
  `agents.scheduler`).
- **av `domain.automation.verified.managers`**: `ItemPhase` (the exhaustive transition table and `dispatchable`:
  only `Pending` with `notBefore ≤ now`, manager `Active`, no hold), `Backoff` (over minutes as `BigInt`/`Long`),
  `Capacity` (room, manager quota, round robin). The production `Supervisor` calls them.
- **Library** (sees automation). In **library-model `domain.library.managers`**: `EnrichKind`, `WatchKind`. In
  **library-infra**: the stored codec of the watch kind's part of `manager_items.state` (`oa`: `OaWork` with
  `Doi`/`Year`/authors) and of library's config keys. In **library-config**: `EnrichManagerConfig`, `WatchManagerConfig`.
- **Research.** In **research-model `domain.research.managers`**: `ReviewKind` and `SeedKind`. In **research-verified**:
  `ReviewStop`, the stop rules of `ReviewManagerPolicy` (bounded runs, no-progress and churn over integer marks). In
  **research-infra**: the stored codec of `history`/`before`/`reopened`/`pairsBefore` (review) and
  `spec`/`filterHits` (compile). In **research-config**: `ReviewManagerConfig`, `SeedManagerConfig`.
- **Server**: registration in the engine's contributions, in master's order (review, enrich, seed, watch). The
  supervisor runs on a `util.runtime` worker under the engine's lease (`Scope.retrying(tick-seconds, workers,
  Periodic.Name("managers"))`), with a nudge `Signal` the engine raises when a run settles.

**Why the item state is split.** `manager_items.state` mixes review marks, compile specs and the watch kind's
`OaWork` (`M:A/automation/Managers.scala` l.640–715). Automation may not name `Doi` or `ArticleSpec`. So it stores
the envelope, and each kind decodes its own keys through a codec port, the way S9 writes workflow proposals ("Write
workflow proposals through the owned codec port"). A golden test checks that every live row's keys are claimed by
exactly the kind of its item. `Manager.Config` stays one flat automation record. All its fields are counts, USD, flags,
strings and model overrides, and each kind declares the keys it accepts (master's `validate`,
`ManagersControllers.scala` l.502).

### 1.3 Services, twins and the dispatch

`ManagerService` covers list/get/light, create/setState/setConfig/upsert, items (paged, by status), item/itemFor/openFor,
add/reopen, CAS `transition`, hold/release/settle/dispatch, events (append, page, last, count since), hints (add,
retire, live for an item, consume), backlog reads for S13, and pace/occupancy reads for S12. Every write is a
compare-and-set on the current status. A lost race is `Conflict`. `InMemory` shares `ManagerState` with the engine's
and approvals' twins through one `SharedState`, so one `Transactor.atomically` scope covers every write of a dispatch
on both twins.

**Dispatch** is one `atomically` scope fenced by the lease (Q3): `Engine.start(lease, request)` (a queued run with
`specification.manager/managerItem/goal` and origin `manager`), the item `Pending → Active` with `run_id`, the
`manager_hint_uses` rows of the hints the run reaches, and the `started` event. There is no separate submit. The engine
worker picks the queued run up, so a crash after commit runs it exactly once, and a rollback leaves nothing.
**Evaluate** is one scope per settled run, keyed by `evaluated_run IS DISTINCT FROM run_id`.

### 1.4 Stored rows and schema

No new table. Read and written: `agent_managers` (`cursor` is read and kept as stored; master never uses it),
`manager_items`, `manager_hints`, `manager_hint_uses`, `manager_events` (+ sequences), `jobs.manager_id/manager_item`
(through S7's run rows), `goal_schedules` (read and deleted by the conversion), and `approvals` of kind `hint-effect`
(through S8). Optional, and not needed for parity: a rehearsed **V11x** adding `CHECK` constraints for
`manager_items.status`, `manager_items.origin`, `agent_managers.state`, `manager_events.kind` (persistence G83). Its
data check runs on the restore. Propose it to the owner only if the restore shows the vocabularies are clean.

### 1.5 Surfaces (shapes free)

Managers: list, show, create, update, delete, pause [--runs], resume, stop, items [status, paging], add/enqueue, item
patch (hold/release/skip/reopen/priority), hints (list/add/once/item/suggest/propose/delete), events (keyset). Goal
schedules: list, set, remove. Area create. The `run_status` manager filter already exists on N. Every operation is
on REST + MCP (`manager`, `goal_schedule`, or one tool per operation) + CLI, from one controller, with generated
OpenAPI/MCP/CLI/settings snapshots and reference pages (plan §1.3).

### 1.6 Continuation (S11's share)

After the cut-over the first tick (under the lease, agents and managers enabled) must:

1. **Read every manager as stored.** Active stays active, paused stays paused, `pause_runs` is kept. No default
   manager is overwritten (`ensureDefaults` only creates what is missing, paused).
2. **Active items with a run**: S7's reconcile resumes the run, and on settlement the item is evaluated exactly once.
   An active item whose `run_id` is NULL (FK `ON DELETE SET NULL`) or whose run row is gone is requeued with master's
   outcome text.
3. **Held items**: `until` passed or `untilSource` existing → released. `untilApproval` decided on master before the
   cut-over → settled at the first tick (an approved article plan becomes its compile items, idempotently). Still open
   → stays held and is decidable through S8. A **legacy focus hold** (`hold.focus`) is released once (master's
   `focusReleaseAll`; the focus has not been in force since #3933). That release is S12's code, run in the same first
   tick.
4. **Pending items** keep `priority`, `not_before`, `failures`, `attempts`.
5. **Crons**: `next_tick_at` in the past → fires **once** (master's "a missed firing fires once"). NULL → the first
   firing is scheduled.
6. **Legacy `goal_schedules`** rows → converted to paused watchers (cron, sweeps, budget, next firing), logged, once.
   No spending.
7. **Hints**: standing hints keep applying. A once-hint with no `manager_hint_uses` row and no `retired_at` reaches
   the next run.
8. **Events**: the feed continues from the sequence. Pruning keeps `keep-events-days`.
9. **Open `hint-effect` approvals** stay decidable, and their effect applies against the manager as it is then.

### 1.7 Tests that prove S11

- `CronLaws`: grammar round trip and refusal reasons; `next(t) > t`; `next` equals a brute-force minute scan over a
  bounded horizon (generated expressions); Sunday 0 = 7; day-of-month OR day-of-week; Feb 29 only in leap years;
  ranges, steps, macros; UTC; `shortestGap`; refused when more frequent than `min-interval-minutes`.
- `CronStepLaws`: Idle / Schedule / Fire; a due cron fires once however many firings were missed; a paused manager
  never fires.
- Proofs (av): `ItemPhase` (terminal states have no exit but a person's reopen; held/paused/stopped never dispatch),
  `Backoff` (≥ base, monotone, ≤ cap, and the attempt after `maxFailures` stops), `Capacity` (starts ≤ room, per
  manager ≤ quota, round-robin shares differ by ≤ 1). Generated laws run the production adapters (plan §4).
- `ManagerServiceContract` on Postgres and InMemory: CRUD, unique item key and idempotent add, greater priority,
  reopen resets, CAS lost race → `Conflict`, total order (priority desc, `not_before` nulls first, id) with tied rows,
  events keyset paging and pruning, hints once-consumption and retire, `cursor` kept as stored.
- `SupervisorContract` (both twins, fake clock, the engine's InMemory with scripted programs): commit then crash →
  the queued run executes once and is evaluated once; run disappeared → requeue; retry/backoff/stop; date, source and
  approval holds; cron fires once; daily cap and starved role, said once; pause / pause-with-runs / resume / stop;
  another writer on the target waits; review waits for infer-filter; lease lost mid-tick → nothing published (Q3).
- Kind contracts, one per kind on both twins, with the scenarios of acceptance §2.1's `ManagerRunSuite`,
  `ManagerPhase2Suite` (7), `ManagerPhase3Suite` (7), `SchedulerRunSuite` (9) and `AutoEnrichRunSuite` (1) rows as
  test names.
- `HintEffectContract`: a model's proposal changes nothing until approved; approval applies atomically with the
  decision (Q7) after re-checking; a person's hint cannot carry `config`; an unknown target goes back to the model;
  dry records only the approval it would open.
- `ScheduleConversionContract`: legacy rows → paused watcher; two concurrent converters convert once; idempotent;
  nothing starts.
- `StoredManagerShapes`: every golden row of the five jsonl files decodes, re-encodes canonically, and its item-state
  keys are claimed by exactly the kind of its item; a malformed row is a named stored-data problem.
- `ManagerContinuationSuite`, against a restored `*_test` copy (gated): one tick at a fixed clock after the restore
  decides items 1–9 of §1.6. Asserted on states and counts, not on master's text.
- #127 and #11 checks (§5) and interactive budgets (list, show, items ≤ 100 ms at restored density).

## 2. S12 — the non-blocking scheduler and goal focus

### 2.1 Capabilities on master

| capability | master source |
|---|---|
| One decision per tick over every active manager's due items: resources (`max-concurrent-runs`, where every queued or running run counts, a person's too, and a run waiting for a person never does), plan pools' calls in flight × `pool-overcommit`, chain floors, budgets (daily/monthly), manager daily caps and saved `maxRuns` | `M:C/domain/SchedulerPolicy.scala` l.16–46, l.308–345; `M:S/domain/automation/scheduler/SchedulerService.scala` l.49–335 |
| Priority = goal priority (person's, pin `PinBoost`) + job type priority + aging (`aging-hours`); anti-starvation (`max-wait-hours`, `min-share` over `share-window`, `gathering-slots`); strategies `goal-first`, `type-balanced`, `default`; live switch persisted with by/at | `SchedulerPolicy` l.47–110, l.372–530; `SchedulerService.set` l.668; `agent_autopilot.scheduler_*` |
| Block reasons (closed): budget, starved (quota), draining, waits-for plan/filter, articles in progress (#3763), unfinished goals, pool full, manager full, no place free (with what is ahead), busy (dispatch refused: target written, not startable, settled, gone) | `SchedulerPolicy.Block` l.166–295 |
| Status (strategy, resources, last pass's starts, waiting queue with why and what each waits behind; dry pass when no real pass exists), queue, why (by item id or open target), stalls (unfinished goals with no progress in N days, the reason, the unblocking command) | `SchedulerService.{status,why,stalls}` l.387–667; `M:A/automation/{AgentScheduler,Stalls}.scala` |
| Plan-pool refresh while waiting work needs a current reading (never while draining) | `SchedulerService.refreshPlans` l.338 |
| Focus: per goal facts (stage, sources, articles, unreviewed, compile open, open model work, last stop, pinned, priority); ranking finish-first, depth-first, pins, priority, oldest; info shows active goals with why and what each waits for, the queue and the goals that cannot use a slot; pin, unpin, priority, max (`agent_autopilot.max_active_goals`, 0 = none, unset = config). `inForce = false`: the focus holds nothing and its pins and priorities are the scheduler's goal priorities; legacy focus holds are released | `M:C/domain/GoalFocus.scala`, `M:S/domain/automation/goals/{GoalFocusService,FocusService}.scala`, `M:D/.../goals/FocusRepo.scala`; `ManagersApi.{focus,setFocus}` |
| Goal planning limits: goal plans wait while more than `max-unfinished-goals` planned goals are unfinished; goal plans are decided by code whatever the focus, within the open sub-goals | `M:C/domain/AutopilotPolicy.scala` l.267–333 |
| Surfaces: `GET/POST /api/agents/scheduler`, `GET /api/agents/scheduler/why/{item}`, `GET /api/agents/stalls`, `GET/POST /api/agents/autopilot/focus`; MCP `scheduler` (status/queue/why/strategy/stalls) and `manager focus`; CLI `agent scheduler …`, `agent stalls`, `agent manager focus …` | `ManagersApi.scala` l.216–273; `AgentsTools.scala` l.646 |

### 2.2 Where it goes in next

- **am `domain.automation.scheduler`**
  - `Candidate`, `Resources`, `Block` (closed `Why` enum), `Strategy` (`GoalFirst`, `TypeBalanced`), `Decision`,
    `Wait`, `SchedulerPolicy` (pure)
  - `Snapshot`: the batched facts of one pass, read in a few aggregate queries; never per item
  - `SchedulerService` (trait, `Implementation`, `InMemory`): `pass`, `dry`, `status`, `why`, `stalls`,
    `setStrategy`, the last pass held in an `AtomicReference` owned by the service
  - **Job types are contributed.** Master's closed `JobType` enum names library and research work (`SchedulerPolicy`
    l.53–84). In next each `ManagerKindDefinition.ItemKind` declares its job type (wire, label, default priority,
    weight). `type-priorities`/`type-weights` are parsed against the registered set, and an unknown name is refused,
    not dropped.
- **am `domain.automation.focus`**: `GoalFocus` (pure ranking, stage), `FocusService` (pins, priority, max, joined/left
  history over `goal_focus` and `agent_autopilot.max_active_goals`). **ai**: `PostgresSchedulerRepository` (candidate
  snapshot, occupancy from S7's run rows), `PostgresFocusRepository`.
- **Goal facts come through `ObjectiveProgress`.** Extend it with `facts(goals: Set[Goal.Slug]): Map[Goal.Slug,
  Progress]` (sources, articles, unreviewed, compile open, last stop, gathering), implemented by library (sources) and
  research (articles, reviews; S10). Automation joins nothing across areas. A goal's priority and age, its children and
  its plan are automation's own.
- **av `domain.automation.verified.scheduler`**: `Admission`. Over integer counts, prove started ≤ room, per pool ≤
  cap × overcommit, per manager ≤ maxRuns, a blocked candidate never started, the drain admits nothing.
- **aw/as/ac**: `SchedulerOperations`, `FocusOperations`, `StallsMarkdown`; `SchedulerConfig` (enabled, strategy,
  aging, max-wait, min-share, type weights/priorities, pool-overcommit, gathering-slots, share-window, the seed
  keys) and `FocusConfig` (`max-active-goals`, `focus-ratio`, `focus-queue-shown`, `stall-days`,
  `max-unfinished-goals`).

**Non-blocking tick (#130).** The tick reads state only. Anything that searches or calls upstream is a job the tick
enqueues (`util.jobs`), and the tick later reads its outcome from the owner's store. Master's watcher dispatch ran the
candidate search inline (`WatchManagerKind.scala` l.221–227). In next the watch kind's `dispatch` returns "pre-check
needed". The library runs the candidate sweep as a bounded job writing `source_candidates`. The next tick sees "none
new" (settle without a run) or "unseen > 0" (start). A **dry pass** builds the same `Decision` from the same snapshot
with a no-op `start`, counts no hypothetical start as occupied (master `SchedulerPolicy` l.635), writes nothing, reads
no plan pool and spends nothing.

### 2.3 Stored rows

No new table. Reads: `manager_items`, `agent_managers`, `jobs` (runs: queued/running/paused-with-resume occupy a
place; waiting does not), `goals`, `goal_links`, `goal_focus`, `agent_autopilot` (strategy, max, drain), plan-pool
readings (S6). Writes: `agent_autopilot.scheduler_strategy/by/at`, `goal_focus` pins, priority and joined/left, and
the one-time release of legacy focus holds in `manager_items.hold`.

### 2.4 Continuation (S12's share)

A person's strategy override, pins, priorities and focus max are read from the database, as stored. Due items at the
cut-over are admitted by the first real pass (a scheduled run due around the cut-over fires: §1.6.5 plus this pass).
Legacy focus holds are released once. Runs waiting for approval hold no place. Under a drain recorded at the cut-over
(§4.3), the pass admits nothing until the owner lifts it.

### 2.5 Tests that prove S12

- `SchedulerPolicyLaws` (generated candidates, tied priorities, tied clocks, permuted input): decision independent of
  input order; total order with an id tiebreak; aging monotone; an item past `max-wait-hours` goes next; min share
  honoured over the window; goal-first never admits a newer same-priority goal's item before an older goal's
  admissible one; type-balanced stride bound; gathering slots reserved.
- `Admission` proof plus generated laws on the production adapter.
- `SchedulerServiceContract`, both twins: a person's runs consume capacity; a waiting approval releases its place;
  pool, manager, global and unfinished-goal limits; target exclusion; the dry pass writes, spends and starts nothing
  and reports free places (#130); strategy switch persisted with by/at; why by id and by target.
- `NonBlockingTick` (#130): a candidate-search job stalled on a latch; tick, status, why and manager reads complete
  within the budget; other items start in the same pass; when the job finishes, the next tick starts or settles the
  sweep. Concurrent real admission still honours caps.
- `GoalFocusLaws`: finish-first stage order, depth-first within a tree, pins over priority over age; facts from
  permuted batches give the same plan. `FocusServiceContract` (both twins): pin, unpin, priority, max (0, set,
  back to config), joined/left recorded once.
- `StallsContract` (#121/#128): every `Block.Why` and stall code has a goal projection and an unblocking action; the
  same controller answers REST, MCP and CLI; cases cover cap, quota, person, empty work, draining, paused, failed.
- #125 and #129 checks (§5). The scenarios of `SchedulerDbSuite`'s eight S12 rows as test names. Interactive
  budgets ≤ 100 ms for status, why, stalls and focus at restored density, measured with a stalled search running.

## 3. S13 — autopilot, drain, automatic decisions, housework

### 3.1 Capabilities on master

| capability | master source |
|---|---|
| One switch in the database (enabled, changed by/at). **On**: ensure (`review`/`enrich` active; every unfinished goal a seeding manager, with a plan-goal item when it has no plan, and a watcher with legal auto-ingest; a reviewed goal a watcher on the slow cron; crons spread per goal; a person's pause and settings kept), advance goal statuses from the facts (deepest first, never back), next article proposals when a goal's articles are all compiled and reviewed (#3763, cooldown), the review manager's extend threshold. **Off**: pause the seeding managers and watchers it runs and remember them; on again resumes exactly those | `M:S/domain/automation/autopilot/AutopilotService.scala` l.47–530; `M:C/domain/AutopilotPolicy.scala` l.442–779; `M:D/.../autopilot/AutopilotRepo.scala` |
| Mode as one choice: `working` (on, not draining), `finish` (drain), `pause` (off) | `M:A/automation/AgentMode.scala`, `M:A/views/AutopilotApi.scala` |
| Drain: the scheduler admits nothing new, no approval is decided by code, the ingest backlog does not drain; `drained_at` recorded once when nothing is queued or running; undrain, or turning on, lifts it | `M:S/domain/automation/managers/DrainService.scala` |
| Automatic decisions: open `article-plan`, `goal-plan` and `article-publish` approvals decided by code when their mode (`agents.approvals.<kind>` or the manager's `autoApprove`) says so, checked against the corpus as it is now and the day's caps (scaled to the backlog, up to a ceiling); approved or rejected through the same decision as a person's click, with an `autopilot:` note, a manager event and a worklog line; at most N a tick; older person-decided approvals never crowd them out | `M:S/domain/automation/approvals/AutoApprovals.scala`; `AutopilotPolicy` l.72–360 |
| Digest: open approvals by kind; one worklog line a UTC day after `digest-hour`; decide a whole group at once | `M:S/domain/automation/approvals/ApprovalDigestService.scala` (list, decide-all and digest are already on N; the tick is not) |
| Shared daily legal ingest cap (`ingest-per-day`, scaled by `ingest-backlog-share` up to `ingest-ceiling`) across watchers and the acquisition re-check; the watchers' backlog first | `AutopilotService.{ingestCap,sharedIngestLeft,ingestedToday}` l.78–110 |
| The ingest backlog: a watcher's legal OA pick past the day's allowance waits as an `oa-ingest` item (one per DOI across watchers, linked to every goal that found it); drained per tick through the legal chain; only a work with no legal file reaches the acquisition list; repair-acquire moves a sweep's OA acquisition items into the backlog (a person's never; dry run) | `M:S/domain/library/workflows/OaBacklog.scala`, `M:C/domain/IngestBacklog.scala`; `M:A/library/AcquisitionWorkApi.scala` |
| Seeding sourceless goals before their plan: candidate sweeps with no model, legal OA ingest within the caps (`seed-goals-per-tick`, `seed-every-hours`, `seed-ingest-per-goal`) | `WatchManagerKind.housework` l.101–115 |
| The acquisition list's legal re-check under the shared allowance, stopped by the drain and resumed by a tick | `M:S/domain/library/workflows/AcquireRecheckService.scala` (already on N, §0) |
| Housekeeping when due (`backup-hours`, `lint-hours`): a backup and the safe `lint --fix` repairs as bounded background work, recorded as started so a failure is not retried every tick | `AutopilotService.housekeeping` l.529–600 |
| Status: per goal its stage, managers, sources, articles, open approvals, last activity, pace and ETA; the watchers' backlog and days to drain; upstream quotas; the rules in force | `AutopilotService.status` l.605–700; `M:A/automation/Autopilot.scala`, `M:A/views/AutopilotStatus.scala` |
| Surfaces: `GET/POST /api/agents/autopilot`, `/mode`, `/drain`, `/repair-acquire`, `/api/agents/approvals/digest`, `/decide`; MCP `manager autopilot|drain|mode|repair-acquire`; CLI `agent autopilot …`, `agent digest`, `agent decide-all` | `AutopilotApi.scala`, `ManagersApi.scala` l.254–266 |

### 3.2 Where it goes in next

- **am `domain.automation.autopilot`**
  - `Autopilot` (switch, mode, drain, cadences); this absorbs `subjects.Autopilot`'s facts or keeps them as the read
    port
  - `AutopilotPolicy` (ensure steps, spread/stagger, advance, depth, next article, extend due, housekeeping due, ETA)
  - `AutopilotService` (trait, `Implementation`, `InMemory`) over `agent_autopilot`, `Drain`
  - `AutoDecisions`: the sweep over S8's `ApprovalService` under the system principal (§4.1). Each decision is one
    atomic S8 decision with its transactional effect (Q7)
  - `Digest`: the tick over S8's digest
- **am `domain.automation.workflows.Housework`**: a new contribution. Each entry is (name, cadence, a pure
  `due(facts)`, and a `run` that enqueues a bounded `util.jobs` job or does a short state-only write). The supervisor
  calls it between holds and crons. Nothing in it blocks (#130). Library contributes the backlog drain, sourceless
  seeding and the recheck trigger. Server contributes backup and lint housekeeping through the existing M1/M8
  services.
- **Goal facts for advance/next-article/extend** extend S12's `ObjectiveProgress` batch (status inputs, compiled and
  reviewed articles, filter hits for extend). Research implements them. Status moves go through `GoalService`'s
  status transition (S2), so #124 history appends there once V118 exists.
- **Library** (`domain.library.managers`): `IngestBacklog` (pure caps → library-verified `BacklogCaps`), `Backlog`
  (add / drain / snapshot / repair over `ManagerService` items of kind `oa-ingest`, with the watch kind's state codec),
  `SourcelessSeeding`. The surfaces for repair-acquire go on `AcquisitionControllers`.
- **av `domain.automation.verified.autopilot`**: `AutoDecision` (manual mode never automatic; per-day cap with scaled
  cap ≥ base and ≤ ceiling; nothing while draining; missing authority refuses) and `Drain` (admission empty while
  draining).
- **aw/as/ac**: `AutopilotOperations`; `AutopilotConfig` (ensure-minutes, the ingest keys, crons, extend, backup/lint
  hours, digest-hour, next-article-hours, stall-days, max-unfinished-goals, …) and `AutoApprovalsConfig`.

### 3.3 Stored rows

No new table. `agent_autopilot` (enabled, changed_at/by, `paused[]`, `last_ensure_at`, `last_backup_at`,
`last_lint_at`, `last_digest_at`, `drain_since/by`, `drained_at`; S12 owns `max_active_goals` and `scheduler_*`),
`manager_items` of kind `oa-ingest` (state `oa`), `approvals` (through S8), `queue_items` log lines (through S2),
`acquire_checks`/`acquire_attempts` (library, M4).

### 3.4 Continuation (S13's share)

- **The switch, as stored.** Enabled stays enabled. The `paused[]` list is kept, so turning it on later resumes
  exactly those managers.
- **The drain, as stored** (`drain_since` set → nothing new until lifted). This is the cut-over's safe state (§4.3).
- **Cadences continue.** `last_backup_at`, `last_lint_at`, `last_digest_at` and `last_ensure_at` are read, so no
  extra backup or digest runs at the cut-over because a timestamp was lost.
- **The backlog continues.** `oa-ingest` items keep their DOI, goals and why.
- **Today's shared cap counts what master ingested today** (events and acquire attempts).
- **The re-check job continues** (library, already).

### 3.5 Tests that prove S13

- `AutopilotPolicyLaws`: applying ensure twice equals applying it once; a person-paused manager is never resumed;
  off pauses exactly the managers it runs and on resumes exactly `paused`; stagger is deterministic and spreads per
  key; advance is monotone; the depth limit holds; next article respects in-progress articles and the cooldown;
  housekeeping is due at the period boundaries; ETA is defined for zero-pace and tied times.
- `AutoDecision` and `Drain` proofs, plus generated laws on the production adapters.
- `AutopilotServiceContract` (both twins): switch, mode, drain/undrain, drained recorded once, cadence stamps.
  `AutoDecisionsContract`: manual defaults decide nothing; a checked kind is decided once, atomically with its effect;
  a decision refused for missing authority writes nothing (Q5); caps per day; older person approvals never crowd out.
  `DigestContract`: one line per UTC day after the hour, at injected-clock boundaries.
- `BacklogContract` (library, both twins): one entry per DOI across watchers; the shared cap bounds the drain with the
  backlog first; a paused watcher's backlog waits; legal chain only (even with unauthorised fetchers enabled);
  repair-acquire dry run, person items untouched, an item for a work already in the corpus removed; #131 relevance.
- The scenarios of acceptance §2.1's `ManagerAutopilotSuite` (9), `IngestBacklogDbSuite` (5), `AcquireRecheckDbSuite`
  (12, mostly checks of M4's existing re-check under drain and shared cap), the 2 S13 rows of `ManagerPhase3Suite`
  and the 4 S13 rows of `SchedulerDbSuite`, as test names. Interactive budgets ≤ 100 ms for status, mode and drain.

## 4. Cross-cutting decisions

### 4.1 Q5: least-privilege system roles (a proposal the owner must accept before activation)

Q5 decided the principle; the defaults are not decided. N has no system principal. Proposal:

- Add `Principal.System(role: SystemRole)` to the kernel (`domain-kernel/.../principal`; a kernel PR of its own,
  enforcement-reviewed) and a configured table `agents.system-roles.<role>.permissions` (reference.conf, one env
  override each). The composition lends grants to a role only as configured. A missing grant refuses the work with a
  `Problem`; it never falls back to `Local`.
- Proposed roles and defaults:
  - `managers`: ResearchWrite (automation tables are written under it on N) and LibraryRead.
  - `library-housework`: LibraryWrite, LibraryRead, ResearchRead. It covers the backlog drain (legal chain only),
    sourceless seeding, the enrich settle-without-run and the recheck. The recheck today borrows `Principal.Local`
    in `Serving.scala`; it moves to this role.
  - `research-kinds`: ResearchWrite and LibraryRead.
  - `autopilot`: ResearchWrite (goal status advance, ensure, automatic decisions of `article-plan`, `goal-plan` and
    `article-publish` through their registered effects).
  - `housekeeping`: what the backup and the safe lint fixes need (InstanceRead; LibraryWrite and ResearchWrite for
    the safe fixes only).
- Runs a manager starts carry `starter = System(managers)`. Their tool grants are the role's tools intersected with
  that role's permissions (plan §1.2), and a resumed run re-reads the current table (revocation test).

### 4.2 Schema verdict

S11–S13 need **no new table and no migration** for parity. Every piece of state they resume already has a column.
The optional CHECK migration (§1.4) is a separate, rehearsed, owner-approved item. #124's V118 is S2's.

### 4.3 Cut-over procedure (for the M12 runbook)

On master before the backup: `agent autopilot drain` (or mode `finish`), then wait for `DRAINED`. Then back up and
cut over. Next starts with `drain_since` set, so it resumes every run (S7) and evaluates what settled, and admits
nothing new until the owner chooses `working`. This turns "managers keep running" into a check the owner triggers.
The rehearsal runs the three continuation suites (§1.7, §2.5, §3.5) on the restored copy before and after lifting the
drain.

### 4.4 Owner decisions that apply

| decision | where it bites |
|---|---|
| Q1 attribution | manager/hint/schedule creators (`V115`'s automated `engine/managers` creator for manager-made rows); a person's enqueue and hints carry the person; runs a manager starts carry the automated creator and the system starter; automatic decisions carry an automated decider creator and the `autopilot:` note |
| Q2 reservation | the scheduler's budget and daily-cap blocks read spend **plus open reservations** (S6), so a pass cannot admit what in-flight reservations already cover |
| Q3 lease fencing | the tick runs only under the engine's lease; every dispatch, evaluation and conversion is `leases.fenced`; on lease loss no tick publishes, and nudges are dropped |
| Q5 | §4.1 |
| Q6 | §5 |
| Q7 | hint-effect and article-plan effects are transactional `ApprovalEffect`s; held items settle in the same transaction as the decision when the effect knows them, and the tick settles decisions made before the cut-over |
| #130 | §2.2; the tick enqueues jobs, never awaits I/O |

## 5. Q6 issues owned or contributed

| issue | owner here | check (on both twins and every projection) |
|---|---|---|
| #11 runless counts | **S11** (`ItemKind.Runless`) | runless items count under their own kind, never `review`; mixed run, runless and tied totals are conserved across status, overview and counters |
| #127 dropped proposals, empty sweeps, relevance | **S11** (with S9/S10 facts) | a dropped proposal or an empty sweep creates one idempotent goal-linked task with its reason; retry and rollback make no duplicate; relevance fixtures reject unrelated candidates |
| #121 stall/finish explanations, divergence | **S12** | deterministic reasons, including owner waits and divergence; REST, MCP, CLI and page data agree |
| #125 blocked parents, reopened reviews | **S12** (S10/S11 facts) | parents blocked on unplanned children use no unfinished-goal slot; a stopped review reopens once, capped, race-free |
| #128 every hold/drop/starve reason on its goal | **S12** | exhaustive code → goal projection test |
| #129 scheduler view and guide | **S12** (M10 renders) | view contracts; documented examples match registered operations |
| #130 non-blocking tick, dry accounting | **S12** (S11 dispatch, S13 housework) | §2.5 `NonBlockingTick` and the dry pass case |
| #131 relevance before auto-ingest, suspect links | **S13** (S9 acquisition) | irrelevant candidates never auto-ingest or link; a read-only audit lists existing suspect links |
| #148, #72 | S8 owns; **S13** supplies the live automatic pass and timed deadline | changing the policy moves an item between buckets without deciding it; deadline at injected-clock boundaries, across reload |
| #126 | S10 owns; **S13** pauses spawning on convergence | convergence stops new seeding, including resumed runs |
| #124 | S2 owns; **S12** supplies progress, rate and ETA | injected-clock projections; history waits for V118 |

## 6. What can be built in parallel

```
S9 ─┐                      ┌─ T3 library kinds (enrich, watch) ──────┐
S10 ┼─ T1 manager core ────┼─ T4 research kinds (review, seed) ──────┼─ T7 S12 integration ── T9 S13 integration ── T11 rehearsal
    │   (protocol first)   └─ T5 hint-effect, schedules, surfaces ───┘          │
    └─ T2 Q5 kernel PR                                                          │
T6 S12 pure + verified (scheduler policy, focus, stalls) ── from day 1 ─────────┘
T8 S13 pure + verified (autopilot policy, auto decision, backlog caps) ── from day 1
T10 library housework (backlog, repair, seeding) ── after T1's item port
```

- **Can start now**, before S9/S10 land: T1's protocol PR (`ManagerKindDefinition`, `Manager.Item`, `ManagerService`
  with its twins and repository, cron, verified managers); T2 (Q5 kernel and config, pending the owner's yes); T6
  and T8 (pure policies, proofs, laws, focus service twins).
- **Needs S9**: the enrich and watch kinds (enrich-source, currency-check, acquisition-sweep workflows) and the
  plan-goal item. **Needs S10**: the review and seed kinds (review-article, infer-filter, compile/extend,
  propose-articles), research's `ObjectiveProgress`, and article-plan decisions consumed as compile items.
- **Needs S11's dispatch**: S12's integration (the real pass), which is the only consumer of `Supervisor.dispatch`.
  **Needs S12**: S13's automatic decisions, which read the unfinished-goal limit and the drain block.
- With four lanes: one on T1 → T5 → T7 (the critical path), one on T6 → T8, one on T3 → T10, one on T2 → T4 → T9.

## 7. Risks

| risk | control |
|---|---|
| The kind protocol is too wide or too narrow, and every kind lane rewrites it | T1 lands the protocol with one scripted test kind and contracts first; kinds start from the merged protocol; protocol changes go in their own commit |
| Item state and config jsonb carry keys an owner did not claim, or live rows hold shapes the goldens miss | the claim test over the goldens **and** the restored copy (`StoredManagerShapes` gated variant); an unclaimed key is a named stored-data problem, never dropped |
| Reintroducing a blocking search in the tick | `NonBlockingTick` in S12's gate; housework contributions must return a job or a state-only write (enforced by the type: `run` returns `Housework.Enqueued \| Housework.Written`) |
| Master's focus comments describe holds that are no longer in force | port the current behaviour only (`inForce = false`, rank only; plan §7 risk row); release legacy holds once |
| Unattended activation without Q5 defaults | T2 is a prerequisite of any `Principal.System` work; until the owner accepts the defaults, the supervisor runs only person-started work and every automatic pass is off, as S8 left it |
| Closed `JobType` enum leaks library and research names into automation | contributed job types (§2.2), with a registry refusal for duplicates |
| The shared ingest allowance has two counters (backlog and re-check) that drift | one `Autopilot.Facts` read (already on N) feeds both; a contract runs both against one day's events |
| The restored live data hits a supervisor path no fixture covers (legacy holds, NULL runs, stale crons) | the continuation suites run on the restored copy (gated), and the rehearsal is before and after the drain is lifted |
| Latency of status/why/stalls at live density | snapshot queries are aggregate and indexed (`manager_items_next`, `manager_events_recent`, `goal_focus_active`); measured on restore with a stalled search |

## 8. Ordered task list

Each task is one commit (or a short series) on its lane's branch, with its tests. Each runs the affected
`<project>/test` and uncached `testOnly *`, `architecture/testOnly *` and the format check (plan §7), and adds its
contract snapshots and reference pages in the same commit as its surface.

**T1 — Manager core (S11; starts now)**

1. Copy master's five stored-shape goldens (and the `-dropnulls` variants) into `ai` test resources. Add the
   `ai/.../stored/{ManagerRow,ConfigDocument,ItemRow,HoldDocument,ItemStateDocument,HintRow,HintEffectDocument,EventRow}`
   codecs and the strict-decode golden suite.
2. `av/verified/managers/{ItemPhase,Backoff,Capacity}` with proofs and generated laws.
3. `am/managers/Cron` (kindlings-parser grammar), `CronStep`, `CronLaws`, `CronStepLaws`.
4. `am/managers/{Manager,ManagerState,ManagerService}` and `ai/managers/PostgresManagerRepository`;
   `ManagerServiceContract` on both twins; extend the shared state so dispatch spans run, item, hint uses and event in
   one scope.
5. Replace `am/workflows/ManagerKindDefinition` with the full protocol, `ItemKind` (pipeline or `Runless`), and
   `Site`. Extend `Workflows.of` refusals: an item kind without a pipeline or runless mark; config keys claimed twice.
6. `am/managers/Supervisor` (evaluate, holds, cron, refill, dispatch through a pluggable `Admission` (a
   round-robin placeholder until T7), status line, events, pruning) under the lease. A scripted test kind and
   `SupervisorContract`. The engine's settle nudge (`Signal`).
7. `ac/ManagersConfig` reader and the server worker registration (disabled unless agents and managers are enabled;
   start creates `review`/`enrich` paused).

**T2 — Q5 system principal (S11 prerequisite for unattended work; owner sign-off first)**

8. Ask the owner to accept §4.1's roles and defaults. Then a kernel PR: `Principal.System`, the role table in
   settings, the composition's lending and the refusal tests; move the recheck worker off `Principal.Local`.

**T3 — Library kinds (S11; after T1.5 and S9)**

9. `library-config` `EnrichManagerConfig`, `WatchManagerConfig`; library-infra item-state codec (`oa`).
10. `EnrichKind` (with S9's AutoEnrich "item, no run" path) and `WatchKind` (fire, afterDone, dispatch returning
    "pre-check needed"; the candidate pre-check as a library job, #130). Kind contracts. Register them in the server.

**T4 — Research kinds (S11; after T1.5 and S10)**

11. `research-verified/ReviewStop`; `research-config` review and seed configs; research-infra item-state codecs.
12. `ReviewKind` (selection, stale, infer-filter first, extend, chain review, evaluation through `ReviewStop`) and
    `SeedKind` (plan-goal first, propose → article-plan effect → compile items → review chain). Kind contracts. Register.

**T5 — Hints, schedules and surfaces (S11; after T1)**

13. `am/managers/hints` (`HintEffect`, `HintProposals`, the `hint-effect` v1 workflow and its transactional
    approval effect); `HintEffectContract`.
14. `Schedules` (goal schedules as watcher operations; the legacy conversion) and `ScheduleConversionContract`.
    N has no goal-schedule write operation yet: this task adds list, set and remove, and S2's goal views keep reading
    the watcher projection (`GoalWatch`).
15. `aw/managers` operations and Markdown, `as/ManagerControllers`, area create, enqueue routing, item patch; REST, MCP
    and CLI snapshots; reference pages. #11 and #127 checks.
16. `ManagerContinuationSuite` (gated on a restored `*_test` copy).

**T6 — Scheduler and focus, pure (S12; starts now)**

17. `am/scheduler` policy types, strategies, `SchedulerPolicyLaws`; `av/verified/scheduler/Admission` proof.
18. `am/focus/GoalFocus` laws; `FocusService` twins with `PostgresFocusRepository`; `FocusServiceContract`.
19. Extend `ObjectiveProgress` with batched goal facts; library's implementation of the source facts. Research's
    arrives with S10.

**T7 — Scheduler integration (S12; after T1.6, T6)**

20. `SchedulerService` (snapshot repository, pass, dry pass, status, why, stalls, strategy) replacing T1's placeholder
    admission. Contributed job types. Plan-pool refresh through S6. Release legacy focus holds once.
21. `ac/SchedulerConfig`, `FocusConfig`; surfaces (scheduler, why, stalls, focus) with snapshots and reference pages,
    plus the #129 user-guide page.
22. `SchedulerServiceContract`, `NonBlockingTick`, `StallsContract`; #121, #125, #128 checks; `SchedulerDbSuite` S12
    scenarios; latency at restored density.

**T8 — Autopilot, pure (S13; starts now)**

23. `am/autopilot/AutopilotPolicy` laws; `av/verified/autopilot/{AutoDecision,Drain}` proofs; library-verified
    `BacklogCaps`.

**T9 — Autopilot integration (S13; after T2, T7, T8, T4)**

24. `AutopilotService` twins (switch, mode, drain, cadences) and `Drain` as the scheduler's stop block.
25. `Housework` contribution protocol; server's backup and lint housekeeping as bounded jobs.
26. `AutoDecisions` under `System(autopilot)` and the digest tick; #148/#72/#126 integration checks.
27. Ensure, advance, next article and extend through `ObjectiveProgress` and `GoalService`'s status transition.
28. Surfaces (autopilot, mode, drain, status with per-goal pace and ETA) with snapshots and reference pages.

**T10 — Library housework (S13; after T1.4, T3)**

29. `Backlog` (add, drain under the shared cap, snapshot, repair-acquire with dry run) and `SourcelessSeeding`, as
    `Housework` entries; check M4's recheck under the drain and shared cap. `BacklogContract`, #131, and the
    `IngestBacklogDbSuite`/`AcquireRecheckDbSuite` scenarios.

**T11 — Rehearsal and closure (S11–S13)**

30. On a fresh restore: the three continuation suites, with the drain set and then lifted (§4.3); interactive budgets;
    native server smoke of one tick. Record the evidence in `acceptance.md` against the S11–S13 rows and the Q6 rows;
    hand §4.3 to the M12 runbook.

## 9. Owner's decisions (2026-12-22)

1. **Q5 defaults (§4.1): accepted.** The five system roles (`managers`, `library-housework`, `research-kinds`,
   `autopilot`, `housekeeping`) with the permission sets of §4.1; the acquisition re-check moves off `Principal.Local`.
2. **The cut-over under a drain (§4.3): yes.** The M12 runbook drains master before the backup; next starts drained
   and admits no new automatic work until the owner lifts the drain after the side-by-side check.
3. **CHECK migration (§1.4): ships with the cut-over.** A rehearsed V11x adds the CHECKs on the manager vocabularies,
   behind a data check that refuses if a live row violates one.
4. **The parity+ issues move to after the cut-over (2026-12-23).** #121, #124, #125, #126, #127, #128, #129, #131,
   #148, #72, #11 and #116 are no longer cut-over gates; they are built after the cut-over, on the functional-parity
   app. This narrows Q6 (plan §6.1, migration §6's Q6 row) for these issues only: #130 (the non-blocking tick) stays a
   cut-over gate. What of them is already built stays and keeps its tests; §5's ownership table and §8's
   "#… checks" in T5, T7, T9 and T10 are read as post-cut-over work for these issues.
