# The workflow floor (#149): a live isometric view of where research work stalls and why

Written 2026-12-23 for issue #149 (companions #148 "who handles it" and #121 "why goals stall"; #130 the non-blocking
tick and the dry pass; #128/#129 the reasons and the scheduler view). [`planned.md`](../inventory/planned.md) l.75
lists it as **after** the cut-over. This file designs it against next's architecture so that it can be built right
after the cut-over. Two pieces are cheap and can be built earlier (§7, D6). It changes no code. The mock of the visual
language is [`workflow-floor/mock.html`](workflow-floor/mock.html): one self-contained page of about 52 KB with no
external resources, original art and sample data shaped like the live pipelines. It has hover and focus details,
arrow-key navigation along the pipes, light, dark and system themes (`data-theme`), a motion switch that also follows
`prefers-reduced-motion`, a phone layout and the table equivalent. The mock is SVG for brevity. The product draws
the same shapes on a canvas (§3.2).

References. **N:** is the M9 stack at `m9-s11` (`c38e9c8ac0`, 2026-12-23). `am`/`ai`/`as`/`aw` are
`modules/automation/{model,infra,surface,wire}/src/main/scala/com/histmersion/…`. **W:** is the M10 line at
`m10-line` (`68ea81ac0d`). **M:** is master. Live figures were read on 2026-12-23 through the read-only `query` MCP
tool against the live database (master's schema). Nothing was written.

## 0. Summary

- **What the floor is.** The floor is a picture of the automation's **topology** (what produces work for what) with
  one **computed status per line**: working, issue with its reason, or idle. A fourth state is proposed, "scheduled"
  (D1). There are three scopes: the instance, one goal, one pipeline. Nodes are **kinds of work**, not managers: an
  item kind, a workflow, an approval kind, a job kind, a housework entry or a person's list. Live there are 425
  managers (209 `seed:`, 214 `watch:`). Drawn one per manager, they would be unreadable; drawn by kind, the instance
  floor has about 30 nodes.
- **Where the graph comes from.** Most nodes already sit in a registry (§1.2). Two registries do not exist yet: the
  **lines between kinds**, which today live only inside the kinds' code (`evaluate`, `afterDone`, `Site.chain`), and
  **a workflow's steps**, which today exist only as the checkpoint names a `RunProgram` journals. Both become
  declarations (`Contributions.flows`, `WorkflowDefinition.stations`). Each declaration is held to the running code
  by a law over the contract suites the kinds and workflows already have: every transition or checkpoint observed
  there must be declared.
- **No second copy of the rules.** The floor's reasons are projections of values the scheduler, the supervisor and
  the approvals already compute: `Pass.Why` from the last pass, `Manager.Item.Hold`, the backoff's `notBefore`,
  `DecisionPolicy.actor` (#148), `PlanStanding.Verdict`, `RunState` and the job stages. The floor owns two things
  only: a **total mapping** from each of those vocabularies to a floor reason, and a **total order** that picks a
  line's dominant reason. A law runs the scheduler's pass and the floor over the same generated snapshots and checks
  that every waiting item's floor reason is its `Pass.Why`.
- **Read model and operation.** One operation, `FloorOperations.Show(scope, since)`, is exposed on REST, MCP (the
  Markdown table) and the CLI (`histmersion agent floor`). It reads one snapshot in four aggregate queries, about
  15 ms at live density (§2.4), and the scheduler's last pass from memory. It avoids `manager_events` by time, which
  is a 70 ms sequential scan over about 634k rows. The page polls with a revision while the window is visible (every
  2 s, configurable). Hover needs no request.
- **Rendering.** An own layered (Sugiyama) layout in pure Scala lays the graph out once per topology. It is projected
  onto a 2:1 isometric grid and drawn on one **canvas 2D**. That follows ADR 0025 and W's `graph/GraphPanel`: colours
  and settings are read from tokens, so both themes come from the stylesheet. Focusable **DOM proxies** handle the
  keyboard and the tooltips, and a **table** is the screen-reader equivalent (the same rows the MCP answer renders).
  The floor is an M10 window, `WindowKey.Floor(scope)`. With reduced motion there is no animation and the tapes'
  arrows are static.
- **Look** (the owner's binding direction and review, §3.3). A clean isometric grid, not a gritty industrial look.
  One little building per kind of work that says what it does: a radar station sweeps, an open shed holds the
  backlog, a scanner reads, a library enriches, an office hands out work, a drafting table plans, a notice board
  proposes, a writing desk compiles, a desk under a magnifying glass reviews, a booth with a stamp and a gate decides
  (a person when it waits for you, a robot for the autopilot), a clock tower schedules. A spark on a mast marks every
  model-backed station. Lit windows and one moving part show that it is active. Pipes are arrow hazard tape painted
  on the floor along the grid's axes: green and black moving downstream, amber and black still when scheduled, red
  and black still behind a stop bar with a reason when stuck, grey without arrows when idle. The node's queue is
  stacked over its roof.
- **The production-line metaphor** (the owner's inspiration, §4.1). Lines are queues, a growing queue is a backlog
  with no backpressure, a grey input is a starved station, rates are throughput, and one marked node is the
  bottleneck. Only the concepts are borrowed: the art, palette, layout and words are original.
- **Effort.** Seven slices of about 17.5–20 lane-days (§7). F1 (declarations and laws), F4 (layout) and F5a (the
  buildings' specimen sheet, the owner's art review) need no live data and no S12. They can ride along with M9 S11/S13 and M10 before the cut-over if the owner wants (D6).

## 1. The graph

### 1.1 Model

```
Floor.Topology = nodes: Vector[Floor.Node], lines: Vector[Floor.Line]     (one per scope; pure, cached by hash)
Floor.Node     = id: Floor.NodeId, kind: Agent | Machine | Person | Control, label, source: Floor.Source
Floor.Line     = from: NodeId, to: NodeId, carries: Floor.Carried       (what travels: items, a run, an approval, a job)
Floor.Source   = Workflow(WorkflowDefinition.Id) | Station(WorkflowDefinition.Id, Station.Name)
               | ItemKind(ManagerKindDefinition.Item) | ApprovalKind(Approval.Kind) | JobKind(Job.Kind)
               | Housework(Housework.Name) | List(QueueItem.List) | Scheduler | Autopilot | Supervisor
```

Icon by kind: **Agent** is model-backed (an item kind whose `ItemKind.model == Uses`, or a model station).
**Machine** is deterministic (a runless item kind, a job kind, a housework entry, a code station). **Person** is an
approval kind whose `DecisionPolicy.actor` is `Owner`, the acquire list, or the tasks list. **Manager** is one per
manager kind at instance scope, or the goal's own `seed:`/`watch:` managers at goal scope. Its pipes go to the item
kinds it feeds. **Control** is the scheduler, the autopilot and the supervisor. They are drawn as a separate strip of
buildings at the floor's edge (the "control desks" of §2), with thin pipes to what they gate. They are not on the
production lines, so the layered layout stays a DAG of work. Each kind's building is in §3.3.

### 1.2 Which registry holds each node today

| node | registry (N unless noted) | the vocabulary it brings |
|---|---|---|
| workflows (enrich-source, currency-check, acquisition-sweep, plan-goal, propose-articles, compile-article, review-article, infer-filter, hint-effect) | `Workflows.definitions` (`am/domain/automation/workflows/Workflows.scala` l.9), `WorkflowDefinition` (id, version, target, roles, definitions) | `WorkflowDefinition.Id`, roles |
| manager item kinds (article-review, infer-filter, article-extend, source-enrich, propose-articles, article-compile, plan-goal, acquisition-sweep, currency-check, oa-ingest) | `Workflows.managerKinds` → `ManagerKindDefinition.items: Vector[ItemKind]` (`ManagerKindDefinition.scala` l.58: `name`, `work: Pipeline(id) \| Runless`, `job: JobType`, `model`, `roles`) | item kind, job type (wire, label, priority, weight), Uses/NoModel |
| approval kinds (goal-plan, article-plan, article-publish, edge, status-change, hint-effect) | `Workflows.effects` (`ApprovalEffect.subject`) plus `DecisionPolicy` (`am/.../approvals/DecisionPolicy.scala` l.15, `actor(kind): OpenWork.Actor` = Owner or Agents) | who decides (#148) |
| deterministic jobs (ingest = OCR, reocr, acquire_recheck = the legal re-fetch, media-import, events-import, …, `agent` for runs) | `util.jobs.Job.Kinds` (`modules/util/jobs/model/.../Job.scala` l.61), composed in `server/Composition.scala` l.938 | `Job.Kind`, name, stoppable |
| housework (backlog drain, sourceless seeding, recheck trigger, backup, lint) | **not yet**: S13's `Housework` contribution (`../m9/s11-s13-plan.md` §3.2: name, cadence, `due`, `run`) | name, cadence, due |
| scheduler, autopilot, supervisor | `SchedulerService` (S12), `AutopilotService` (S13), `Supervisor` (`am/.../managers/Supervisor.scala`) | `Pass.Why`, drain, last pass |
| person lists (acquire, tasks) | `QueueService` lists (S2) | open count, goal links (`queue_items_goal`) |
| **lines between kinds** | **none**: in the kinds' code (`evaluate`/`afterDone`/`Site.chain`/`Site.add`), the workflows' approval openings and the library's ingest hook | — |
| **a workflow's steps** | **none**: the `Checkpoint.Name`s a `RunProgram` journals at run time (`am/.../agents/RunProgram.scala`); live names such as `findings-3`, `rules-check-2` | — |

The "refs, assess, lint, export" workers of #149 are not one registry on next. **refs** and **assess** are code
stations inside enrich-source and currency-check (live step names `refs`, `assess`, `followups`). They appear at
pipeline scope, and at instance scope as part of their workflow. **lint** and **backup** are S13 housework.
**export** (the mirror, bundles) is a person-started job, shown only when one runs. **fetch** is the acquisition chain:
the `oa-ingest` runless item (the backlog) and the `acquire_recheck` job, feeding `ingest` (OCR).

### 1.3 The two new declarations

**Lines.** A new member, `Contributions.flows: Vector[Flow]`:

```scala
final case class Flow(from: Floor.Source, to: Floor.Source, carries: Flow.Carried)
enum Flow.Carried:  case Items, Run, Approval, Job, Source     // Source: a new source in the corpus (ingest → enrich)
```

Each owner declares its own lines, so automation names no library or research word. The library declares
acquisition-sweep → oa-ingest → ingest → source-enrich → enrich-source, acquisition-sweep → acquire (person), and
currency-check → tasks. Research declares plan-goal → goal-plan → propose-articles → article-plan → article-compile →
article-review, article-review → article-publish, and article-review → infer-filter. Automation declares the control
lines. `Workflows.of` (l.41) gains two refusals. `FlowEndUnknown(flow, end)`: an end that names a workflow, item kind,
approval kind, job kind or housework entry no contribution registers (job kinds come from the `Job.Kinds` the
composition passes in). `FlowTwice`. Server composition already passes every list; nothing else moves.

**Stations.** A new member, `WorkflowDefinition.stations: Vector[Station]`:

```scala
final case class Station(name: Station.Name, matches: Station.Pattern, work: Station.Work, role: Option[AgentRole])
enum Station.Work:  case Model, Code, Approval, Parallel(of: Vector[Station.Name])
```

`matches` is the checkpoint-name prefix with an optional round (`findings-#`, `rules-check-#`). `Parallel` groups
review-article's panel (rules, cold-reader, skeptic and their checks), which run as `RunProgram.Models.branch`. The
live journal has 7 to 15 distinct step shapes per workflow (`agent_steps`, read 2026-12-23: review-article 15,
enrich-source 11, compile-article 9, acquisition-sweep 7, plan-goal 5, propose-articles 4, currency-check 4).

**The laws that stop a declaration from drifting** (the "no second copy" rule applied to topology):

- `StationsLaw` (automation-model test kit, used by every workflow's existing contract suite): every checkpoint name
  a scripted run journals matches exactly one declared station, and the stations' order agrees with the journal's
  order on every scripted run. A new step without a station fails its own workflow's suite.
- `FlowsLaw` (same kit, used by every kind contract of S11 and the library's ingest contract): the
  `ManagerKindDefinition.Site` the suites run on records each `add`/`chain` (item kind → item kind), each approval
  opened (item kind → approval kind) and each job enqueued. Every recorded transition must be a declared flow. A
  kind that starts chaining somewhere new fails its own suite until the flow is declared.
- The reverse (a declared flow that no suite ever exercises) is reported by the law as **unexercised**. That is a
  failure, because a declared line nobody can produce would always be idle on the floor.

Rejected: inferring the topology from history (`manager_events`, `jobs`, `agent_steps`). It shows only what happened
recently, it changes with load, it costs scans of 157k steps and 634k events, and a new kind's line would be missing
until it first ran.

### 1.4 Scopes

| scope | nodes | counts filtered by |
|---|---|---|
| **instance** | every declared source; workflows collapsed into their item kinds (a pipeline is the station strip only at pipeline scope) | nothing |
| **goal** (`slug`, with descendants by default, D7) | the item kinds of the goal's `seed:`/`watch:` managers, the library-wide kinds that carry its items (oa-ingest links goals, acquire items have `goal_slug`), approvals whose subject is the goal or its articles | `agent_managers.goal_slug`, `jobs.goal_slug` (index `jobs_goal`), `queue_items_goal`, approval subjects (`approvals_subject`) |
| **pipeline** (`WorkflowDefinition.Id`) | the workflow's stations in order, preceded by its item kinds' queues and followed by the approvals and items its flows lead to | runs of that pipeline |

Scopes change counts and node sets, never the topology rules. The goal and pipeline topologies are sub-graphs of the
instance topology plus the station strip. That is a law (§7, F2).

## 2. Live state per line

### 2.1 The statuses

| status | drawn | meaning |
|---|---|---|
| **Working** | green-and-black arrow tape, stripes and arrows travelling downstream; the receiving building's windows lit and its moving part in motion | at least one item on the line is moving: its run is queued or running, or its job is running |
| **Scheduled** (D1) | amber-and-black arrow tape, still, clock tag with the time | nothing moves and nothing is wrong: an autopilot decision will come at a known time (#148's "Autopilot will handle"), a cron will fire, a retry waits for its backoff |
| **Issue** | red-and-black arrow tape, still, a stop bar across it at the receiving end, `!` tag with the reason | items wait and something must change: a person must decide, a cap or budget is reached, a provider is off or below its floor, a run failed or paused, the drain is on, the scheduler has not passed for too long |
| **Idle** | grey and dark-grey striped tape, no arrows, no tag | no item on the line |

The issue text names the handler, from #148's disposition: **you** (an owner decision, a setting), **autopilot** (when)
or **held** (by what). It names the unblocking action where the reason has one, reusing #128's goal projection and
`StallsContract`'s unblocking command (`../m9/s11-s13-plan.md` §2.5).

### 2.2 How a line gets its status (pure, `am/domain/automation/floor/LineStatus`)

For a line `u → v` carrying items of kind `k`:

1. `onLine` = the open items at `v` whose kind is `k` and whose origin agrees with `u` (`Manager.Item.Origin`:
   `chain`/`selection` for an upstream kind, `cron` for the supervisor, `ingest` for the ingest line). If an origin
   does not tell the upstream kinds apart, every incoming line of `v` with the same item kind shares the queue state,
   and the tooltip says so.
2. Empty → **Idle**.
3. Some item is `Active` with a run that is `Queued`/`Running`, or the job is running → **Working**. The waiting rest
   is listed in the tooltip with its reasons.
4. Otherwise every item gets a reason, and the line's reason is the **dominant** one under one total order:
   `Fault > Person > Setting > Provider > Drain > Capacity > Scheduled`. Ties break by count, then by the oldest
   item, then by item id, so the result is deterministic.

The per-item reason is a **total match** on values other code already produces. That mapping is the only floor rule:

| source of the reason | value (N) | floor reason |
|---|---|---|
| scheduler's last pass (`SchedulerService.status`, S12; `Pass.Decision.waiting`, `am/.../scheduler/Pass.scala` l.73) | `Budget` | Setting (budget key) |
| | `Starved` | Provider (with `PlanStanding.Verdict.Blocked`'s reason and `until`; live: "planner chain below its plan floor; frees ~…") |
| | `Draining` | Drain (who set it, since when) |
| | `UnfinishedGoals` | Setting (`max-unfinished-goals`; with #125's blocked-parents count) |
| | `PoolFull(pool)` | Capacity, or Provider if the pool is held |
| | `ManagerFull`, `NoPlaceFree`, `Busy`, `WaitsFor`, `ArticlesInProgress` | Capacity or Scheduled (the item ahead of it is named) |
| item hold (`Manager.Item.Hold`, `Manager.scala` l.608) | `until` date / `untilSource` / approval / legacy `focus` | Scheduled (date) / Person (acquire the source) / follows the approval / released once (S12) |
| backoff (`notBefore` > now, failures > 0) | `Backoff` (verified) | Scheduled (retry at), or Fault once `max-failures` stopped the item |
| approval (`DecisionPolicy.actor`, l.15; `deadline`, l.20) | `Owner` / `Agents` with deadline | Person / Scheduled (at the deadline or the next cap window) |
| run (`RunState`, `OpenWork.Paused.cause`) | `Paused` / `Failed` / `Waiting` | Fault with the cause's issue text / Fault / follows its approval |
| job (`util.jobs.verified.Stage`) | failed or interrupted, with no later success of that kind | Fault with the job's first problem entry |
| supervisor | the last pass is older than `3 × tick-seconds` | Fault on the scheduler desk: "no pass since hh:mm" (#130's stuck tick is then visible, not hidden behind stale reasons) |

The table's left column is the whole of the input. Each right-column value is a `Floor.Reason` case that carries the
original value (`Floor.Reason.Scheduler(why)`, `Floor.Reason.Approval(actor, deadline)`, …), so the tooltip renders
the scheduler's own wording through its Markdown, not a paraphrase.

### 2.3 Read model and the operation

- **am `domain.automation.floor`**: `Floor` (records above), `FloorTopology.of(workflows, jobKinds, housework,
  scope)` (pure; cached per `(registry generation, scope)`), `LineStatus` (pure §2.2), `FloorService` (trait;
  `Implementation` over a `Transactor`, the `FloorSnapshot.Repository`, `SchedulerService`, `DecisionPolicy`,
  `PlanPoolService`; `InMemory` over the shared `AutomationState`), `FloorSnapshot` (the batched facts).
- **ai**: `PostgresFloorSnapshotRepository` (`private[floor]`, `(using DbCon)`), four queries (§2.4).
- **aw `api.automation.floor`**: `FloorView { revision, generatedAt, passAt, scope, nodes: Vector[NodeView],
  lines: Vector[LineView] }`. `NodeView` carries `queue` (the first `shown` items: label, age, reason, window link),
  `queued` (count), `inProgress` (runs or jobs: label, station k of n, progress text) and `disposition` counts (you,
  autopilot, held). `LineView` carries its status, reason and count. Records derive `JsonCodec, KindlingsSchema`.
  `FloorMarkdown` renders the text equivalent as one table of lines (from, to, status, reason, count, handler), then a
  table of nodes. `FloorOperations.Show` takes `scope: instance | goal:<slug> | pipeline:<id>` and `since:
  Option[Revision]`. It answers `Changed(view)` or `Unchanged(revision)`.
- **as**: `FloorControllers.show(caller, scope, since)` is the one parse boundary (an unknown slug or pipeline is a
  400 with its reason). `FloorHandlers` bind it to REST `GET /api/agents/floor`, the MCP tool `floor` (read
  permission `ResearchRead`) and the CLI `histmersion agent floor [--goal SLUG] [--pipeline ID] [--json]`. One
  implementation, three surfaces (AGENTS.md "One implementation per operation").
- **Revision**: `hash(pass sequence, max(manager_items.updated_at), max(jobs.updated_at) over live statuses, max
  approvals id/decided_at, registry generation)`. It is computed by the cheapest of the four queries. `Unchanged` is
  answered before the other three run.

### 2.4 Cost at live volumes (live, read-only, 2026-12-23)

| table | rows | what the floor reads |
|---|---|---|
| `agent_managers` | 425 (seed 209, watch 214, review 1, enrich 1) | joined to open items by id |
| `manager_items` | 5,862; **open 370** (propose-articles 138 pending, acquisition-sweep 85, currency-check 85, plan-goal 59 active, article-review 2, article-compile 1) | open only, index `manager_items_next` |
| `jobs` | 14,782; **live 62** (58 plan-goal `waiting` since 2026-11-27, 4 paused) | live statuses (`jobs_status_page`), failures in the last day by kind (`jobs_kind_status_page`) |
| `agent_steps` | 157,335 | only the newest step of each live run (pkey `(job_id, seq, attempt)` backward) |
| `approvals` | **207 open** (edge 138, goal-plan 58, status-change 11) | open by kind (`approvals_state_page`) |
| `queue_items` | acquire 446 open, tasks 108 open (log 20,403 open, not read) | counts by list and goal (`queue_items_list`, `queue_items_goal`) |
| `manager_events` | about 634k; 13,154 in 7 days (9,886 `starved: planner chain below its plan floor`); **last `started` 2026-12-20 06:00** | **not read** (no index on `at`: a 1-hour window is a parallel seq scan, 70 ms) |

Measured with `EXPLAIN ANALYZE`, warm: open items with kinds, counts, oldest item and the first 5 per (kind, status),
**2.7 ms**. Live runs with their current step, **6.9 ms**. The approval and list counts are index-only aggregates
(under 2 ms each in the counting reads above). The snapshot is about **15 ms** of database time, the pass comes from
memory, and the pure status pass over about 400 items and 50 lines is under 1 ms. Target: server p95 **≤ 50 ms** at
restored density, measured with a stalled candidate search running (#130's `NonBlockingTick` setup). A poll and its
redraw then fit the 100 ms budget, and hover (§3.5) needs no request at all.

**Rates and station durations stay off the poll path** (§4.1). Measured the same way, departures per pipeline over
24 h are an index range on `jobs_kind_page` (under 1 ms). Arrivals per item kind scan `manager_items`, which has no
`created_at` index: 5,862 rows, 3–140 ms depending on the load. Median station durations over the last 50 runs per
pipeline join 350 runs to about 4,300 steps: **1.7 s** cold, because the per-pipeline "last 50" walks
`jobs_kind_page` and filters on `pipeline`. So `FloorService` keeps rates and durations in a value it owns. They are
refreshed at most every `ui.floor-rates-refresh-seconds` (new key, default 60) on a bounded `util.runtime` worker,
never inside a request. The view carries their `measuredAt`. An index `jobs (kind, pipeline, created_at DESC)` would
make the durations about 20 ms. It is not proposed (D8): a 60 s cadence is enough for a rate.

The live numbers also show what the floor is for. At instance scope today it would show propose-articles and
plan-goal lines **red**: "planner chain below its plan floor; frees ~…", the provider, handler you or the plan floor
setting. Nothing has started since 2026-12-20 06:00. The goal-plan approval node shows **58** waiting since
2026-11-27, split by #148 into autopilot (scheduled: the day's cap) and you. That is the #121 situation, readable in
one look.

### 2.5 Push or poll

Next has no push mechanism. Every live view polls: the counters every 30 s, a followed job every 1 s, the activity
list every 15 s (`reference.conf` `ui.counters-poll-seconds`, `ui.job-poll-ms`; M `ActivityView.scala` l.281). The
floor's state changes at most once per supervisor tick and per run step. Proposal (D2):

- Poll `Show(scope, since = last revision)` every `ui.floor-poll-ms` (new key, default 2000, env override) only while
  the window is open, not minimised and the document visible. An unchanged answer costs one cheap query.
- Re-ask at once after the page's own action (deciding an approval, resuming a manager), as the counters do.
- SSE (one stream of revisions for every live view) is a separate, app-wide change. It is worth doing once several
  views want it: tapir's netty-sync streaming support must be checked with cellar first, and so must the CSP and the
  key gate. It is not needed for the 100 ms budget, which is about hover and the endpoint.

## 3. Rendering in the web UI

### 3.1 Layout (pure Scala in `web`, package `web.floor`; laws on Scala.js)

A layered layout, computed **once per topology** and cached by the topology's hash. Live state never moves a node,
so nothing jumps while the owner watches.

1. **Feedback lines.** Cycles exist (article-review → infer-filter → article-review; extend → propose-articles). A
   DFS in declared order marks the lines that go back, and they are laid out reversed. They are drawn as return lines
   routed along the floor's back edge with a "↺" badge.
2. **Layering.** Longest path from the sources, then each node is pulled right to just before its earliest consumer,
   which shortens spans. Ties are broken by the declared order.
3. **Long lines** get dummy cells per layer, so each line segment spans one layer.
4. **Crossing reduction.** Barycentre sweeps down and up, at most 8 rounds, plus adjacent transposition. Ties are
   broken by node id. The result is kept only if it has fewer crossings than the input order (a law, not a hope).
5. **Grid assignment.** Rows by the median of neighbours (a simplified Brandes–Köpf), snapped to integer cells with
   one empty row between groups. The control desks get their own strip at row −2.
6. **Isometric projection** of cell `(layer c, row r)`: `x = (c − r)·W/2`, `y = (c + r)·H/2`, with `H = W/2` (2:1
   dimetric). The cell size `W` is a token (`--floor-cell`). Lines follow the grid axes only: along a row (`i`),
   then across (`j`) on the half-cell line in the gap before the receiving layer, then along the receiving row: a
   straight, L- or Z-shaped route with right-angle turns on cell centres or half-cell lines, never through another
   node's plot. A law checks it: every route segment is parallel to `i` or `j`, and consecutive segments alternate.
   On screen the lines run on the two 2:1 diagonals and are drawn as bands lying on the ground (§3.3).

At instance scope there are about 30 nodes, 45 lines and 8 layers. A pipeline scope has up to about 20 cells. The
algorithm is O(rounds · E · log V). It runs in well under a millisecond here, so no worker is needed.

### 3.2 Canvas 2D with DOM proxies (D3)

- **Why canvas.** It is next's established answer for drawn graphics that must follow the stylesheet. ADR 0025 (map
  markers) and W's `web/graph/GraphPanel.scala` with `CitationLayout.Settings.read` both read every tunable from a
  CSS custom property and every colour from a token (`web.kernel.map.MapColour.of(token, element)`). Positions from
  data never become DOM attributes or inline styles, which keeps AGENTS.md's styling rule without a new exception.
  At this size SVG would perform as well. But it would put layout coordinates into SVG geometry attributes (`points`,
  `d`, `transform`), a form the rule does not yet name, and it would animate about 50 dash offsets through the DOM.
- **One canvas, one `requestAnimationFrame` loop**, running only while some line is Working, the window is visible
  and motion is Full (`web.kernel.map.SystemMotion`, plus the app's own `MotionPref` from M10 S3). Otherwise it draws
  once per state change. The tapes are drawn under the iso matrix (`setTransform`), each segment clipped to its band,
  with the stripe-and-arrow pattern offset by the frame's phase; the buildings are pre-drawn once per theme and size
  into an offscreen canvas per kind and state and blitted. The mock draws about 2 000 shapes for 13 buildings and 11
  pipes (about 360 of them stripes); at that count a frame is still a few ms (ADR 0025 measured a few hundred shapes
  in 1–3 ms), and the offscreen buildings leave only the tapes and moving parts per frame. F6's frame budget
  (≤ 4 ms at 3× CPU) holds it.
- **Proxies.** A `ul` of `button`s, one per node and one per line with a status other than idle, laid over the canvas
  through `--x`/`--y` custom properties written by `boundary-dom` (`writeProperty`). A stylesheet rule places them,
  which gives focus rings and anchors the hover card. They carry the accessible name ("propose-articles: 138 waiting;
  line from goal-plan: issue, planner chain below its plan floor"). The canvas is `aria-hidden`.

### 3.3 Visual language (original art; see the mock)

The owner's direction (2026-12-23) is binding. It is **clean, not gritty or industrial**: a clean isometric grid; on
it, small buildings for the nodes, each showing what the node does and whether it is active; pipes between them
showing the flow, moving when it flows, stopped with a reason when stuck and quiet when idle; and each node's queue
stacked over it. The art is original and both themes come from tokens.

The owner's review of the first mock (2026-12-23, binding) added three rules, which this section and the mock now
follow: pipes lie **on** the isometric ground and run along its axes only; pipes look like **arrow hazard tape** in a
status colour; and each kind of work has a **little building that explains its function at a glance**.

**One projection for everything.** Every shape is defined in grid space and drawn through the one isometric matrix,
so nothing can sit at a screen angle of its own. A cell `(i, j)` at height `z` goes to
`x = (i − j)·W/2`, `y = (i + j)·W/4 − z·Z` (`W` = `--floor-cell`, `Z` its height step). Four affine frames cover
every drawing: the **ground** (`(i, j)`, matrix `[W/2, W/4, −W/2, W/4]`), a **level** at height `z` (the same,
lifted), the **left wall** (`j` constant; `(i, z)`) and the **right wall** (`i` constant; `(−j, z)`). A sloped
surface (a drafting table, a scanner's input tray) is the level frame with a shear. A window, a book spine, a pinned
card or a clock face is a plain rectangle or circle drawn in a wall frame, so it is foreshortened like the wall; a
sheet of paper or a blueprint is drawn in a level frame. Canvas 2D does the same with `setTransform` per frame (§3.2).
Only figures, the radar dish, the magnifying glass and the text (labels, tags, cards) are drawn upright in screen
space; they are objects standing on the floor, not markings on it.

- **Ground**: a light, even isometric grid (thin `--floor-grid` lines on `--floor-ground`). It has no texture, no
  dirt, no terrain, no shadows beyond one flat offset, no bitmaps and no sprites. Every shape is drawn from tokens.
- **Buildings**: one little building or figure per node, on a one-cell plot, built from boxes of three flat faces
  (top, left, right, in three tints of one colour), so each reads as a solid without shading tricks. The walls carry
  the node's **family colour** (agent violet, machine cyan, person rose, manager slate, control teal, buffer grey);
  the props carry neutral material tokens (paper, wood, steel). **What the building is says what the work is**, so the
  floor reads without the labels:

  | node (source) | building | its moving part (only while active) |
  |---|---|---|
  | acquisition-sweep (workflow) | a radar station: a low block with a dish on a mast | the dish turns |
  | oa-ingest backlog (buffer) | an open shed, back walls and a lean-to roof, crates and paper bundles stacked inside (one bundle per waiting item, up to four) | — (a buffer waits by design) |
  | ingest · OCR (job) | a scanner: a sheet on the input tray at the back, a printed sheet with text lines in the output slot | the printed sheet slides out |
  | enrich-source (workflow) | a library: a gabled house whose front wall is a shelf of book spines | — (lit windows) |
  | managers (seed:/watch:, by kind) | an office block of lit windows, a person at a desk in front holding a clipboard | — (lit windows) |
  | plan-goal (workflow) | a drafting table with a blueprint and a lamp on an open platform | — (the lamp lights) |
  | propose-articles (workflow) | a notice board with pinned cards (one per waiting proposal, up to nine) under a little cap | — |
  | compile-article (workflow) | an open studio with a writing desk, a typewriter and a growing stack of pages | the page in the typewriter rises |
  | review-article (workflow) | an open studio with a desk, a page on it and a large magnifying glass over the page | the glass moves over the page |
  | approvals (goal-plan, article-plan, article-publish, …) | a booth with a figure at a desk with a rubber stamp, and a gate barrier across the outgoing pipe | the stamp comes down |
  | scheduler | a clock tower with a clock face on both visible walls | the minute hand turns |
  | autopilot (instance scope, beside the scheduler) | a robot at a desk of rubber stamps | the stamp comes down |
  | other jobs and housework (refs, lint, backup, export, re-fetch) | a workshop block with a roller door and a sign for the job (F5a draws each one; the mock shows OCR) | the door's light |

  - **"Uses a model"** is one shared cue: a **spark on a thin mast** at the building's back corner, in
    `--floor-agent`, glowing slowly while the station runs. Every model-backed node has it and nothing else does, so
    the cue does not depend on the building.
  - **Who decides an approval** is the figure in the booth: a **person** when it waits for you (`DecisionPolicy.actor`
    is `Owner`, #148), a small **robot** when the autopilot decides. The **stamp's pose** says whether an item waits
    for that decider: raised above the desk while one waits, resting on the paper when nothing does, and stamping (a
    short loop) while approved work passes. The **gate** is the approval's outflow: down across the outgoing pipe
    while nothing is let through, raised while approved items pass. The robot has no antenna, so it is never read as
    the model spark.
- **Active or not, on the building itself**: windows lit (`--floor-lit`) and the building's one moving part in motion
  while a run or job is in progress; windows dark and the part still when nothing runs. A red flag on the roof when
  the node has an Issue line in or out, an amber clock flag when Scheduled. Reduced motion keeps the lit windows,
  the flags and every pose, and stops every movement (each part is drawn in its rest pose).
- **Queue** stacked over the building: up to `--floor-queue-shown` cards (default 3, as in the mock; more stacks collide with the buildings behind), the next item nearest the roof.
  Each card above is more transparent (opacity by rank from `--floor-queue-fade`). A `+N` tag at the top shows when
  more wait. A card shows the item's short label (a citekey, a goal slug, an article). The full text is in the hover
  card.
- **In progress** on a small sign in front of the building: "2 running · station 3/7" or the job's progress text.
- **Pipes are arrow hazard tape painted on the floor.**
  - **Route**: along the grid axes only, along `i` or along `j`, never at another angle. A line between cells in one
    row or column is straight; any other line is L- or Z-shaped, with right-angle turns on cell centres or on the
    half-cell lines between cells (§3.1, step 6). A pipe starts and ends at its plots' edges.
  - **Band**: each straight segment is a rectangle in grid space, `2w` wide across its axis, extended by `w` at an
    inner turn so the corners close square. Its ends, its stop bar and every cross-line are therefore parallel to the
    other grid axis, and on screen the band is foreshortened exactly like the tiles. None of its lines is
    perpendicular to the band on the screen.
  - **Pattern**: diagonal stripes, alternating `--floor-tape-dark` with the status colour, laid at 45° **in grid
    space** (period 0.2 cell) and projected with the band, so they skew like a stripe painted on the floor. Every
    1.2 cells a short plain window of the status colour carries a dark **arrowhead** (a chevron, also in grid space)
    pointing downstream.
  - **Working**: green and black. Stripes and arrows travel downstream together (the pattern group translates by one
    arrow period along the segment's axis, clipped to the band), at one of three speeds (slow, normal, fast) chosen
    from the line's rate (§4.1).
  - **Scheduled**: amber and black, still, arrows shown, with a clock tag ("◷ autopilot · 00:00 UTC").
  - **Stopped (Issue)**: red and black, still, arrows shown, a white **stop bar** across the band at the receiving end
    (wider than the band, parallel to the other axis), and a `!` tag that reads the reason in a few words ("planner
    below its floor").
  - **Idle**: grey and dark grey stripes (`--floor-idle`, `--floor-idle-dark`), still, **no arrows**, no tag.
  - **Tags** sit just below the band, a little past its middle towards the receiving end (where labels of the two
    buildings are not); the rate ("6 a day") is printed beside a working band.

  A band's width grows with the receiving queue (`w` from 0.1 to 0.17 cell, log scale, capped). Pattern (arrows
  moving, arrows still with a clock, arrows still with a stop bar, no arrows), tag text and colour each carry the
  status, so colour is never the only signal. Reduced motion stops the bands; the arrows stay as static shapes.
- **Palette**: calm and saturated. Each family gets one hue: agent violet, deterministic cyan, person rose, manager
  slate, control teal. Status keeps green, amber, red and grey. Both themes are defined, and the dark one is not
  simply inverted: the buildings stay mid-tone on a deep ground and the lit windows carry the glow.
- **Tokens**: `--floor-ground`, `--floor-grid`, `--floor-ink`, `--floor-lit`, `--floor-agent`, `--floor-machine`,
  `--floor-person`, `--floor-manager`, `--floor-control`, `--floor-working`, `--floor-scheduled`, `--floor-issue`,
  `--floor-idle`, `--floor-idle-dark`, `--floor-tape-dark`, `--floor-paper`, `--floor-wood`, `--floor-steel`,
  `--floor-blueprint`, `--floor-figure`, `--floor-cell`, `--floor-queue-shown`, `--floor-queue-fade`,
  `--floor-line-load`. They are defined
  in `:root` and redefined in the dark block. Face tints are computed from a family token by two fixed mixes
  (`color-mix` read back through the computed style, as `MapColour` does), so a theme sets one colour per family.
  E-STYLESHEET's generated `Token` cases make a missing token a compile error. A `StyleTokensSuite`-style test checks
  the contrast of each status colour against `--floor-ground` and against `--floor-tape-dark` at ≥ 3:1 for
  graphics, in both themes (the tape must read as two colours, and as a whole against the floor).
- **Legend** (in the window's toolbar menu and on the specimen sheet): each building with its one-line job, the
  booth with a person and with a robot, the four tapes, the model spark, the queue stack, lit and dark windows. The
  mock's legend is the text to use.

### 3.4 Keyboard and the text equivalent

- **Focus order** follows the layout: layer, then row, nodes before the lines leaving them. It is a law over the
  layout. Tab enters the floor at the first node. ←/→ follow a line upstream or downstream (the first in row order),
  ↑/↓ move within a layer, Enter opens the node's window (§3.5), Escape returns to the window's toolbar.
- **The table** ("Show as table", a toggle in the window's toolbar, always in the accessibility tree) has one row per
  line: from, to, status, reason, handler, count. It then has one row per node: queue, in progress. These are the
  rows `FloorMarkdown` writes for MCP and the CLI, so the three cannot disagree.
- **Reduced motion**: the tapes, the buildings' moving parts and the spark's glow stand still. The arrows, stop bars,
  flags, lit windows, stamp poses and gates stay as static shapes, and the `!` badge stays.

### 3.5 Hover, links and the windows model (M10)

- **Hover and focus** show a hover card (an HTML element placed by `--tip-x`/`--tip-y`) built from data already in
  the `FloorView`. The ≤ 100 ms budget is therefore client work only. The card shows the node or line, its next items
  (name, age, reason, handler) and links. Links open windows: the goal (`WindowKey.GoalPage`), the approvals
  (`Approvals`, filtered by kind), the managers (`Managers`/`manager:{id}`, M10 S10), runs (`Runs`, `/run/{id}`) and
  jobs (`Jobs`, `/job/{id}`). The keys are W's `web/windows/WindowKey.scala`.
- **The window**: a new `WindowKey.Floor(scope: FloorScope)` with wire `floor`, `floor:goal:<slug>` and
  `floor:pipeline:<id>`, held to the existing laws (hash round trip, idempotent open). It is opened from
  Research › Overview ("Show the floor"), from a goal page ("This goal's floor") and from a run ("Its pipeline"). A
  `ResizeObserver` re-fits the canvas to the window. Pan by drag, zoom by wheel or ±, and "fit" on the toolbar, with
  the same handling as `GraphPanel`. Polling stops while the window is minimised.
- **Phone**: the window becomes M10 S11's sheet, and the table is the default view below `PageWidth.Narrow`. An
  isometric floor at 390 px is not readable.

## 4. Prior art and options

| tool | layout | rendering | what to take | why not use it |
|---|---|---|---|---|
| Airflow 3 graph view | layered, left to right (React Flow since 3.1; an Airflow 3.1.6 issue reports non-LR orientations broken) | DOM/SVG via React | status overlaid on each task, grouping | a React app, not a library; Airflow is task-centred, not queue-centred |
| Dagster asset graph | dagre (team statement) | SVG, nodes drawn by React; layouts cached in IndexedDB | **cache the layout by topology**, which we adopt | React; dagre does no edge routing |
| Prefect flow-run graph (`@prefecthq/graphs`) | own, time-on-x | PixiJS (WebGL) with pixi-viewport | canvas-class rendering for large graphs | WebGL is overkill at 30 nodes; adds a vendored runtime |
| Argo Workflows UI | layered DAG (not verified for this design) | SVG | per-node status icons, small graphs readable | — |
| GitHub Actions run graph | columns by `needs` depth | DOM | columns as layers, status icon plus colour | — |
| dagre (MIT) | Sugiyama, no edge routing | — | the algorithm's stages | would be vendored under CSP `'self'`; our graph is small, and we want laws over our own deterministic code |
| elkjs | ELK layered with routing (licence listed as EPL-2.0, to be verified against its LICENSE) | — | quality reference | about 1.4 MB, licence fit with the AGPL unverified, a web worker recommended |
| isomer (MIT, unmaintained), isoflow / FossFLOW (MIT, React editors) | none: free placement | canvas or SVG prisms | iso projection maths | no layout; isoflow is an editor app in React with its own look |

### 4.1 The production-line metaphor (the owner's inspiration)

The idea behind #149 is that a factory game is a natural tutorial for distributed systems. Queues, throughput,
backpressure and bottlenecks are visible there at a glance rather than inferred from tables. Four essays make that
case:

- **Ruurtjan Pul, "Understanding Kafka with Factorio"** (2019; [Medium](https://ruurtjan.medium.com/understanding-kafka-with-factorio-74e8fc9bf181),
  mirrored on [Hacker Noon](https://hackernoon.com/understanding-kafka-with-factorio); Medium refused the fetch, read
  through the mirror and search summaries). Topics as lines of items, partitions spread over a group's consumers, a
  partitioner choosing the line, offsets as checkpoints. In the [r/programming thread](https://redlib.hbubli.cc/r/programming/comments/1g8phhy/understanding_kafka_with_factorio)
  the author notes where the analogy breaks: offsets and several consumer groups. It shows hot partitions well.
- **Kyle Kingsbury (aphyr), "A Satisfactory Way of Building"** ([aphyr.com](https://aphyr.com/posts/351-a-satisfactory-way-of-building)).
  A pattern language for factories. "Each factory, and each connection between factories, should offer
  backpressure"; mixed materials on one line deadlock or starve, so give each its own channel; buffers between
  stages absorb stalls; load shedding trades efficiency for liveness; production graphs should be acyclic and flow
  one way; stage-based layouts make bottlenecks easy to find.
- **"Factorio and Software Engineering"** ([engineered.at](https://engineered.at/articles/factorio-and-software-engineering)).
  Spaghetti versus structure; fixes that cascade (more boilers lead to water problems, which lead to a coal
  shortage); migrating to a new refinery before retiring the old one.
- **Coding Blocks, "Coding lessons from Factorio"** ([codingblocks.net](https://www.codingblocks.net/programming/coding-lessons-from-factorio/)).
  Watch production against consumption: "If you are using a resource faster than you can make it, then you are
  eventually going to suffer outages because of it."

What the floor borrows is **the concepts and a general visual vocabulary** (lines that move or stand still, queues
you can see, a bottleneck you can point at). **Nothing else is borrowed.** No sprite, palette, UI layout, icon or name
of any game is used. The floor's words are our own: *pipe*, *station*, *building*, *desk*, *queue*, never belt,
inserter or assembler in the UI. Its look is the owner's clean isometric direction of §3.3: a plain grid, small
three-face buildings that show their work, arrow tapes painted on the floor. Hazard tape is a generic safety
marking, not any game's art. The mock was drawn to that rule: no textures, no dirt, no metal or industrial
materials, no item icons travelling on pipes.

| concept in the essays | in Histmersion's automation | how the floor shows it | data |
|---|---|---|---|
| **belt / topic**: a queue between two machines | a line `u → v`: the open items of kind `k` waiting at `v` (§2.2) | the line itself; the queue cards above `v` | `manager_items` open, approvals open, live jobs |
| **items moving** | an item's run queued or running, a job running | Working: the tape's stripes and arrows moving downstream | run and job states |
| **backed-up belt / backlog** | a queue that grows: more items arrive than leave (live: 138 propose-articles pending, 58 goal-plan runs waiting since 2026-11-27) | the line thickens with the queue (`--floor-line-load`, log scale, capped); the node shows **in vs out per hour** with a ▲ when the queue grew over the rate window | arrivals: `manager_items.created_at` and approvals created in the window; departures: runs settled (`jobs_kind_page`) and items settled |
| **backpressure** (aphyr: every connection should offer it) | **mostly absent**: upstream kinds keep producing while downstream waits; only the unfinished-goals limit, caps and the drain push back | where a cap or limit is the reason, the upstream line shows "held back by …" (Setting); where nothing pushes back and the queue grows, the node says "no backpressure: queue +N/day" | `Pass.Why` (`UnfinishedGoals`, `Budget`, `Draining`), rates |
| **starved machine**: its input belt is empty | a node whose incoming lines are all Idle while its outputs could take work | grey incoming lines; the node is dimmed | statuses |
| **input present but the machine stops** (no power, no fuel) | items wait but no place, budget or provider admits them. Note the name clash: our own `starved` event means **provider-starved** (the plan floor), which is this row, not the previous one | Issue, with the provider's reason and `until` | `Pass.Why.Starved`, `PlanStanding` |
| **throughput per line** | settled items per hour on the line, over `ui.floor-rate-window` (new key, default 24 h) | a number on the line at zoom ≥ 1 and in the card; tape speed in fixed steps (0, slow, normal, fast) from the rate, not continuous | runs settled by pipeline; settled items by kind |
| **bottleneck** (the slowest stage limits the chain) | the node with the largest queue whose inflow exceeds its outflow while some line below it is Idle. At pipeline scope: the station with the largest median duration over the last runs | one **bottleneck marker** (a double outline) on at most one node per scope, with the reason in the card ("queue +40/day, out 3/day; downstream idle") | rates, statuses; station durations from `agent_steps` of the last 50 runs per pipeline (`jobs_kind_page` then the step pkey) |
| **buffer chests between stages** (aphyr) | the oa-ingest backlog, the acquire list, the scheduler's waiting queue: deliberate buffers | buffers are drawn as low trays, not machines, so a full buffer reads as "by design" until its outflow stops | the kinds' runless and list sources |
| **mixed items on one belt deadlock** (aphyr) | one item kind fed by several upstream kinds, or one pool shared by several roles (the planner chain serves plan-goal, propose-articles, ranking) | the shared-queue rule (§2.2.1) said in the card; a pool-held reason lists every line it holds | `PoolFull`, `PlanStanding` per pool |
| **load shedding** | proposals dropped by the checks, empty sweeps (#127), auto-rejected approvals | a small "dropped" tally on the node, with a link to the tasks #127 creates | S11's #127 tasks |
| **acyclic, one-way flow** | feedback (review → infer-filter → review, extend → propose) is real but should be rare | feedback lines drawn as returns along the back edge (§3.1), so the main flow reads left to right | layout |
| **hot partition** | one goal taking most of a kind's places under goal-first | the card's per-goal share ("3 goals hold 80 % of the queue") | open items by `goal_slug` |
| **refactor without downtime** (engineered.at) | the cut-over under a drain (`../m9/s11-s13-plan.md` §4.3) | the drain makes every line Issue "drained by you since …", so the floor doubles as the cut-over's check that nothing moves | `Drain` |

**What must be readable at a glance**, from across the room and in this order:

1. **Is anything moving?** That means green motion somewhere. If nothing moves, the scheduler desk says why (drain,
   no pass, every provider blocked).
2. **Where is the one bottleneck?** At most one marked node per scope, with its queue and rates.
3. **What waits for me?** Person nodes with a count and a red line, distinct from what the autopilot will handle
   (amber, D1).
4. **What is growing?** ▲ on nodes whose inflow exceeds outflow, the thing that becomes the next outage (Coding
   Blocks' rule).
5. **What is idle by design and what is starved?** Grey lines into a dimmed node versus red lines with a reason.

The bottleneck and growth markers are **presentation over facts**: rates and queue sizes the snapshot counts. They
decide nothing in the scheduler and copy none of its rules. They are pure functions in `Floor` with their own unit
tests (§5: `BottleneckSuite`, one case each: none, a clear one, a tie broken by queue then id, a pipeline station by
median duration).

### 4.2 Recommendation

Write our own layered layout in pure Scala (§3.1), project it onto an isometric grid, and draw
it on canvas 2D with DOM proxies (§3.2). Reasons:

1. The CSP is `'self'` only, so any JS library is vendored, licence-checked and audited.
2. The graph is about 30 nodes, where Sugiyama's simple stages are enough.
3. Laws (determinism, forward lines, no shared cell, crossings never worse) are easiest to state over our own pure
   functions.
4. The canvas-with-proxies pattern, tokens and settings reading already exist in `web-kernel` and `web/graph`.
5. The look stays original, with no imported art.

## 5. Checks

| check | slice | what it proves |
|---|---|---|
| `LineStatusSuite` (unit, one case each) | F2 | working; failed run (Fault with cause); budget reached (Setting); planner below floor (Provider, `until`); waiting for you (`Owner`); autopilot will decide (Scheduled at deadline); backoff (Scheduled at `notBefore`); drained; no upstream work (Idle); stale pass (Fault on the desk); a mixed line picks the dominant reason; ties are deterministic |
| `FloorReasonsLaw` (generated snapshots, both twins) | F2/F3 | for every waiting item, `floor.reason(item) == Reason.Scheduler(pass.why(item))` where the pass is `SchedulerService.dry` on the same snapshot; for every approval, `Reason.Approval(policy.actor(kind), policy.deadline(r))`; for every goal, the goal scope's dominant issue equals `StallsContract`'s reason |
| `BottleneckSuite`, `RateLaws` | F2 | at most one bottleneck per scope, one case each (none, clear, tie by queue then id, a pipeline station by median duration); growth ▲ iff arrivals > departures over the window; the speed step is monotone in the rate |
| `ReasonOrderLaws` | F2 | the dominant-reason order is total, independent of input order, and monotone (adding a worse item never lowers a line's severity) |
| `StationsLaw`, `FlowsLaw` | F1 | every journalled checkpoint and every observed transition is declared; none is unexercised |
| `FloorTopologyLaws` | F1/F2 | goal and pipeline topologies are sub-graphs of the instance one; a registry refusal for an unknown end |
| `FloorServiceContract` (Postgres + InMemory) | F3 | the same view from the same seeded state; `Unchanged` iff nothing in the revision changed; the total order of queue cards (priority desc, `not_before` nulls first, id) equals the scheduler's |
| `FloorLayoutLaws` (Scala.js) | F4 | deterministic under permuted input; every non-feedback line goes forward one layer per segment; no two cells shared; every route segment is parallel to `i` or `j`, turns alternate axes and no route crosses another node's plot; crossings ≤ the input order's; state changes do not move nodes (the layout takes no state) |
| `FloorFocusLaws` | F5b | focus order is a total order consistent with layer then row; each arrow key is defined or a no-op, never a jump outside the floor |
| browser (Playwright, M10 S2) | F6 | a stalled line shows red with its reason; an idle line grey; queue order and fade; tooltip contents and links; reduced motion (no `requestAnimationFrame` frames, static tapes and parts); keyboard focus order; the table matches the drawing |
| budgets at live density (restored `*_test`) | F6 | server p95 ≤ 50 ms with a stalled search running; hover to card ≤ 100 ms; a poll to redraw ≤ 100 ms; frames ≤ 4 ms at 3× CPU with every line working; no leak over a 10-minute soak |

## 6. Owner decisions (each with a recommendation)

- **D1. Three statuses or four?** #149 names working, issue and idle. Recommended: **add "scheduled"** (amber),
  because otherwise every autopilot-handled approval, cron wait and backoff is red. That would repeat #148's problem
  on the floor: today 58 goal-plan approvals would all be red although the autopilot will decide them under the
  day's cap.
- **D2. Poll or push?** Recommended: **poll with a revision** (`ui.floor-poll-ms` = 2000, visible windows only). SSE
  is a later app-wide mechanism, decided once for every live view.
- **D3. Canvas or SVG?** Recommended: **canvas 2D with DOM proxies** (ADR 0025's pattern, recorded as a short new ADR
  that names the floor). The alternative needs a ruling that SVG geometry attributes are not "values from data" under
  the styling rule.
- **D4. Own layout or vendored dagre?** Recommended: **own**, for §4's reasons.
- **D5. Declared topology with laws, or inferred from history?** Recommended: **declared** (`flows`, `stations`) with
  `FlowsLaw`/`StationsLaw` as their mechanical check (§1.3).
- **D6. When?** Recommended: **F1 rides with M9 S11/S13** (it adds two registry refusals and two laws to suites that
  are being written anyway, and documents the topology for #129's scheduler guide). **F4 runs in an M10 lane when
  one is free.** F2, F3, F5a, F5b and F6 come after the cut-over (F5a may come earlier, beside F4), as `planned.md` says. They need S12's pass, M10 S1/S2/S10
  and the browser harness.
- **D7. Goal scope includes sub-goals?** Recommended: **yes by default**, with a toggle. #121's stalls are mostly
  parents blocked by children.
- **D8. An index on `manager_events(at)`?** Recommended: **no**. The floor does not read events by time. The throughput
  in tooltips comes from `jobs` (`jobs_created_page`) and the last pass.

## 7. Slice plan

| slice | builds | proves | needs | lane-days |
|---|---|---|---|---|
| **F1 — Topology declarations** | `Contributions.flows`, `WorkflowDefinition.stations`, the refusals in `Workflows.of`, the library's, research's and automation's declarations, `StationsLaw`/`FlowsLaw` in the automation test kit | the topology equals what the code does, mechanically | S9/S10 workflows (stations), S11 kinds (flows), S13 `Housework` (its entries; added when it lands) | 2–3 |
| **F2 — Floor model (pure)** | `Floor`, `FloorTopology`, `LineStatus`, `Floor.Reason` (total mapping), dominant order; scopes; rates, growth and the bottleneck marker (§4.1) | every case of §5's unit table; `FloorReasonsLaw`; `ReasonOrderLaws`; `FloorTopologyLaws`; `BottleneckSuite` | F1; S12 `Pass`/`SchedulerService.dry` and `StallsContract`; S8 `DecisionPolicy`; S6 `PlanStanding` | 3.5 |
| **F3 — Snapshot, service, operation** | `PostgresFloorSnapshotRepository`, `FloorService` twins (with the rates and durations refreshed off the request path), `FloorOperations` (REST, MCP `floor`, CLI `agent floor`), Markdown, reference pages, `ui.floor-poll-ms`, `ui.floor-rate-window`, `ui.floor-rates-refresh-seconds` | `FloorServiceContract` on both twins; snapshots; p95 ≤ 50 ms on a restored copy with a stalled search | F2; S12/S13 status reads | 3 |
| **F4 — Layout** | `web.floor.FloorLayout` (§3.1), projection, routing | `FloorLayoutLaws`; golden layouts for the instance and the review-article pipeline | none (fixture topologies); can start now | 3 |
| **F5a — Buildings and pipes (the art)** | `web.floor.FloorArt`: one pure drawing function per building kind and per pipe status over a `Canvas2D` facade, its face tints from the family tokens; a static "specimen sheet" route in the dev build (every building, active and inactive, every pipe status, both themes) | the owner reviews the sheet against §3.3 before F5b. Golden pixel-free checks: each drawing's path list is deterministic and stays inside its cell | F4 (cell size); M10 S3 (`MotionPref`) | 2 |
| **F5b — Window, canvas, proxies, card, table** | `WindowKey.Floor`, `FloorPanel` (canvas, rAF, tokens), queue stacks, in-progress signs, proxies, hover card, table toggle, keyboard, reduced motion, the stylesheet's tokens and rules, the new ADR | `FloorFocusLaws`, jsdom structure tests, `WindowKey` hash laws | F3, F5a; M10 S1 (windows), S10 (link targets) | 3–4 |
| **F6 — Browser and budgets** | Playwright scenarios and budgets (§5) on a restored `*_test` copy, docs screenshot, the user-guide page "Reading the floor" | the browser rows and budgets of §5 | F5b; M10 S2 (Q1 Playwright) | 2 |

Total: **17.5–20 lane-days**. The critical path is F1 → F2 → F3 → F5b → F6. F4 and then F5a run beside F1–F3, so the
owner sees the art on the specimen sheet before any live data reaches it.

## 8. Risks

| risk | control |
|---|---|
| The declared topology drifts from the code | `StationsLaw`/`FlowsLaw` fail the owning suite; unexercised flows fail too |
| Reasons go stale while the tick is stuck (#130) | the view carries `passAt`, and an old pass turns the scheduler desk red: the staleness itself becomes the issue |
| Origins do not tell two upstream lines of one item kind apart | shared-queue rule (§2.2.1), said in the tooltip; a per-origin split only if the owner finds it misleading on live data |
| The instance view is noisy at 425 managers | nodes are kinds, never managers; managers appear as counts and in goal scope |
| The canvas excludes assistive technology | proxies carry names; the table is always present and equals the MCP rows (one renderer source) |
| Motion is tiring or distracting | animation only on working lines and active buildings (one part each), nothing with reduced motion; the loop stops when nothing works |
| Latency regresses as tables grow (`manager_events`, `agent_steps`) | the snapshot never scans either; F3's budget test runs at restored density in CI with the other M10 budgets |
| The look drifts into imitation of a game, or into the gritty industrial look the owner ruled out | the art is the building table and pipe rules of §3.3 and the mock; F5a's specimen sheet is the owner's review point before F5b |
| Small buildings are hard to tell apart at low zoom | each building has a distinct shape, its family colour and the model spark where it applies; the label stays under it; below zoom 0.6 a building is drawn as its family-coloured block with its spark and flag, and the hover card names it |
| Tapes on two axes look different (45° grid-space stripes come out vertical on `i` segments and horizontal on `j` segments) | intended: both are the same floor marking seen in projection, and the arrows give direction; F5a's specimen sheet shows both for the owner's review |
