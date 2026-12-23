# T2 research: goals and automation you can read (2026-12-23)

Status: **research for the post-cut-over lanes**. It covers every issue the roadmap places in theme T2
(`plan-post-cutover-roadmap:rewrite/post-cutover-roadmap.md` §2, with §10–§12 for overlaps, decisions and the
first six weeks). For each issue it gives the problem, what `next` and the M9 stack already do, the design options,
a recommended design a lane can implement, its size in lane-days, its dependencies and the owner decisions it needs.
A combined order closes the document (§19), followed by the decisions in one list (§20).

## 0. Reading this document

**Code positions.** Paths are at `m9-stack` `6aa025515b` unless marked **N:**, which means `next` at `3f4312d4db`.
The automation stack lands on `next` before the cut-over, so the stack is what these lanes build on. Abbreviations:

| short | path |
|---|---|
| `am/` | `modules/automation/model/src/main/scala/com/histmersion/domain/automation/` |
| `as/` | `modules/automation/surface/src/main/scala/com/histmersion/domain/automation/` |
| `aw/` | `modules/automation/wire/src/main/scala/com/histmersion/api/automation/` |
| `ai/` | `modules/automation/infra/src/main/scala/com/histmersion/domain/automation/` |
| `rm/` | `modules/research/model/src/main/scala/com/histmersion/domain/research/` |
| `lm/`, `li/` | `modules/library/{model,infra}/src/main/scala/com/histmersion/domain/library/` |
| `srv/` | `modules/server/src/main/scala/com/histmersion/server/` |
| `conf` | `modules/util/settings/config/src/main/resources/reference.conf` |

**Surfaces.** An operation is a `case object` in its area's `…Operations` catalogue (for example
`aw/scheduler/SchedulerOperations.scala:27-59`). REST, MCP and the CLI are all generated from that one descriptor.
So "an operation on REST+MCP+CLI" in this document means one new case object, its controller method and its
Markdown. When the MCP redesign (T3) lands, the MCP side becomes a member of a task-shaped tool. The descriptor
stays the same.

**Live data.** Light, read-only SELECTs on the live database, run on 2026-12-23. They size the problems. They are
not part of any proof.

| fact | value |
|---|---|
| goals | 214: 119 reviewed, 13 compiled, 82 seeding, 0 done. 64 have no approved plan |
| unfinished goals with an approved plan (the count the limit uses) | **36**, against `max-unfinished-goals = 10` |
| seeding parents with at least one unplanned child | 10 |
| open approvals | **58 goal-plan** (all created 2026-11-27, with 58 `plan-goal` runs `waiting`), **139 edge** (oldest 2026-10-26), **11 status-change** (oldest 2026-10-27) |
| manager items stopped | 33 `article-review`, 16 `article-compile`, 240 `oa-ingest` |
| agent runs, last 30 days | 2,476 propose-articles, 902 acquisition-sweep, 902 currency-check, 705 review-article, 634 compile-article |
| `starved` manager events, last 7 days | about 9,900, almost all "planner chain below its plan floor" |
| open acquire items | 450, of which 423 carry `goal_slug` (160 goals), and 0 are marked `actor = owner` |
| `source_candidates` in state `new` | 214,594 |
| goal→source links | 608: 593 with creator `unknown` (2026-10-19 → 12-03, about 60 a day from 10-23 to 10-29), 15 by `acquisition-sweep` (since 12-06) |
| autopilot advance events (`goal X: a → b (why)`) | 418 since 2026-10-19, parseable |

The picture in #121's diagnosis of 2026-11-27 still holds four weeks later. Three things stand out:

- the deadlock (36 > 10) still blocks every goal plan;
- the 58 goal-plan approvals are an exact instance of #148, because they look like owner decisions and are not;
- proposals run about 80 times a day and produce mostly drops.

## 1. #11 Runless manager items counted under the review pipeline

**Problem.** On master, a manager item that starts no run (the ingest backlog's `oa-ingest`, and the watcher's
items before their pre-check) was counted under `Pipeline.Fallback`, which is the review pipeline. That inflated
the review's numbers on the manager pages.

**What the stack already does.** This is done on the stack.

- `ManagerKindDefinition.Work` is `Pipeline(workflow) | Runless` (`am/workflows/ManagerKindDefinition.scala:73-75`),
  and every `ItemKind` declares its own work (the watch kind declares `Runless` at
  `lm/managers/WatchKind.scala:40`).
- `Steering.Summary.of` tallies by item kind and by status. A runless kind shows `Work.Runless` and is never folded
  into another kind (`am/managers/Steering.scala:394-431`).
- The scheduler's snapshot never makes a runless item a candidate (`am/scheduler/Snapshot.scala:140`;
  `ModelStanding.scala:90`).
- The test `SteeringContract` "#11: runless items count under their own kind, never another; totals by status and
  by kind agree" covers it (`modules/server/src/test/.../SteeringContract.scala:265`). `Pipeline.Fallback` no longer
  exists.

**What is left.** Only an audit of the counters that sit outside the manager pages: the research overview's
counters and the board counters (M9 S2's "board counters" capability gap), and the activity list. None of them may
group manager items by `jobs.pipeline` and fall back to a pipeline for items that have no run.

**Recommended.** Before the issue is closed, a law in `SteeringContract` or the counters' own contract: for every
mix of run, runless and tied items, the overview's per-pipeline counts plus the runless count equal the total, and
no runless item contributes to a pipeline. Then close #11.

**Size** 0.5. **Depends on** the counters' port (M9 S2 / M10). **Decisions** none.

## 2. #117 Agent runtimes reach the agent MCP endpoint on loopback; every refusal is logged

**Problem.** The CLI runtimes (claude-code, codex, opencode) are given `$public-url/mcp/agent`. Behind a public
proxy, every call leaves the machine and comes back in. It was answered with an unexplained 403, and the server
logged no reason. The live workaround is a loopback URL set under the claude-code key, which every runtime reads.

**What next and the stack do.**

- The default is unchanged. `agents.providers.claude-code.mcp-url = ""` means "public-url + /mcp/agent"
  (`conf:1500-1501`; `am/agents/generation/AgentGeneration.scala:37`). The key is still named after one provider
  (`automation/config/.../GenerationConfig.scala:14,46`).
- Refusals are typed (`Access.Problem.RefusedNetwork`, `UndeclaredProxy`, `KeyRequired`, `WrongKey`, …;
  `srv/ServerAuthentication.scala:38,59,69`) and rendered (`srv/ServerAnswers.scala:778-806`). But no WARN line is
  written where they are produced, so the "a 403 always has a server-side reason" requirement is still open.
- The run token's refusals live in `am/agents/RunTokens.scala` and `AgentGateway.scala`. Those have no log line
  either.

**Options.**

- (a) Default to the loopback address of the bound port (`http://127.0.0.1:<server.port>/mcp/agent`). Keep one
  override, `agents.runtimes.mcp-url`, for a runtime on another host.
- (b) Keep the public URL and fix proxy trust instead.

Option (a) removes the round trip and the dependency on the proxy. Option (b) is still worth doing for a remote
runtime, but it is #42's ADR, not this issue.

**Recommended design.**

1. `AgentGeneration.Served(loopback, override)`. `loopback` is built by the entry point from the bound address
   (`127.0.0.1`, or `::1` when the server binds IPv6 only) and the port. `override` is a new setting,
   `agents.runtimes.mcp-url` (env `HISTMERSION_AGENTS_RUNTIMES_MCP_URL`). The old
   `agents.providers.claude-code.mcp-url` is read once as a fallback in the config reader. Per the "no compatibility
   engineering" rule, it is simply renamed, and the live user config is rewritten by the cut-over runbook (one line).
2. **One refusal log** in the access layer: `Access.Refusal(rule, path, peer, forwarded: Option[Address],
   credential: Credential.Kind)`, logged once at WARN by the HTTP boundary (`srv/ServerAuthentication`) and by the
   run-token gate. The credential's value never appears. `Credential.Kind` is `None | Key | Session | RunToken`.
3. Codex's tool-connection failure is written into the run's failure record (`RunFault`) with the URL host and the
   status, so `agent show` and the UI say it, not only the log.
4. The proxied-403 reproduction becomes an integration test, `ProxiedRunTokenSuite`. It sends a run-token request
   with `X-Forwarded-For` through a declared proxy. The request is either accepted, or refused with the logged rule.

**Tests.**

- `AgentGenerationSuite`: for each of the three runtimes, a configured public URL still produces the loopback URL in
  the generated config, and an override wins.
- One test per refusal rule that asserts the log line, using a scribe test writer.
- `ProxiedRunTokenSuite`.

**Size** 1.5–2. **Depends on** nothing; it can go first in lane A. **Decisions** none. (Whether a remote runtime
should ever be supported is #42's.)

## 3. #116 Switch AI providers on and off from the web UI; say clearly when none is on

**Problem.** After a deploy, all three CLI providers were off and almost nothing said so. Switching one back on
needed `config set` and a restart.

**What the stack does.**

- The settings path exists: `SettingsOperations.Save`, `Reload` and `RestartServer`
  (`modules/util/settings/wire/.../SettingsOperations.scala:25-34`). `config set` and `config reload` are generated
  from it.
- A plugin is switched with `histmersion.plugins.<id>.enabled` (`conf:1116`). M9 S4 delivers "targeted reload /
  in-flight retention" for AI providers, and S6's model chains read provider state.
- `ProviderControllers.doctor` reports per-role chains and marks a provider "switched off"
  (`as/models/ProviderControllers.scala:33,148-161,255`). This is the right source for "which provider and model
  will actually run, and why a fallback is not ready".
- What is missing:
  - a typed "no usable provider" state;
  - a dedicated switch operation with a creator;
  - the banner and the health line;
  - the scheduler's own reason when it cannot act for lack of a provider. Today that shows as `Pass.Why.Starved`,
    which reads as a quota problem.

**Options.**

- (a) Reuse the generic settings editor (a toggle on the `plugins.<id>.enabled` field). It is cheap, but gives no
  per-role view.
- (b) Add a dedicated `ProviderOperations.Switch(provider, on)` that writes the same setting through
  `SettingsOperations.Save`'s service and reloads, plus `ProviderOperations.Standing` for the overview.

**Recommended: (b).** It is a thin layer over (a)'s write path, so there is one write path and the creator is
recorded once. It also gives the three surfaces the same answer.

**Design.**

- Model: `ProviderStanding` in `am/models`, holding `providers: Vector[(Provider.Id, Provider.State)]` and
  `roles: Vector[(AgentRole, Option[ModelRef], Vector[Fallback.NotReady])]`.
  - `Provider.State` is `On | Off | Unusable(reason)`.
  - `NotReady` is `Off | BinaryMissing | NotSignedIn | Unset(setting) | BelowFloor(pool)`.
  - `ProviderStanding.none: Boolean` is true when no role in use has a runnable model.
  - It is computed by the same `Chain`/`RunSelection.usable` code the admission uses
    (`am/agents/RunSelection.scala:19-31`). There is no second copy of the rules.
- Operations:
  - `ProviderOperations.Standing` (`agent providers`, research.read);
  - `ProviderOperations.Switch` (`agent providers switch <id> on|off`, settings.write, confirmation when it turns off
    the last usable provider). It saves `plugins.<id>.enabled` with creator `via = surface` (ADR 0029), runs the
    targeted reload, and answers the new standing.
- `Health`/`About` gain a line, "AI: none usable (all providers off)".
- `Pass.Why` gains `NoProvider`, distinct from `Starved` (plan floor), so #128's reasons and the floor show it apart.
- Web (M10's settings window): a "Providers" panel with one switch per provider, the per-role table, and a page-wide
  banner bound to `ProviderStanding.none`. The banner is shown on the agents, runs and goals windows.
- Autopilot: when `none`, the autopilot info says "cannot act: no AI provider is usable". The supervisor writes one
  `starved` event per change, not per tick.

**Tests.**

- A `ProviderStandingContract` on both twins: switch off → `none`, switch on → usable without a restart, a retained
  in-flight call settles.
- A law: `none` holds iff `RunSelection.usable` refuses for every role in use.
- A browser test switches a provider off and on. With every provider off, the banner shows and health reports it.
  Switching one on clears it.

**Size** 3–4. **Depends on** M9 S4/S6 (provider lifetime, chains) and the M10 settings window. **Decisions**
#78's open question, whether new providers are off by default on a new install. Recommended: **off for every
provider that needs a key or a sign-in, and the first-run wizard asks**. The banner then explains the state instead
of hiding it.

## 4. #124 Goal status history, progress, rate and an estimated finish

**Problem.** A goal's status changes leave no history, so there is no rate and no estimate. 51 goals said only
"updated October".

**What the stack does.**

- Status changes go through `GoalRecordService.patch` (`am/goals/GoalRecordService.scala:19,136-157`). The autopilot's
  advance calls it with its own creator (`am/autopilot/AutopilotUpkeep.scala:55-58,200-216`). A person's
  `goals update --status` goes through the same service. So **there is one transition point**, and the history can
  be appended there.
- `AutopilotPolicy.AdvanceWhy` (`Reviewed | Compiled | Managed`, with article and sub-goal counts) is the reason of
  an automatic move (`am/autopilot/AutopilotPolicy.scala:62-87`). It is currently discarded after the patch.
- `ObjectiveProgress.Facts(sources, articles, unreviewed, compileOpen)` is the batched progress per goal
  (`am/workflows/ObjectiveProgress.scala:28`).
- `AutopilotPolicy.etaDays(open, doneLastWeek)` exists with a law (`AutopilotPolicy.scala:303-308`;
  `AutopilotPolicyLawSuite.scala:167`), but **nothing calls it**.
- `Goal.View` has no progress, rate or estimate (`aw/goals/Goal.scala:270-276`).
- The migration slot: the last migration is `V117__library_placed_finding_indexes.sql`, so **V118 is free** and is
  reserved for this (owner decision 2026-12-18).

**Options for the history.**

- (a) An immutable table `goal_status_history`, as the owner decided.
- (b) Derive it from `manager_events`. That covers only automatic moves, is free text, and is pruned by
  `keep-events-days`.

The decision is (a). The open choice is whether to backfill.

**Recommended design.**

*Schema, V118:*

```sql
CREATE TABLE goal_status_history (
  id          bigserial PRIMARY KEY,
  goal_uid    uuid NOT NULL REFERENCES goals(uid) ON DELETE CASCADE,
  from_status text,                       -- NULL for the creation row
  to_status   text NOT NULL,
  at          timestamptz NOT NULL,
  creator     jsonb NOT NULL,
  reason      jsonb,                      -- AdvanceWhy as a canonical document, NULL for a person
  reconstructed boolean NOT NULL DEFAULT false,
  CHECK (to_status IN ('planned','seeding','compiled','reviewed','done')),
  CHECK (from_status IS NULL OR from_status IN ('planned','seeding','compiled','reviewed','done'))
);
CREATE INDEX goal_status_history_goal_at ON goal_status_history (goal_uid, at, id);
```

The rows are keyed by `uid`, so a rename keeps the history. Delete cascades: a deleted goal's history goes with it,
as its links do.

*Backfill (recommended, in the same migration):*

- one creation row per goal (`from NULL`, `to` = the status the goal was created with if it is known, otherwise
  `planned`, `at = created_at`);
- one row per parseable autopilot event `goal <slug>: <a> → <b> (…)`. There are 418 live, matched to the goal through
  `goals.slug` or `goal_aliases`.

All backfilled rows are marked `reconstructed = true`. A goal whose current status is not the last backfilled `to`
gets a closing reconstructed row at `updated_at`, so every goal's history ends at its status (a law, below).

*Model:*

- `GoalHistory.Entry(from: Option[Goal.Status], to, at, creator, reason: Option[GoalHistory.Reason],
  reconstructed: Flag)`;
- `GoalService.Repository.appendStatus(uid, entry)(using WriteTx)`, called by
  `GoalRecordService.Implementation.put/patch` **in the same transaction** whenever the stored status differs from the
  new one;
- the `InMemory` twin appends to a `Vector` in `GoalService.State`;
- `AutopilotUpkeep.advanced` passes `advance.why` through a new `Patch.reason` field. A person's patch has none.

*Progress, rate, estimate, as a pure `GoalProgress` in `am/goals`:*

- input: `ObjectiveProgress.Facts` for the goal and its subtree, the history, the clock;
- `units`: done/total, where total = linked articles + needed sub-goals and done = reviewed articles + finished
  sub-goals (the same measure the board's KQ7 uses);
- `rate`: units finished in the last 7 days. This keeps master's seven-day projection, per the M9 §6.1 row;
- `Estimate` is `Days(n)` through `AutopilotPolicy.etaDays`, or `Cannot(Blocked(reason))`, where the reason comes
  from #128's goal reason, or `Cannot(NoRecentProgress)`, or `Done`.

*Surfaces:*

- `Goal.View` gains `history` (the last 20 entries, with a cursor operation `GoalOperations.History` for the rest) and
  `progress { done, total, rate7d, estimate }`;
- `ListGoals` gains `progress` per row;
- MCP and the CLI (`goals get`, `goals history <slug>`) render the same Markdown.

**Laws and tests.**

- `GoalHistoryContract` on both twins:
  - every status change appends exactly one row, with from = the previous to and the creator of the caller;
  - a patch without a status change appends none;
  - a rolled-back transaction appends none;
  - a rename keeps the rows;
  - a delete removes them.
- A law that every goal's last `to` equals its stored status (it holds after the backfill too: `V118BackfillSuite`
  on a restored `*_test` copy).
- `GoalProgressLaws` with an injected clock: zero progress gives `Cannot(NoRecentProgress)`; a tied time is ordered by
  id; the estimate is monotone in `open` and antitone in `rate`; it is `Done` iff status ∈ {reviewed, done} and no
  open unit.
- A rehearsal of V118 on a restored copy, with its time measured.

**Size** 3.5–4 (0.5 more than the roadmap for the backfill). **Depends on** V118's release (decision 1);
`ObjectiveProgress.facts` (S12, already on the stack); #128 for the "blocked on X" text. Without #128, the estimate
says "can't estimate: no recent progress". **Decisions:**

- **Q124.1** Backfill the history from the 418 autopilot events, marked reconstructed? Recommended: **yes**. Without
  it, every estimate is empty for the first week after the release.
- **Q124.2** Does a `.hmx` bundle carry the history? Recommended: **not in this lane**. Backups carry the table. A
  bundle's goal keeps its status, and the receiving side appends one `reconstructed` row "imported". Carrying it is a
  follow-up issue if wanted.

## 5. #148 "Needs your decision" splits *waiting for you* from *autopilot will handle*

**Problem.** Every open approval is counted as needing the owner. Live: 58 goal-plan approvals that only the
autopilot's unfinished-goals limit holds, 139 edges and 11 status changes that genuinely wait for a person. The two
groups look the same.

**What the stack does.** It has a kind-level split, not a per-item one.

- `DecisionPolicy.actor(kind)` is `Agents` iff the kind is automatic, authority is held for it and it is not held
  (`am/approvals/DecisionPolicy.scala:15-18`).
- `ApprovalControllers` puts `actor` ("autopilot"/"person") and `decideBy` on every wire row
  (`as/approvals/ApprovalControllers.scala:295-297`).
- But production builds the policy with `held = Set.empty, authority = Set.empty` (`srv/Composition.scala:1427-1433`).
  So on the stack every row says "person" until S13 adds the system principal (Q5).
- The autopilot's real per-item rules live in `CheckedDecisions.judged`:
  - the kind's gate (`AutoDecisions.verdict`: manual, no authority, draining, cap reached;
    `am/autopilot/AutoDecisions.scala:26-47`);
  - each kind's check, which gives `Ruling.Approve | Reject | Leave(Held)`. `Held` is one of `OverCap`, `CapReached`,
    `Gate`, `Unreadable` or `OpenSubGoals` (`am/autopilot/Ruling.scala:53-58`; `CheckedDecisions.scala:74-131`);
  - the goal-plan pre-filter: goal plans are dropped from the sweep entirely while the unfinished-goals limit holds
    (`CheckedDecisions.scala:39-42`). That filter is why the 58 sit still with no reason.
- `Approval.Digest(at, total, kinds)` counts everything (`aw/approvals/Approval.scala:114`).

**Options.**

- (a) Keep the kind-level `actor`, and add the per-item reason only in the web UI. Rejected: it would be a second
  copy of the rules.
- (b) Make the sweep's judgement a pure function that both the sweep and the views call. The sweep decides on
  `Decide` verdicts, and the views project every verdict to a disposition.

**Recommended: (b).**

**Design.**

- In `am/autopilot`, extract `CheckedDecisions.judged` into a pure `Judgement.of(record, records, rules, owner,
  drain, now, plans: GoalPlans, facts)`, returning `Ruling`. The sweep (`decided`) calls it inside its transaction, as
  today. The pre-filter becomes a `Ruling.Leave(Held.GoalPlansWait(unfinished, most))` case instead of a silent
  `filter`.
- A new pure `Disposition`:

  ```scala
  enum Disposition:
    case ForYou(why: Disposition.Owner)            // kind manual, no authority, OverCap, OpenSubGoals,
                                                   // TooDeep-like refusals a person must lift, Unreadable
    case Autopilot(when: Disposition.When)         // Approve/Reject now (next sweep), or CapReached with a
                                                   // projected day (#72)
    case Held(why: Disposition.Blocked, unblock: Stalls.Unblock)  // draining, GoalPlansWait, goal not active
  ```

  `Disposition.of(ruling, policy)` is total over `Ruling × DecisionPolicy.actor`.
- `ApprovalService.Record`'s projection gains `disposition` (wire `Approval.disposition { bucket, reason, when?,
  unblock? }`). `ListApprovals` gains a filter `bucket=for-you|autopilot|held`. `Digest` gains `forYou`, `autopilot`
  and `held` counts, and the digest's Markdown leads with "waiting for you". The `actor` field stays as the kind-level
  fact.
- The goal page (`Goal.View`) gains `pending: Vector[(Approval.Id, Disposition)]` for the approvals whose subject
  resolves to the goal (`AutopilotGoals.goalOf`, `am/autopilot/AutopilotGoals.scala:63-73`).
- Web (M10's approvals window and the decisions pill):
  - the pill and "Needs your decision" count `ForYou` only;
  - a collapsed "Autopilot queue" section lists `Autopilot` and `Held` items with their line;
  - deciding early stays possible;
  - there is still no bulk accept (the existing rule).
- Cost: the views judge all open approvals in one batch, using the snapshot the sweep already reads. That is one
  `approvals.snapshot` and one goal snapshot, about 200 open rows live, so it is cheap.

**Laws and tests.**

- `DispositionLaws`:
  - every open approval has exactly one bucket (exhaustive and disjoint);
  - an item is `Autopilot(now)` iff `Judgement.of` would decide it;
  - changing a setting (mode, cap, authority, drain) moves the item between buckets and decides nothing;
  - `Held.GoalPlansWait` appears iff `AutopilotPolicy.goalPlans == Wait`.
- A contract on both twins: list, digest and goal view agree on the counts.
- A browser test: the pill counts only `ForYou`.

**Size** 4. The policy is already one copy, so this is the extraction, the projection and three surfaces. **Depends
on** S13's system principal and authority (until then every item is `ForYou(NoAuthority)`, which is correct);
#125 (until the deadlock is fixed, 58 items sit in `Held.GoalPlansWait`, which is at least now visible). **Decisions**
none (the issue's body is decided).

## 6. #72 A held auto approval shows its decide-by date

**Problem.** An approval the autopilot would decide but has held (cap reached, plan too large) shows no date.

**What the stack does.**

- `DecisionPolicy.deadline` = `created + agents.approvals.auto-wait` for automatic kinds
  (`am/approvals/DecisionPolicy.scala:20-24`). `auto-wait = 0` gives no deadline (`conf:1817`).
- The wire field `decideBy` exists (`as/approvals/ApprovalControllers.scala:297`).
- That deadline is a configured delay, **not the date the scheduler will act on**. A cap-held item is decided when the
  daily cap resets and its turn in the sweep's order (`CheckedDecisions.ordered`) comes.

**Options.**

- (a) A stored column `approvals.auto_wait` written by the sweep. That needs a migration, and the stored date goes
  stale whenever the cap, the order or the backlog changes.
- (b) Compute it on read from the same policy: simulate the sweep day by day.

**Recommended: (b), computed.** Nothing is stored, so it cannot drift.

**Design.**

- A pure `DecideBy.project(held: Vector[Record] in sweep order, rules, decidedToday, now): Map[Approval.Id,
  DecideBy]` in `am/autopilot`. It walks the kind's queue:
  - today's remaining room is `cap(backlog) − decidedToday`;
  - then one UTC day at a time it takes `cap(backlog')` items, where `backlog'` shrinks as items are taken (the cap
    scales with the backlog: `AutoDecision.scaledCap`, `am/autopilot/AutoDecisions.scala:15-24`);
  - it is bounded by a horizon setting `agents.approvals.decide-by-horizon-days` (default 60). Past it, the answer
    is `Later`.
- `DecideBy` is `On(day: Instant)`, `Person` (OverCap, OpenSubGoals: no date, the person must act), or `Later`.
- It feeds `Disposition.Autopilot(When.On(day))` (#148). `decideBy` on the wire becomes this value. The configured
  `auto-wait` remains a lower bound: `max(created + autoWait, projected)`.
- Surfaces: the approvals list, the goal page ("plan waiting: autopilot, about 2027-01-04"), `agent approvals` and
  MCP.

**Tests.**

- `DecideByLaws`:
  - dates are non-decreasing along the sweep order;
  - at most `cap` items per day;
  - an item is projected for today iff the sweep run now would decide it.
- The required clock test: set the injected clock past an item's projected day, run the sweep with unchanged facts,
  and the item is decided. Both hold reasons are covered.
- Timezone: day boundaries are UTC (the sweep's `Moment.dayStart`), and the reload of settings recomputes.

**Size** 2. **Depends on** #148 (same extraction). **Decision Q72**: `auto_wait` stored or computed? Recommended:
**computed** (as the roadmap says). No migration slot is used.

## 7. #128 Every hold, drop and starve reason is shown on its goal

**Problem.** Starved, held and dropped outcomes are visible only in `manager_events` and the steps' JSON. Texts like
"94% … (less than 50%)" read backwards.

**What the stack does.**

- `Pass.Why` is a closed enum: `Budget | Starved | Draining | WaitsFor | ArticlesInProgress | UnfinishedGoals |
  PoolFull | ManagerFull | NoPlaceFree | Busy` (`am/scheduler/Pass.scala:74-84`).
- `Stalls.Code`/`Unblock` map each wait to an action (`am/scheduler/Stalls.scala:18-60`).
- `Stalls.report` lists goals idle ≥ N days with one code (`Stalls.scala:62-84`).
- `Manager.Item.Hold.Reason` and the kinds' `Verdict.Stop(outcome, task)` hold the rest
  (`am/managers/Manager.scala:640-650`, `am/workflows/ManagerKindDefinition.scala:113-118`).
- Missing:
  - a **per-goal latest reason** for every goal, not only stalled ones;
  - the **drop reasons** of `propose-articles`, which are plain strings built in `ArticlePlanning.checked`
    (`rm/workflows/ArticlePlanning.scala:124-153`);
  - the stopped review's reason on the goal;
  - the plan-floor starve as a goal fact (it is only a manager event).

**Recommended design.**

- A closed vocabulary `GoalReason` in `am/goals`, the one projection every surface uses:

  ```scala
  enum GoalReason:
    case Waiting(why: Pass.Why)                         // from the last pass (live or dry, marked)
    case Held(reason: Manager.Item.Hold.Reason)
    case Starved(role: AgentRole, until: Option[Instant]) // plan floor / provider off (NoProvider, #116)
    case Dropped(drops: Vector[Proposal.Dropped])       // typed, see below
    case Stopped(item: ManagerKindDefinition.Item, outcome: Manager.Item.Outcome)
    case Person(approvals: Count)                       // #148's ForYou on this goal
    case NoWork
  ```

- `Proposal.Dropped` (in `am/subjects` or research's answer schema) replaces the strings:
  `FewSources(slug, hits, least)`, `Overlap(slug, other, share, most)`, `SlugTaken(slug)`. `ArticlePlanning.checked`
  returns them. The step's stored output keeps them as JSON (one strict codec). The words are generated from the
  type, which fixes the "94% … (less than 50%)" text to "94% of its sources are already [[aegean]]'s (the limit is
  50%)".
- `GoalReasons.latest(goal)`: pure, over the last pass's waits for the goal's items, the items' holds and stops,
  the last settled propose run's drops, the plan standing per role (S6 `PlanStanding`), and #148's disposition. A
  **total order** picks the dominant reason (Person > Stopped > Held > Starved > Waiting > Dropped > NoWork). That is
  the same order the floor's §2.2 uses, so the floor and the goal agree.
- Surfaces:
  - `Goal.View.reason` and `ListGoals` rows' `reason`;
  - the overview's goal rows;
  - CLI `goals list` shows a "why" column; MCP renders the same.
- Data: the last pass is in memory (`SchedulerService.Passes.last`, `am/scheduler/SchedulerService.scala:197,216-224`).
  A goal's reason reads it, and falls back to a dry pass marked "dry" (see #129). Drops come from the latest
  `propose` step output per goal: one indexed read over `agent_steps` joined to `jobs.goal_slug`, bounded to the last
  run per goal.

**Tests.**

- `GoalReasonLaws`: the mapping is total; the dominant order is total; every `Pass.Why` case and every hold, stop
  and drop case yields a reason on its goal (the M9 §6.1 "exhaustive code → goal projection" check).
- Page data, overview, CLI and MCP agree for each case (a contract with one fixture per case).
- The wording snapshot for each `Dropped` case.

**Size** 3. **Depends on** S11/S12 (on the stack) and #148 for `Person`. **Decisions** none.

## 8. #129 Scheduler view and a user-guide page on scheduling

**Problem.** Nobody can see what runs next, when, and which limit holds each goal, or how old that answer is.

**What the stack does.**

- `SchedulerOperations` has `ShowScheduler`, `SetStrategy`, `WhyItem`, `ShowStalls`, `ShowFocus` and `SetFocus`
  (`aw/scheduler/SchedulerOperations.scala:27-59`).
- `SchedulerService.status` returns the last decision (`Mode.Live`) or a fresh dry one (`Mode.Dry`)
  (`SchedulerService.scala:45-47,216-224`). The S12 plan requires that a dry pass counts no hypothetical start (#130,
  which stays a cut-over gate).
- What is missing:
  - **the age of the last real pass**: `Snapshot.at` exists, but there is no "last real pass at T, N s ago" on the
    status, and after a restart the view silently becomes dry;
  - **the next cron firing per goal** (the watchers' and seeders' `cron`/`nextTick`);
  - a per-goal "which limit holds it" (that is #128's `GoalReason.Waiting`);
  - the user-guide page.

**Recommended design.**

- `SchedulerService.Status` gains `last: Option[(Manager.Time, Mode)]` and `age`. Every Markdown header reads either
  "last pass 12 s ago (live)" or "no pass since the restart: dry pass, nothing was started".
- A new `SchedulerOperations.Schedule` (CLI `agent schedule`, MCP, REST): per goal,
  - the next firing of each of its managers' crons (`Cron.next` over `manager.cron` and `nextTick`, in UTC),
  - its items due now and their position, or the `Pass.Why` they wait on,
  - its `GoalReason`.
  It is sorted by next firing, then goal. One batched read, the snapshot S12 already builds, plus the managers' cron
  fields. No per-goal query.
- The guide: `docs/user-guide/automation/scheduling.md`, from #121's §2.2. It covers what a tick does, crons, the
  order (type-balanced, anti-starvation), capacity and what holds a place, the limits (budget, plan floors, pools,
  manager caps, unfinished goals), the drain, and the settings that drive each one. Each example command is checked
  by the docs build against the registered operations (the M9 §6.1 #129 row's check).
- It shares its read with the floor's F2/F3 (§10), so the two are built in one lane.

**Tests.**

- `ScheduleContract` on both twins: with a fixed clock and fixture crons, `agent schedule` lists the same next firing
  as `Cron.next`, and every waiting item's reason equals the pass's `Pass.Why`.
- A dry status after a fresh service says `Dry` and occupied = 0 (shared with #130's test).
- Interactive budget ≤ 100 ms at the restored density, measured with a stalled search running (`NonBlockingTick`'s
  fixture).

**Size** 4 (it includes the guide page). **Depends on** S12 (and #130 at the cut-over), #128 for the per-goal reason.
**Decisions** none.

## 9. #125 The unfinished-goals limit deadlocks planning; stopped reviews never reopen

**Problem.** `max-unfinished-goals = 10` counts goals with an approved plan that are not reviewed. Live: 36. Many of
them cannot finish:

- 10 parents wait on unplanned children, and the limit itself keeps those children from being planned;
- goals whose review item stopped stay `compiled` for good (33 stopped review items live);
- planned leaves drop every proposal.

So the limit never opens. Its effect today: 58 goal-plan approvals have been held since 2026-11-27, and 64 goals have
no plan.

**What the stack does.** It is a faithful port, so the deadlock is still there.

- `AutopilotGoals.unfinished` counts `plan == Planned && !finished(status)`
  (`am/autopilot/AutopilotGoals.scala:55-61`; `AutopilotPolicy.unfinishedPlanned` at `AutopilotPolicy.scala:331-332`).
- `goalPlans(unfinished, most)` gives `Wait` when the count exceeds the limit (`AutopilotPolicy.scala:327-329`).
- It is applied twice:
  - the seed kind refuses to dispatch a plan-goal run (`rm/workflows/SeedManagerKind.scala:182-187`, `plansWait`);
  - the sweep refuses to decide goal plans (`CheckedDecisions.scala:39-42`).
- Stopped reviews: `ReviewManagerPolicy.stop` stops with a task "review manager stopped [[slug]]: …"
  (`rm/workflows/ReviewManagerPolicy.scala:171-185`). `reopenLimit` exists (l.52, 75) but covers reopening after a
  change, not after a stop.

**Options for the count.**

- (a) **Count only goals that can make progress.** A goal does not count when every unfinished descendant is
  unplanned, or when its only open work is a stopped review.
- (b) **Exempt the descendants of counted goals.** A child's plan is never held by the limit when its parent is
  already counted, because planning it is how the parent finishes.
- (c) Replace the limit with a per-root budget of open planning work.

Option (b) is the smallest change that provably breaks the cycle: the limit then holds only *new roots*, which is its
intent ("don't open new fronts while many are open"). Option (a) needs a reachability fact that can be wrong when the
facts are stale. Option (c) is a redesign.

**Recommended: (b), plus reporting for a goal stuck past N passes, plus reopening a stopped review once.**

**Design.**

- `AutopilotPolicy.goalPlans(goal, unfinished, most, ancestors)`: `Offered` when any ancestor of `goal` has an
  approved plan and is unfinished, otherwise the old rule. `AutopilotGoals` supplies `ancestors` from `parentOf`. Both
  call sites (seed dispatch, sweep) use the one function. That is what the M9 §6.1 row means by "planning children
  releases the right slot".
- **Stuck goals are reported, not counted.** `GoalProgress.stuck(goal, history, now)`: a goal whose reason has not
  changed and whose units have not moved for `agents.autopilot.stuck-after-days` (default 7) gets
  `GoalReason.Stuck(since)`. Days rather than passes, because a pass count depends on the tick length. It is shown on
  the goal and in `agent stalls`. It is **not** excluded from the count: excluding it would silently free
  slots and hide the problem. The owner sees it and acts.
- **A stopped review reopens once.** `ReviewManagerPolicy` gains `reopenAfterStop: Count` (default 1):
  - the review kind's `refill` re-adds a review item for an article whose last item stopped, when the article
    changed since the stop (a new version id) or after `review.reopen-after-stop-days` (default 14);
  - the item state's `reopened` mark (already in `Marks`, l.108) counts this, and the second stop is final and
    stays a person task;
  - the goal's `GoalReason.Stopped` says which article and why.

**Tests.**

- `GoalPlansLaws`: with a parent counted and N unplanned children at the limit, each child is `Offered`; a new root
  at the limit is `Wait`; the count is unchanged by planning a child until the child itself finishes.
- `SchedulerDbSuite` scenario: parent + 5 unplanned children at limit 1 → all children get planned over successive
  passes, and no new root is.
- Review: a stopped review reopens exactly once after a change, with no duplicate dispatch under a concurrent tick
  (one `itemFor` key), and stays stopped after the second stop.
- **Rehearsal on a restored `*_test` copy** with the scheduler's dry pass, before and after. Expected: the 45+
  children of counted parents are offered, the 58 held goal plans become decidable at the goal-plan cap (5/day; #72
  projects about 12 days), and no new root is offered while 36 > 10.

**Size** 3.5–4. **Depends on** S12/S13 (on the stack), #128 (`Stuck` and `Stopped` reasons). **Risk M**: it changes
what the autopilot does on live data. The roadmap's rule applies: rehearse on a restored copy first. **Decisions:**

- **Q125.1** Fix the deadlock by exempting the descendants of already-counted goals (b), or by counting only goals that
  can progress (a)? Recommended: **(b)**.
- **Q125.2** "Stuck past N" as days rather than passes, `stuck-after-days = 7`, reported and not excluded from the
  count? Recommended: **yes**.
- **Q125.3** A stopped review reopens once, after the article changes or after 14 days? Recommended: **yes**. A
  second stop stays the owner's task.

## 10. #149 Workflow floor

**Problem.** The owner wants a live picture of where work stalls and why.

**State.** It is fully designed in `rewrite/design/workflow-floor.md`:

- the nodes are kinds of work (about 30 at instance scope);
- one computed status per line, projected from `Pass.Why`, `Manager.Item.Hold`, `DecisionPolicy.actor`/#148,
  `PlanStanding` and `RunState`;
- `FloorOperations.Show(scope, since)` on REST, MCP and CLI (`agent floor`), read in four aggregate queries, about
  15 ms live;
- a canvas 2D with DOM proxies and a table equivalent;
- slices F1–F6, 17.5–20 lane-days. The design's §6 has D1–D8.

**What this research adds.**

- **The floor's reasons are #128's `GoalReason` and #148's `Disposition`.** If those two land first, F2's "total
  mapping" maps two closed enums instead of five raw vocabularies, and F2 shrinks by about half a day. So the order
  is #148 → #128 → F2, which matches the roadmap's lane plan (lane A weeks 2–4, lane C's F2 in week 2). F2 can start
  on the raw vocabularies and switch once #128 lands. Its `FloorReasonsLaw` holds either way.
- **#129 and F2/F3 share one read.** The last pass with its age (#129) is exactly F3's "the scheduler's last pass
  from memory". Build #129's `Status.last`/`age` first, in the same lane.
- **D1 ("scheduled" as a fourth status) is what #148 needs on the floor.** Live, the 58 goal plans would be red
  without it, although they are `Held.GoalPlansWait` (after #125) or `Autopilot(when)`.
- **D6.** Whether F1, F4 and F5a rode along before the cut-over is visible in `m9-stack`. They did not: there is no
  `Contributions.flows`, no `WorkflowDefinition.stations`, and no `web.floor`. So plan on **17.5–20 lane-days**, not
  11.5–12.5, unless an M10 lane builds F4 before New Year.

**Recommended.** Follow the design's slices unchanged, with F2 after #148 and #128 in lane A. Its decisions are D1–D8
(recommendations in the design, repeated in §20).

**Size** 17.5–20 (see D6). **Depends on** S12, #148, #128, #129's read, M10 S1/S2/S3/S10, the Playwright harness.

## 11. #475 Goal board (kanban with nested goals)

**State.** It is designed in `rewrite/design/post-cutover.md` §4:

- five status columns, blocked shown as a badge;
- swimlanes per root, with a rollup on the parent;
- `MoveGoal`, or `PatchGoal` with a revision;
- `GoalOperations.Board`;
- slices K1–K4, 10–13 lane-days;
- KQ1–KQ7.

**What this research adds.**

- **The badge is #128's `GoalReason`, and the card's estimate is #124's `GoalProgress`.** K1 reads both. It should
  not start before #124 and #128, or it has to invent its own reason and estimate, which is the second copy the rules
  forbid.
- **Status history on a drag.** A person's move goes through `GoalRecordService.patch`, so #124's append covers it
  with no extra code (`via = web`, ADR 0029).
- **KQ3, the write.** On the stack, `PatchGoal` has no revision and cannot clear a parent (`aw/goals/Goal.scala`
  Patch; G85). Fixing `PatchGoal` (KQ3 (b)) is also what #124's rollback/retry law needs, because a stale concurrent
  status patch would append a history row for a move nobody saw. Recommended: **(b)**, done in #124's lane as a
  prerequisite, about 1 day extra there and 1 day less in K2.
- **A drag can start automation.** A drag to `seeding` triggers `ensure`, which creates managers. The confirmation
  names that, as the design says, read from the scheduler's dry pass (#129).

**Size** 10–13 (K2 drops to 1–2 if `PatchGoal` gets its revision in #124's lane). **Depends on** #124, #128,
S12's facts, and M10 S1/S8. **Decisions** KQ1–KQ7 (§20).

## 12. #121 Goals say why they are not finishing (the umbrella; "waiting for you" is what is left)

**Problem left after its children.** A goal whose automatic acquisition is exhausted is not marked as waiting for the
owner, and it does not list what to obtain. Live: 450 open acquire items, 423 of them carry `goal_slug` (160 goals),
and none is marked `actor = owner`. The sweeps pick nothing, so the list does not grow from them either (#127).

**What the stack does.**

- Goal links include `QueueItem` (`am/subjects/Goal.scala:53-57`), and `GoalService.queueLinks(slug)` reads them
  (`am/goals/GoalService.scala:21`).
- Queue items carry `actor` (V113, `agents`/`person`) and `goal_slug`.
- `acquire_attempts` (V112) records what was tried, per item.
- Plugin ids at rest (T4) will record which plugin answered.

So the data for "what was tried and why it failed" exists. What is missing is the judgement "exhausted" and its
projection onto the goal.

**Options for the owner inbox.**

- (a) A list on the goal page and the overview now, with #95's inbox later.
- (b) Wait for #95.

Recommended: **(a)** (roadmap §11 item 14).

**Recommended design.**

- **"Exhausted" is a pure rule in library-model**, `AcquisitionStanding.of(item, attempts, enabled: Set[Plugin.Id])`.
  An item is `Exhausted` when every enabled legal fetcher has an attempt with a terminal outcome since the item's last
  change, or when the re-check has run `acquire.exhausted-after-rechecks` times (default 3) with no copy found.
  Otherwise it is `Trying(next: Instant)`.
- Library contributes this to automation through `ObjectiveProgress.facts`: `Facts` gains `waitingForYou: Count` and
  a separate batched `ObjectiveProgress.needs(goal): Vector[Need]`. A `Need` is `{ item, what (title, DOI), tried:
  Vector[(plugin, outcome, at)], weight }`. Automation joins nothing across areas, as S12 requires.
- **`GoalReason.WaitingForYou(needs: Count)`** (#128's vocabulary) is dominant over everything except `Person`. The
  goal page lists the needs, most needed first. The weight is the number of the goal's articles and proposals that
  name the work, plus 1 for a dropped proposal's `FewSources` (#127).
- **Importing un-blocks.** When an ingest resolves an acquire item (its DOI or citekey), the item closes through the
  existing queue path. The goal's next reason read no longer has the need. Nothing else is stored.
- The overview's "Waiting for you" section lists goals with needs beside #148's approvals. That gives one count of
  what waits for the owner: approvals `ForYou` + goals `WaitingForYou`.
- `goals list --waiting-for-you`, and MCP the same.

**Tests.**

- `AcquisitionStandingLaws`: exhausted iff every enabled fetcher has tried (a total table); adding a fetcher makes it
  `Trying` again.
- `GoalNeedsContract` on both twins: a goal with an exhausted item shows it; ingesting the work clears it; the CLI,
  MCP and page data agree.
- The browser row from #121's "done when": a goal blocked on acquisition shows its source list.

**Size** 4–5. **Depends on** #128 (the reason vocabulary), #127 (drops create needs), T4's plugin-id recording (for
"tried by which plugin"; without it, the attempt's `source` text is shown). **Closing #121**: after this item and its
children (#124–#129, #131) land. **Decisions:**

- **Q121.1** The owner inbox is a list on the goal page and overview now, with #95 later? Recommended: **yes**.
- **Q121.2** "Exhausted" = every enabled legal fetcher tried, or 3 re-checks without a copy? Recommended: **yes**,
  with the 3 as a setting.

## 13. #127 Dropped proposals and empty sweeps become goal-linked work; sweeps rank relevance

**Problem.**

- Proposals are dropped for overlap or for too few sources, and nothing records what is needed. 2,476 propose runs
  in 30 days.
- Sweeps search newest-first over a recent window and return noise. 214,594 candidates sit in state `new`. The
  ranker picks nothing, so nothing reaches the acquire queue.

**What the stack does.**

- The query watches sort newest first: OpenAlex `publication_date:desc` (`li/acquisition/HttpCandidates.scala:141-157`),
  Crossref `sort=created desc` (l.86-101), Europe PMC `FIRST_PDATE desc` (l.102-116), arXiv `submittedDate
  descending` (l.117-129), all from a lookback date (`lm/acquisition/Sweeping.scala:94,182`).
- The sweep is discover · rank (the planner model) · seen · ingest · backlog · queue · close
  (`lm/workflows/AcquisitionSweep.scala:51-126`).
- The drops are strings (`rm/workflows/ArticlePlanning.scala:124-153`).
- The S11 plan already assigns "a dropped proposal or an empty sweep creates one idempotent goal-linked task with its
  reason" (s11-s13 plan §5).

**Options for relevance.**

- (a) Sort by relevance at the source: OpenAlex `relevance_score:desc`, Crossref's default relevance, Europe PMC
  without `sort`, arXiv `relevance`. Keep the lookback only for citation and author watches, where new means
  relevant.
- (b) Add a deterministic pre-rank by overlap with the goal's terms before the model ranks.
- (c) Both.

Recommended: **(c)**. Option (a) fixes what comes back. Option (b) makes "0 picked" impossible when the batch is pure
noise without spending a model call: below a floor, the batch is "nothing relevant" and the model is not asked.

**Recommended design.**

- `HttpCandidates`: query watches use each index's relevance order and a wider window, `acquire.query-lookback-years`
  (default 30). Citation and author watches keep the newest-first lookback.
- `lm/acquisition/Relevance` (pure): a score from the overlap of a candidate's title and abstract tokens with the
  goal's title, notes and queries, ignoring stop-words, plus the BM25-like weight of rare terms over the batch.
  `Relevance.floor` is a setting (`acquire.relevance-floor`). Candidates below it are recorded as `seen` with reason
  `irrelevant` and are never ranked. The ranker sees the top `acquire.rank-max` (default 15) by score.
- **Empty sweep → a reason, not a task.** An empty sweep writes `GoalReason.Dropped`-like `SweepEmpty(queries,
  found, relevant = 0)` on the goal (#128). After `acquire.empty-sweeps-before-pause` (default 3) consecutive empty
  sweeps, the watcher's cron backs off: weekly → monthly. That cuts the wasted sweeps; #121 counted about 580 by
  2026-11-27, and there are 902 in 30 days now. The next non-empty sweep restores weekly.
- **Drop → goal-linked work.** `Proposal.Dropped.FewSources` (typed, #128) creates one acquire item per goal and
  filter, idempotently keyed `(goal, filter hash)`. It says what to get ("works on Theseia: the filter finds 4 of 5
  sources") and links it to the goal (`Goal.Link.Kind.QueueItem`). This feeds #121's needs. `Overlap` creates no item.
  It adds a `GoalReason` suggestion, "merge into [[x]]", which the owner can accept by linking the article to the goal.
- Double discovery (#121 §2.3): on the stack the pre-check is a bounded job (#130, S12). The sweep's discover reads
  that job's stored candidates instead of searching again. Check that this holds on the stack; if not, fix it here.

**Tests.**

- `RelevanceLaws`: monotone in overlap; the score of a candidate repeating the goal's title ≥ any disjoint candidate.
- A fixture batch from the diagnosis (honey metabolomics vs a Mycenaean-cult goal) ranks below the floor.
- `SweepContract`: relevant over recent, and an empty sweep makes no model call.
- `ProposalDropContract` on both twins: a `FewSources` drop creates exactly one linked acquire item; a retry or
  rollback creates no duplicate; an `Overlap` drop creates none.

**Size** 5. **Depends on** #128 (typed drops), S9/S11 (on the stack), #130's pre-check job. **Risk M**: ranking
quality is judged on live data. Rehearse with the dry pass and compare picks on a restored copy for 10 goals.
**Decisions:**

- **Q127.1** Query watches search by relevance over 30 years instead of newest-first over the lookback? Recommended:
  **yes**.
- **Q127.2** Back off a watcher to monthly after 3 empty sweeps? Recommended: **yes**, as a setting.

## 14. #131 Auto-ingest linked off-topic papers to goals

**Problem.** Between 2026-10-20 and 10-29, the watchers' auto-ingest linked about 170 unrelated papers to goals.
Live: 593 goal→source links carry creator `unknown` (the pre-V115 rows), with a burst of 53–76 a day on 10-23..10-29.

**What the stack does.** On the stack, ingest happens only for the ranker's picks (`AcquisitionSweep.scala:94-100`).
So a link needs the model's pick, but no deterministic check guards it. The audit needs a heuristic, because the
suspect links have no creator.

**Recommended design.**

- **Refusal.** Before `ingester.ingest` links a pick to a goal, `Relevance.of(pick, goal) ≥ acquire.link-floor`
  (#127's score, a stricter floor than the ranking floor). Otherwise the pick is ingested without a goal link (it is
  still legal OA, and the corpus may want it) and recorded `linked = refused (irrelevant)` in the close step's output.
  Recommended: also do not ingest. See Q131.2.
- **Audit (read-only).** `LibraryOperations.SuspectLinks` (CLI `goals suspect-links`, REST; MCP not needed) lists
  goal→source links that score below the link floor, for links created between two dates (default all). Each row has
  its score, the goal's terms and the source's title. It deletes nothing. The owner reviews it, then unlinks with the
  existing `goals unlink` (one per row, or a `--from-report <file>` batch that re-checks each row is still present).
- No silent relinking: the report never writes.

**Tests.**

- A fixture (honey metabolomics → Mycenaean-cult goal) is refused at link time.
- A relevant candidate links once.
- The audit over a fixture with 3 bad and 3 good links lists exactly the bad ones.
- The live report run on a restored copy (the "done when" asks for the report) is attached to the PR as a count. The
  owner gets the list privately: it names sources, so the full list does not go into the public repo.

**Size** 2.5–3. **Depends on** #127's `Relevance`. **Decisions:**

- **Q131.1** The owner reviews the suspect list before anything is unlinked? Recommended: **yes** (roadmap).
- **Q131.2** Is an irrelevant pick refused only the link, or ingestion too? Recommended: **refuse both** for
  automatic ingest. Anything wanted can be ingested by hand.

## 15. #126 A done-definition per goal and a convergence check

**Problem.**

- Nothing ends a goal. `done` is set only by a person, and 0 goals are done.
- `reviewed` goals keep proposing, because `nextArticle` proposes again every 24 h
  (`am/autopilot/AutopilotPolicy.scala:262-274`).
- Leaves that cannot get an article never leave `seeding`.

**What the stack does.**

- `advance` stops at `reviewed` (`AutopilotPolicy.scala:71-87`).
- `GoalPlanning` (plan-goal v1) answers sub-goals, queries and works (`OpenWork.Plan`, `am/subjects/OpenWork.scala:29-36`),
  and the plan is approved through the goal-plan approval.
- There is no done-definition and no divergence measure. #124's history and progress (above) are prerequisites.

**Options for the definition.**

- (a) **Structured and countable**: `DoneDefinition(articles: Count, subGoalsFinished: Boolean,
  coverage: Option[Coverage])`, where `Coverage` = the share of the goal's linked sources cited by its articles,
  checked by code.
- (b) Free text the model judges. Rejected: it is not checkable, and "no fabricated completion" (M9 §6.1) needs code.
- (c) (a), plus an optional model-written `scope` sentence for people, which is never used by the check.

**Recommended: (c).**

**Design.**

- `PlanGoal`'s answer schema gains `done: { articles, coverage?, scope }`, and the goal-plan approval shows it. Once
  approved, it is stored on the goal: the `goals` table gains `done_definition jsonb`. That is a migration
  **V12x** (one slot after V118 and plugin-ids'). For goals planned earlier, the definition is absent and a person
  sets one with `goals update --done-articles N`.
- **Met → done.** `AutopilotPolicy.advance` gains a branch: reviewed ∧ the definition is met → `Done`, with
  `AdvanceWhy.Met(definition, facts)`. It is recorded in the history (#124). This is a new automatic move to `done`.
  Today `done` "belongs to a person", so this needs the owner's yes (Q126.1).
- **Divergence** (pure `Convergence.of(history, progress, window)`), flagged when one of these holds over
  `goals.convergence-window-days` (default 14):
  - created (new sub-goals + proposed articles) > finished × `goals.divergence-ratio` (default 2);
  - the article count exceeds the definition by 50%;
  - spend passes `goals.divergence-usd` with no finished unit.
  A flagged goal gets `GoalReason.Diverging(signal)`. The seed kind stops spawning for it (`propose` and child
  `plan-goal` are not dispatched: a new `Pass.Why.Diverging`). An approval of kind `goal-scope` opens, with the
  options narrow (a new filter), split (sub-goals) or accept (mark done). That is a person-only kind, so it is
  `ForYou` in #148.
- Resumed runs, stale facts and a failed approval (the M9 §6.1 row): the check reads the same snapshot as the pass.
  A run already started is not cancelled; its outputs are held behind the open `goal-scope` approval.

**Tests.**

- `DoneDefinitionLaws`: met is monotone in finished units; a goal with no definition never auto-closes; `Done` is
  never reached without the definition met (no fabricated completion).
- `ConvergenceLaws` over generated histories: no flag below the ratio; a flag at it; the flag clears after narrowing.
- A scheduler scenario: a diverging goal's propose item waits with `Diverging`, and a resumed run does not spawn.
- The plan approval persists the definition atomically with the goal plan's effect (Q7's atomic decision).

**Size** 5–6. **Depends on** #124 (history, progress), #128, #148, and a migration slot after V118. **Risk H**: a new
planning concept, and it changes the planner's prompt (`PromptTrimSuite` budgets apply). **Decisions:**

- **Q126.1** May the autopilot move a goal to `done` when its approved definition is met? Recommended: **yes**,
  recorded in the history and reversible by a person.
- **Q126.2** The definition's fields: article count, optional coverage share, and a scope sentence for people?
  Recommended: **yes**.
- **Q126.3** Divergence: created > 2× finished over 14 days, or articles > 150% of the definition, pauses spawning
  and opens a `goal-scope` approval? Recommended: **yes**, all as settings.
- **Q126.4** Goals planned before this change have no definition and never auto-close until a person sets one?
  Recommended: **yes**. There is no backfill by model.

## 16. #95 Notifications: one feed, an inbox, CLI and MCP

**Problem.** There is no single place for "something happened that you care about".

**What exists.**

- The structured log (V111: `log_events`, `log_writes`, `log_counts`) holds runs, jobs and writes.
- The approvals, `manager_events` and the activity list (M9 S2's gap) hold the rest.
- `read_marks` (per user, per target) exists for items, not for events.
- #148 decides what is worth interrupting for (`ForYou`).

**Options.**

- (a) A `notifications` table written by each producer. Rejected: the issue says "read from them, not duplicate
  them".
- (b) A **derived feed**: a pure `Notifications.of(events since cursor, subscriptions)` over the structured log and
  the approvals, plus one small table for read state and subscriptions.

**Recommended: (b).**

**Design.**

- `util.notifications` (mechanism, no research words) with `Notification.Kind` contributed by the areas:
  decision-waiting (automation, from #148 `ForYou` transitions), run finished or failed (automation), job done or
  failed (util.jobs), goal got sources or articles (research/library through `ObjectiveProgress`), acquisition
  fetched (library), retraction and status change (library), plugin or key problem (util.plugins), backup (server).
- Storage, one migration slot:
  - `notification_reads(user_id, kind, last_read_id bigint, updated_at)`. A cursor per user and kind, so "unread" is
    `id > last_read_id`. That is ready for accounts.
  - Subscriptions are settings: `notifications.<kind> = off|feed|urgent`, with defaults per kind.
  - The feed's ids are the log's ids. Nothing is copied.
- Operations: `NotificationOperations.List(unread?, since?, kind?)`, `MarkRead(kind?, upTo)` and `Counts`, on REST,
  MCP and CLI (`histmersion notifications …`).
- Web: an inbox in the top bar with the unread count, polled with a revision like the floor (D2). Browser
  notifications are opt-in per kind.

**Tests.**

- Each kind produces one notification in a contract.
- `off` stops a kind on all three surfaces.
- CLI, MCP and inbox filters return the same rows.
- The unread count updates within 100 ms of a new event (browser).

**Size** 10–14 (the roadmap's figure stands). **Depends on** #148, the activity feed's port (M9 S2/M10 S9), and #121
(waiting-for-you as a kind). **Decisions:**

- **Q95.1** Which event kinds are on by default? Recommended:
  - urgent: decisions waiting, plugin or key problems, failed backups;
  - feed: runs failed, acquisitions fetched, goal progress;
  - off: runs finished, jobs done.
- **Q95.2** Browser notifications: off by default, opt-in per kind? Recommended: **yes**.

## 17. #48 Review Orca; borrow cost per task advanced and comparing models on results

**First reading** (2026-12-23: README and the docs index at orca.virtuslab.com). Orca is a flow framework for coding
agents.

- Flows are Scala scripts (`flow`, `stage`, `codingAgent.session`).
- Each stage commits, and a rerun resumes from the last commit.
- It has review-and-fix loops with reviewer **rosters** and per-round reviewer selection, planning with a chat-based
  plan review, roadmaps and triage, gates and checks (format/lint), a "cheap tier" per agent, tool sets per agent and
  auto-approval, and seven agent backends.
- **Its documentation shows no cost, token or usage tracking, no budgets, and no model comparison or replay.** The
  owner's two examples (cost per task advanced, comparing models on results) do not come from Orca. Histmersion
  already has per-run spend, allowances, quotas and `agent compare` (`am/agents/OutputComparison.scala`).

**Recommended.** Keep the review small (1.5–2 days, no JVM), and produce the comparison table the issue asks for.
Then open issues for what is worth having, whether or not Orca has it:

1. **Cost per unit of progress.** USD, tokens and attempts per `GoalProgress` unit finished (#124), per stage and per
   week, read from `agent_steps.cost_usd` joined to runs' goals. It needs #124's units. About 3 days.
2. **Replay a step on N models.** Re-run a recorded step (prompt hash plus checkpointed inputs) on other models in
   dry mode (S7's dry gate), compared with the existing `OutputComparison`. About 4–5 days.
3. **Cost per finished task by model** as input to the model picker. It follows from 1 and 2.
4. From Orca: **reviewer rosters chosen per round** (review-article already has panels; check whether rotating
   reviewers per round lowers repeated MAJORs, the cause of the 33 stopped reviews), and **a cheap tier per role**
   (S6's chains already express this).

**Size** 1.5–2 (review) + about 7–9 for items 1–2 if accepted. **Depends on** #124 for item 1. **Decisions:**

- **Q48.1** Which findings become issues? Recommended: **items 1 and 2**; item 4 only as a measured experiment on
  review rounds.

## 18. Overlaps and what this research changes in the roadmap

- **#11 is done on the stack.** Its 2 lane-days fall to 0.5 (the counters' audit), and it can close at the cut-over
  if the overview counters pass the law.
- **#72 shrinks to 2 and needs no migration** if it is computed (Q72).
- **#124 grows by 0.5** for the backfill, and takes the `PatchGoal` revision fix (G85) from the board's K2.
- **The floor is 17.5–20, not 11.5–12.5.** F1, F4 and F5a did not ride along on the stack (D6). Lane C slides about
  1.5 weeks, as the roadmap's §12 footnote foresees.
- **New shared vocabularies**: `GoalReason` (#128) and `Disposition` (#148). The floor, the board, #121, #126 and #95
  read them. Build them first in lane A. That is the roadmap's order already, so this only names the two types.
- **Migration slots** after V118: plugin ids' `acquire_attempts.source_plugin` (T4), #164's data migration (T4),
  #126's `goals.done_definition`, and #95's `notification_reads`. Lane A owns the order.
- **Plan files to align**, beyond the roadmap's two corrections:
  - `rewrite/m9/plan.md` §6.1 still lists these issues as cut-over gates; `s11-s13-plan.md` §9.4 records the move;
  - `migration.md` line 188 ("after the rollback window") contradicts `m12/plan.md` §0's fix-forward.
  All three are bookkeeping for the cut-over day.

## 19. Combined implementation order

Lane A holds the goal and automation items and the migration order. Lane C holds the floor and the board. Lane D (no
JVM) holds #48. The days are lane-days and include tests and docs.

| step | issue | lane | days | why here |
|---:|---|---|---:|---|
| 1 | #117 loopback and refusal logging | A | 1.5–2 | independent; removes a live workaround |
| 2 | #116 provider switches, `NoProvider` | A | 3–4 | independent; adds `Pass.Why.NoProvider` before #128 maps reasons |
| 3 | #11 counters audit, close | A | 0.5 | nearly done |
| 4 | #124 history (V118) + progress + `PatchGoal` revision | A | 4–5 | first migration; the units every later item reads |
| 5 | #148 `Judgement` + `Disposition` | A | 4 | the shared bucket; #72, #128, the floor and #95 read it |
| 6 | #72 decide-by (computed) | A | 2 | same extraction |
| 7 | #128 `GoalReason` + typed drops | A | 3 | the shared reason; #129, #121, #127, the floor and the board read it |
| 8 | #129 status age + `agent schedule` + guide | C | 4 | shares F2/F3's read |
| 9 | #125 deadlock + stuck + reopen (rehearsed) | A | 3.5–4 | needs #128's reasons; unblocks 58 goal plans and 64 unplanned goals |
| 10 | #149 floor F1–F6 | C | 17.5–20 | after #148 and #128 (F2), with #129's read (F3) |
| 11 | #127 relevance + drops → needs + backoff | A | 5 | needs typed drops (#128) |
| 12 | #121 "waiting for you" + needs | A | 4–5 | needs #127's needs and T4's plugin ids |
| 13 | #131 link refusal + suspect report | A | 2.5–3 | needs #127's `Relevance` |
| 14 | #475 board K1–K4 | C | 9–12 | needs #124's progress and #128's reason |
| 15 | #126 done-definition + convergence (V12x) | A | 5–6 | needs #124, #128, #148; highest risk, last |
| 16 | #95 notifications (V12x) | C | 10–14 | needs #148, #121 |
| — | #48 Orca review | D | 1.5–2 | any time; its item 1 waits for #124 |

**Total for T2**: about 85–100 lane-days, plus the #48 follow-ups (7–9 if accepted). That is below the roadmap's
115–140, mainly because #11 is done, #72 needs no stored column, and the shared vocabularies remove duplicated work in
the floor and the board. The floor's D6 correction adds about 6–8 days back.

**Rehearsals** (on a restored `*_test` copy, with the scheduler's dry pass before and after): #125, #127, #131 and
#126 each change what the autopilot does live, and each lands only after its rehearsal's counts are recorded in its PR.

## 20. Owner decisions, in one list

Each decision has a recommended answer.

**Before lane A's week 2:**

1. **V118's release** (roadmap decision 1). Ship `goal_status_history` in the first release after the cut-over?
   **Yes.**
2. **Q124.1** Backfill the history from the 418 autopilot advance events, marked `reconstructed`? **Yes.**
3. **Q124.2** Bundles carry no status history in this lane, and an import appends one reconstructed row? **Yes.**
4. **#78/#116** New installs start with key- or sign-in-dependent providers off, and the first-run wizard asks?
   **Yes.**
5. **Q72** The decide-by date is computed from the sweep's policy, not stored? **Computed.**

**During weeks 2–4:**

6. **Q125.1** Fix the deadlock by exempting descendants of already-counted goals from the unfinished-goals limit?
   **Yes, option (b).**
7. **Q125.2** Report "stuck" after 7 days without movement, without excluding it from the count? **Yes.**
8. **Q125.3** Reopen a stopped review once, after the article changes or after 14 days? **Yes.**
9. **Q121.1** The owner inbox is a list on the goal page and overview now, with #95 later? **Yes.**
10. **Q121.2** "Exhausted" = every enabled legal fetcher tried, or 3 re-checks without a copy? **Yes.**
11. **Q127.1** Query watches search by relevance over 30 years, not newest-first? **Yes.**
12. **Q127.2** A watcher backs off to monthly after 3 empty sweeps? **Yes.**
13. **Q131.1** The owner reviews the suspect-link list before anything is unlinked? **Yes.**
14. **Q131.2** An irrelevant automatic pick is neither linked nor ingested? **Yes.**
15. **Floor D1–D8**: D1 add "scheduled": **yes**. D2 poll with a revision: **yes**. D3 canvas with DOM proxies and a
    new ADR: **yes**. D4 own layout: **yes**. D5 declared topology with laws: **yes**. D6 plan the full 17.5–20 days,
    since nothing rode along: **yes**. D7 goal scope includes sub-goals: **yes**. D8 no index on
    `manager_events(at)`: **yes**.
16. **Board KQ1–KQ7**: five status columns with blocked as a badge; swimlanes per root; **fix `PatchGoal` with a
    revision (KQ3 (b)) in #124's lane**; free moves with two confirmations; focus order; REST and CLI only; S12's
    facts as the measure.

**Before weeks 7–12:**

17. **Q126.1** The autopilot may move a goal to `done` when its approved definition is met? **Yes.**
18. **Q126.2** The definition is an article count, an optional coverage share and a scope sentence? **Yes.**
19. **Q126.3** Divergence (created > 2× finished over 14 days, or articles > 150% of the definition) pauses spawning
    and opens a person-only `goal-scope` approval? **Yes, as settings.**
20. **Q126.4** Goals planned earlier have no definition until a person sets one? **Yes.**
21. **Q95.1** Default subscriptions: urgent for decisions, plugin or key problems and failed backups; feed for failed
    runs, fetched acquisitions and goal progress; off for finished runs and jobs. **Yes.**
22. **Q95.2** Browser notifications off by default, opt-in per kind? **Yes.**
23. **Q48.1** Open issues for cost per progress unit and step replay on N models; rotating reviewers only as an
    experiment. **Yes.**
