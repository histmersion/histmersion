# M9 acceptance skeleton (started 2026-12-16)

The M9 row of [the roadmap](../roadmap.md), split by [plan.md](plan.md). This is an evidence ledger,
not implementation acceptance. Audit base: `next-base`,
`8c4f81d0d57d80ee03bf18023927af1fb8a79073`. Master inspected at
`411ba5c21f77bb722d9e4423279904fb4d9ef256`.

Next has goal/queue/subject services and M8 exchange contributions and planning. Those foundations do not
prove the automation engine. No M9 capture, scenario execution, proof, provider call or restored-copy latency
measurement was performed by this planning change. Every M9 oracle section below is `notYet`.
Hashes and labels were read from git objects. No original answer, snapshot or contract was re-recorded;
no code, enforcement, stored schema or owner decision changed.

“Met” requires the named evidence on the landed head; record local revision and limits separately from CI.
Required CI means the checks required on `next`, not a successful documentation commit.

## 1. Slice state

| slice | scope | state | evidence required before met |
|---|---|---|---|
| **S0** | Capture and executable ledger | **Audit 2026-12-26 (§19): closed by the owner's functional-parity bar, not met as written** — the frozen answers are scaffolding removed at cut-over and a fresh capture is not required (#626); the §2.1 rows are not credited one by one. Before: notYet; current-master reference selected | [Capture report](capture.md): owner-authorized replacement of all 191 original blocks and three additional tests; complete causal capture gates remain explicit |
| **S1** | Attribution | **Audit 2026-12-26 (§19): met on `next` but for the restored-copy M7 S8 CLI note-import rerun (S15/M12).** Before: partly met (§8, §8.1): request context, every owner's writes take the request's creator, stored creators without nulls, CLI/web, M5 replays whole | Q1; whole M5/M7 creator/Markdown/SQL comparisons and request/stored creator laws; the remaining owners and the restored M7 S8 rerun listed in §8 |
| **S2** | Goals, worklists, scratch and activity | **Audit 2026-12-26 (§19): met for goals, links, referrers, worklists, scratch state and the log (§9–9.5); remaining: the run list / activity context (no `GET /api/jobs` on `next`) and the counters' agents facts; restored-density latency is S15's; #124 deferred by the owner (2026-12-23).** Before: notYet | Populated twins; public CRUD/referrers/log/counters and M8 preservation; latency |
| **S3** | Registry, generator and tool grants | **Audit 2026-12-26 (§19): met, landed with the M9 stack; native CI-proved.** Before: met on `m9-s3e` for S3's share (§10), pending landing and required CI; the token issue (S7), the workflows' roles (S9–S11) and the answer schemas (S4) are their slices' | Workflow/agent/tool/tree equality; compiler canaries and token/grant/refusal contracts |
| **S4** | HTTP AI plugins and host | **Audit 2026-12-26 (§19): met, landed; the runs call the clients (S7, S9–S11 built); no adapter reports `ModelClient.Charged` yet (failed calls settle their bound).** Before: met on `m9-s4c` for S4's share (§11, §11.1, §11.2), pending landing and required CI. Done: SPI generation 21, guarded host calls, the three HTTP plugins, the client port, the bounded loop and the guarded adapter. All 46 of 46 recorded requests are equal, and every outcome line but twelve worded failures (§6). Also done: the `hello-ai` third-party provider through the real factory, and the rollback, reload, credential and leak checks. Still with other slices: S6/S7 (chains and runs call the clients) and S9–S11 (answer schemas, `PluginAiRunSuite`) | Guarded generation calls, HTTP/testkit/third-party provider traces and native registration |
| **S5** | CLI runtime plugins | **Audit 2026-12-26 (§19): met, landed; the native step smoke is CI-proved (S7 §14.39).** Before: S5's own share met on `m9-s5d` (§12, §12.1, §12.2): the three real plugins, the commands grant, the streamed process, the step adapter with its JVM smoke, the host's Codex home lock and retention, and the one strict-schema transform in plugin-api. Left to later slices: `ProbeRetrySuite`'s two claude-code blocks (S6 probe, S7 retries), the native smoke of a step (no surface runs a step before S7) | Three real plugins; fake executable streams/homes/tools/limits/cancel; native smoke |
| **S6** | Models, allowances and plan pools | **Audit 2026-12-26 (§19): met, landed; the scheduler reads the pools and starved roles (`ModelStanding`, §18.5); #116 deferred by the owner (2026-12-23).** Before: S6's own share met on `m9-s6e` (§13–§13.4): the verified admission, the concurrent gate, windows, limits, allowances, prices and the chain's choice with their laws; the model settings twins and readers; the gate around one turn with its bound; the caps each call claims (plan models exempt), every client wrapped and the spends read back at start; plan pools, readings, floors, holds, the refusal, single-flight refresh on fake clocks, the pick; the pools read through the runtime plugins (SPI generation 22); the surface, `agent doctor` and `agent probe` on REST, MCP and CLI. Left to later slices: the quota guard `POST /api/agents/quota/claude` (S7, with the run-token route; coordinator's decision 2026-12-20), the whole-run blocks of `ModelChainRunSuite`, `PlanQuotaRunSuite` and `PlanRefreshRunSuite` (S9, §2.1), the oracle credit of `ProbeRetrySuite`'s two S6 blocks (ported as tests; the ledger credits run blocks only through the run replay), native items CI-proved | Q2; chain/price/window/floor/refresh contracts, atomic admission and cache-off proofs |
| **S7** | Runs, steps and leases | **Audit 2026-12-26 (§19): met, landed (one start path `Engine.admit`/`started`, lease keeper re-adoption, master's raw run rows read with `RunStarters`, §18.6–18.7); remaining: restored-density admission/progress measurements (S15).** Before: local implementation and direct contracts on `m9-s7`/`m9-s7b` (§14–§14.43); separation checking stays enabled, all 632 final regression cases and the fresh lifecycle proof pass. Durable production brackets, process-stop, supervision/generation/reload/restore, run surfaces, quota route, canonical retries and five causal engine projections are exercised. Acceptance still needs restored-density admission/progress measurements and native/required CI on this head; existing S9-owned whole-pipeline replay credit remains unchanged | Q3/Q5; lifecycle proof, durable replay/dry-run/restore/watchdog/concurrent lease contracts; S5's native smoke: a native server runs one scripted command-line step through the run operation (§12.2); the Codex home's retention pass moves off the step's thread into a supervised background job, so a step's answer is not delayed by the vacuum |
| **S8** | Approvals | **Audit 2026-12-26 (§19): met; unattended decisions are now live under `System(autopilot)` (§18.4 `AutoApprovals`, `CheckedDecisionsContract`); remaining: L1's bookkeeping in the decision's transaction, restored-density budgets (S15); #148, #72 deferred by the owner.** Before: partly met (§15.1): atomic service/twins, owner effects, shared REST/MCP/CLI controller, durable run recovery/cancellation and person-run automatic policy; unattended activation remains disabled | Q7; one claim/effect, blocking decision persistence, crash/race/rollback and lifecycle proof; whole-run parity and restored-density budgets remain unproved |
| **S9** | Library workflows and goal planning | **Audit 2026-12-26 (§19): met — four workflows with two-twin contracts and resume over master-shaped checkpoints (§16.55); remaining: a plan-goal run WAITING on a master-opened goal-plan approval (58 live) resumed and applied, the enrich and plan-goal contracts under the shipped roles (branch `m9-leftovers`).** Before: notYet; tested prerequisites in §16; stored derivation uses the existing area scope (§16.8) | Actual source/acquisition/goal writes, verified quotes, dry runs and plan effects |
| **S10** | Research workflows | **Audit 2026-12-26 (§19): met — infer-filter, review-article v6, compile-article v2, propose-articles v1, compare and the objective with two-twin contracts and master-shaped resumes (§17.2–17.8); remaining: a compile-article run WAITING on a master-opened article-publish approval (2 live) resumed; the spot-check's tool read, `rules: dropped —` lines and the repeated warning on resume (small).** Before: notYet; infer-filter v1, review-article v6 with compare, and the article objective built with two-twin contracts (§17–17.6); compile-article v2 and propose-articles v1 remain | All review/compile/filter/proposal cases, M5 fixer validation and owner rows; per the owner's 2026-12-22 bar, functional/law tests and two-twin contracts plus a resumed master-shaped review |
| **S11** | Managers, hints, holds, retries and cron | **Audit 2026-12-26 (§19): met — four kinds, supervisor through `Engine`, hints, holds, cron, schedule conversion each tick, `ManagerContinuationSuite` over master-shaped rows (§18); the owner's CHECK migration is V119 (§19.1); the in-memory twin refuses an unknown goal as Postgres's FK does (2026-12-27); #11, #127 deferred by the owner.** Before: notYet | Four contributed kinds; once-only dispatch/evaluation, holds/backoff/cron and proofs |
| **S12** | Scheduler and focus | **Audit 2026-12-26 (§19): met — `SchedulerService`, dry pass, why, stalls, focus, `NonBlockingTick` (#130, the one Q6 gate kept), spend, starved and pool blocks, legacy focus holds released once (§18.2, §18.5); `SchedulerSnapshots` reads only unsettled items plus a store-computed settled summary (2026-12-27); remaining: interactive ≤100 ms at restored density (S15); #121, #125, #128, #129 deferred by the owner.** Before: notYet | Non-blocking tick, pure dry pass, all capacity/ordering/why/focus/stall cases and budgets |
| **S13** | Autopilot, drain and housework | **Audit 2026-12-26 (§19), completed 2026-12-27: met — switch, modes, drain (runs frozen while draining), digest, checked decisions, housework, ensure/advance/next article/extend, the recheck under drain (§18.3–18.7); the ingest backlog (park, drain, repair-acquire, drained works' acquisition attempts) and per-goal pace/ETA (§18.8); seeding sourceless goals before their plan (§19.2); restored-density measurement left to S15; #131 deferred by the owner.** Before: notYet | Manual defaults, caps/digest/depth/ingest/recheck/restart, worker quiescence and proofs |
| **S14** | TACIT sidecar spike | **Audit 2026-12-26 (§19): met as a spike; adoption is D18's, after cut-over.** Before: local spike reported (§15); native round trip open, CI only; no adoption decision | [Measured report](s14-tacit-report.md): startup, peak/per-session memory, cancellation/timeout/cleanup, stable runtime failure and 18 capability refusals; production adapters and native proof remain open |
| **S15** | Complete equivalence | **Audit 2026-12-26 (§19): notYet — it is the cut-over rehearsal on a restored copy (M12): continuation suites with the drain set then lifted, budgets, master reading next-written rows.** Before: notYet | Every section; restored-copy read/write/file/master cross-read, native, proofs and required CI |

No M9 roadmap acceptance is established. Inherited obligations are in plan §5 and §5 below; their original
milestones retain ownership of their answer ledgers. S0 assigns each captured request and supporting artifact
to an executable section; a cross-slice section remains `notYet` until all prerequisites execute.

## 2. Oracle inventory and section ledger

Paths below are relative to master's `modules/server/src/test/resources/`. All 19 dedicated automation
answer files, `oracle/registries/engine.txt` and `contract/toolbox.json` are absent at the audit base.
The table now describes S0's freshly recorded, owner-selected current-master reference bytes, not a passing
production replay or master's older stored answers. The 191 original ownership labels below remain the
inventory baseline; §7 adds the three current-master tests. Run with `HISTMERSION_ORACLE_RUNS=1` and updates
disabled on guarded scratch test databases, comparing transcripts independently after the run. An absent
database or tool fails that capture. Future drift still requires an owner decision under plan Q4.

| reference | lines | SHA-256 | transcript blocks | state |
|---|---:|---|---:|---|
| `oracle/automation/agent-trees.txt` | 367 | `4db5ad1f9a8695a4202d98931276b5dea9c8a0536f22656fde27a765730520eb` | — | intended (§10) |
| `oracle/automation/runs/AcquireRecheckDbSuite.txt` | 392 | `79d1065580f7589c26edee40a5b415316f29ecd1c9663e7619b2cd4168468790` | 13 | notYet |
| `oracle/automation/runs/AgentEngineSuite.txt` | 1,467 | `5635b43a0ca5640a0bb9ea59824272f5552fbdc94139dc7ae1ac94b23aacee8a` | 31 | notYet |
| `oracle/automation/runs/AutoEnrichRunSuite.txt` | 106 | `6101510f00706a40be48f84fcd68e2f7d76bc839531d95c78f54179bf156c38b` | 5 | notYet |
| `oracle/automation/runs/GoalAgentsRunSuite.txt` | 656 | `a0b0a97fdb6efb5dc3c810742d924e5390e2aaa2c166ff2bc9a6b5cec54b1d13` | 10 | notYet |
| `oracle/automation/runs/IngestBacklogDbSuite.txt` | 873 | `327d08d36c67cd518db41aff766e37db9b1bd1cbece7f2c1517cf75bac6e41f2` | 5 | notYet |
| `oracle/automation/runs/ManagerAutopilotSuite.txt` | 1,139 | `3e68d1c9ccffeb95f45bc63be0ab47bd642255a039a600f35a3ef49797893e92` | 9 | notYet |
| `oracle/automation/runs/ManagerPhase2Suite.txt` | 543 | `9c62ed97d77e1a214083718de59918c938d87acd0c31a9140e9805bfabf157ba` | 7 | notYet |
| `oracle/automation/runs/ManagerPhase3Suite.txt` | 504 | `466a562fbdc432da6762e33acaa144746092a38f11463f319087d3072e1adc6f` | 9 | notYet |
| `oracle/automation/runs/ManagerRunSuite.txt` | 1,021 | `383b7632ec2406aae125500e856c61cde975f602806bfbdf83ab1139d4eaa7e6` | 15 | notYet |
| `oracle/automation/runs/ModelChainRunSuite.txt` | 2,063 | `5ee6a7ca8e422bc6670380c39a43df756c8d10aa94ff929b3c35f4126aa44ae2` | 9 | notYet |
| `oracle/automation/runs/PlanQuotaRunSuite.txt` | 694 | `8595adecbdc6bc4dade1d7319f7e3d8a4bcef5ed508facedbdf4e2c32df180fe` | 9 | notYet |
| `oracle/automation/runs/PlanRefreshRunSuite.txt` | 3,296 | `8aa22a014ef2ee650054ad338ba98ce2fea9739fa537faf6952e26af09cb9ceb` | 13 | notYet |
| `oracle/automation/runs/PluginAiRunSuite.txt` | 165 | `cee5e1fc3b0122dd0ad6ba2c466fff8f25628be8ec1c28556796a01e2dab83d1` | 4 | notYet |
| `oracle/automation/runs/ProbeRetrySuite.txt` | 15 | `e738943807926a4a1ee0705c3f84e7c11fd3426ff1d47d7212e88a6de8813324` | 4 | notYet |
| `oracle/automation/runs/ReviewArticleRunSuite.txt` | 4,649 | `60b402100f2fe6361c0f853e5a6ebfbab4d69a41bc574314f1d2ba707a3acbd0` | 31 | notYet |
| `oracle/automation/runs/SchedulerDbSuite.txt` | 7,176 | `5f4c55bc36b0df98cef0ca0113b8b300857bc43f2e2c9f07cee966c772512d08` | 12 | notYet |
| `oracle/automation/runs/SchedulerRunSuite.txt` | 441 | `ad5819187ffb7a6a8cacb3e0d11d27fe624f51cb48d40767326b1fc59300097f` | 8 | notYet |
| `oracle/automation/workflows.txt` | 43 | `77a3e768deb1ca92f93576e5b17361084b495d77dc982d841dc5efd074aca946` | — | notYet |
| `oracle/registries/engine.txt` | 27 | `8d4a8b9cc694ddf5158a9523bcc1de4b6212d845cc8b6a9dcb6776e7112b51cf` | — | notYet |
| `contract/toolbox.json` | 1,673 | `4f84dbdaa4bec3a3777390c86ea34e9a68bbd322c59e877c88466311821da65f` | — | notYet |

### 2.1 Transcript sections (191)

Each row below names the **exact** test name after `=== ` in its answer file. Markdown headings inside
notes, comparisons, autopilot views and scheduler reports are payload of that row, not separate tests.
The responsible slice is the last required implementation owner; it also needs earlier engine/provider/
owner-service slices in plan §2. S0 checks block uniqueness, order and digests, and S15 executes everything.
A future executable ledger retains exact labels plus request/artifact/dependency references and digest.
S4–S8 still carry their provider/model/run/approval contracts and exact projections. The complete engine,
model-chain, plan-quota, plan-refresh and plugin-AI transcript families are assigned to S9 because their
fixtures execute the library workflow; no earlier projection receives whole-block credit.

The master harness records normalized changed-row deltas and excludes tables. Acceptance additionally needs
causal replay from compact inputs, complete before/after owner rows (including deletions, creator and identity),
and raw file/byte/usage checks. These stronger checks do not replace the original block comparison.

#### `oracle/automation/runs/AcquireRecheckDbSuite.txt` (12)

| section | responsible slice | state |
|---|---|---|
| a pass: the item the corpus holds with its text closes, a metadata-only source is fetched into, the rest is tried and keeps why | S13 | notYet |
| due again after every-days, or at once under a new fetcher generation; one item by id, due or not | S13 | notYet |
| the caps: per pass, per day; a status line with what is due | S13 | notYet |
| under the autopilot's shared allowance: the watchers' backlog first, then at most share-percent of it | S13 | notYet |
| draining: the managers' pass does nothing and a pass by hand is refused, a dry run still lists | S13 | notYet |
| through the real chain: the legal fetchers only, even with acquire.allow-unauthorised = true; a copy found goes into the metadata-only source | S13 | notYet |
| --all: a job over every open item with a DOI, due or not, past every cap; each check recorded, the finds counted | S13 | notYet |
| a person's capped pass of more than one item is a job too; one item answers at once | S13 | notYet |
| one job at a time: a second request names the running one; the scheduled passes wait; the status line shows it | S13 | notYet |
| draining: the job stops after the item in flight, the drain waits for it, and a tick resumes it once lifted | S13 | notYet |
| after a restart: the interrupted job is resumed — by the tick, or by --all again — skipping what it checked | S13 | notYet |
| --all stays on the legal chain: a fetcher the config marks unauthorised is never asked | S13 | notYet |

#### `oracle/automation/runs/AgentEngineSuite.txt` (30)

| section | responsible slice | state |
|---|---|---|
| enrich-source: verified answers become one patch; quotes checked, places geocoded, steps checkpointed | S9 | notYet |
| #1424 enrich-source: findings whose places the gazetteer does not know are asked again, naming them | S9 | notYet |
| each step is offered only its allowlist: classify may look things up, the others get no tool at all | S9 | notYet |
| resume replays every finished step: no LLM step runs twice | S9 | notYet |
| prompt injection in the body: a write tool is not even offered, and a hostile status is only proposed | S9 | notYet |
| a run that reaches its budget is paused, not failed, and can resume with a higher one | S9 | notYet |
| refused up front: agents off, an unpriced model, an unknown pipeline, a missing source | S9 | notYet |
| cancel a queued run; a finished run cannot be resumed or cancelled | S9 | notYet |
| restart: a running agent run is paused as interrupted, and the OCR reconciliation leaves it alone | S9 | notYet |
| enrich-source P2: metadata compared upstream, refs and assess run, the acquisition item ticked off | S9 | notYet |
| enrich-source P2: a retraction found by assess outranks the model's status proposal | S9 | notYet |
| an acquisition item, fix or rounds on the wrong pipeline is refused before the run is queued | S9 | notYet |
| approvals: approving applies the change once, a second decision is a conflict, rejecting changes nothing | S9 | notYet |
| approvals configured auto are applied at once and recorded already approved | S9 | notYet |
| trace pruning: messages older than keep-messages-days go, recent ones and every step stay | S9 | notYet |
| a blocking approval decided between being opened and the run's move to waiting is not lost | S9 | notYet |
| stop() while a run is executing: the run is paused and the pool thread exits | S9 | notYet |
| enrich-source dry run: every read and model step runs, nothing is written, each write is recorded on its step | S9 | notYet |
| a dry run paused and resumed is still a dry run: a resume never turns it into one that writes | S9 | notYet |
| a role's own model (--model-for) is checked before the run is queued | S9 | notYet |
| the model that served a step is recorded beside the configured one (claude -p's modelUsage) | S9 | notYet |
| V072: each LLM step records its first call's input and its turns — claude -p's stream, an HTTP loop's first response | S9 | notYet |
| compare: two enrich-source runs side by side — models and prices per step, attempts, quote check, places, unique claims | S9 | notYet |
| #1450 agents.step.max-tokens reaches claude -p as CLAUDE_CODE_MAX_OUTPUT_TOKENS; a step's own cap wins | S9 | notYet |
| #1450 an answer over the output cap pauses the run at once — a configuration error, no retry spent | S9 | notYet |
| #941 an answer that does not decode records the decoder's path and message, and the retry is told them | S9 | notYet |
| #1461 cache reads count at agents.budgets.cache-read-weight: a cache-heavy run is not paused at its raw total | S9 | notYet |
| #1461 a review-article run gets its pipeline's run-tokens default; another pipeline the global one | S9 | notYet |
| restart: an interrupted run nobody watches resumes by itself; a person's run waits for them | S9 | notYet |
| watchdog: a run with no sign of life has its process tree killed and is paused stalled; the third stall fails it | S9 | notYet |

#### `oracle/automation/runs/AutoEnrichRunSuite.txt` (5)

| section | responsible slice | state |
|---|---|---|
| an ingest queues exactly one enrich-source run and says so; a second import of the same file queues none | S9 | notYet |
| managers on (phase 2): the ingest hands the source to the enrich manager — an item, no run — and says it is paused | S11 | notYet |
| switch off, or agents off: nothing queued and nothing said | S9 | notYet |
| an already-enriched source (it has findings) is converted again but not re-enriched | S9 | notYet |
| a chain with no model that can run is a note on the job — the ingest is done all the same | S9 | notYet |

#### `oracle/automation/runs/GoalAgentsRunSuite.txt` (10)

| section | responsible slice | state |
|---|---|---|
| plan-goal: the plan waits for a person, nothing is created; approving re-queues the run, which applies it | S9 | notYet |
| plan-goal: a rejected plan changes nothing; a cancelled waiting run rejects its approval | S9 | notYet |
| compile-article: claim table, evidence, draft, then the run WAITS; approval writes the new article and chains a review | S10 | notYet |
| compile-article (#958): a hand-written Not used section is sent back; the writer's reason is stored, the list generated | S10 | notYet |
| compile-article: extending appends under a heading with ifUpdatedAt; a write meanwhile drops it (412), never overwrites | S10 | notYet |
| compile-article: extending, approved in time, appends under the named heading | S10 | notYet |
| compile-article: with article-publish = auto the run does not wait (still never overwrites a slug) | S10 | notYet |
| refused up front: a new article without a filter or a title; compile options on another pipeline; an unknown goal | S10 | notYet |
| plan-goal dry run: no approval is opened and nothing is created; the plan it would apply is on its step | S9 | notYet |
| compile-article dry run: the draft is treated as approved, the article it would create is on its step; no review run | S10 | notYet |

#### `oracle/automation/runs/IngestBacklogDbSuite.txt` (5)

| section | responsible slice | state |
|---|---|---|
| a sweep finding 30 legal OA works with an allowance of 20: 20 ingested, 10 in the backlog, 0 on the acquisition list; the next day the backlog drains | S13 | notYet |
| one entry per DOI across watchers, linked to both goals; a work with no legal file goes to the acquisition list on its day | S13 | notYet |
| the shared cap (autopilot on) bounds the drain across watchers; a paused watcher's backlog waits | S13 | notYet |
| repair-acquire: a sweep's open-access acquisition items move into the backlog, one in the corpus is removed, a closed one and a person's stay | S13 | notYet |
| the backlog in the repair's and the switch's answers; an entry steered by its DOI like any item | S13 | notYet |

#### `oracle/automation/runs/ManagerAutopilotSuite.txt` (9)

| section | responsible slice | state |
|---|---|---|
| autopilot, checked approvals: a planned goal is planned, seeded, compiled and reviewed with no person | S13 | notYet |
| autopilot, approvals a person's (the defaults): managers and plans start, nothing is approved by itself | S13 | notYet |
| sub-goals get their managers; no sub-goals at the depth limit; off pauses what it runs, on resumes exactly that | S13 | notYet |
| a reviewed goal gets a watcher on the slow cron and no seeding manager | S13 | notYet |
| article-plan cap: the area's daily cap leaves a second plan for a person; a manager that says no is never decided | S13 | notYet |
| older approvals a person decides never crowd the code-decided ones out of a tick | S13 | notYet |
| shared ingest cap: every watcher's ingests today count; at the cap a sweep ingests nothing | S13 | notYet |
| extend: an article whose filter returns uncited, unreasoned sources gets an article-extend item, then rests | S13 | notYet |
| housekeeping: the safe lint repairs run on their cadence, recorded and logged; off, nothing runs | S13 | notYet |

#### `oracle/automation/runs/ManagerPhase2Suite.txt` (7)

| section | responsible slice | state |
|---|---|---|
| infer-filter: an unfiltered article's review waits for it; the filter is checked, approved, recorded; then the review runs | S11 | notYet |
| infer-filter with article-filter = auto records at once; a person's enqueue brings an infer-filter item too | S11 | notYet |
| seed: propose-articles → the article-plan approval (always a person) → compile items without a chained run → a review item and the goal link | S11 | notYet |
| seed: a rejected plan compiles nothing; Extend on a goal queues the next proposal | S11 | notYet |
| enrich: an ingest queues an item (manager created paused); enriched sources are skipped; Enrich on an article | S11 | notYet |
| stale: a converged article whose filter gained a source is selected again, at the lowest priority | S11 | notYet |
| extend: the article button queues an extension in the review manager; it compiles without a chained run | S11 | notYet |

#### `oracle/automation/runs/ManagerPhase3Suite.txt` (9)

| section | responsible slice | state |
|---|---|---|
| watch: created paused with its cron and one item per sweep; nothing starts before it is resumed | S11 | notYet |
| watch sweep with auto-ingest ON: legal OA picks ingested up to the daily cap (one with no legal copy queued instead), the open ones past it in the backlog, the closed queued; events record it | S13 | notYet |
| watch sweep with auto-ingest OFF (the default): every pick goes to the acquisition list, nothing is ingested | S13 | notYet |
| cron: a due watcher re-opens its settled sweeps once and moves on; a paused one fires nothing; an open one is left to finish | S11 | notYet |
| cron on other managers: checked when set; the review manager's refills whatever its low water; the enrich manager has none | S11 | notYet |
| a model's effect (MCP: propose) waits for a person: nothing changes until approved; approve applies it, reject leaves it | S11 | notYet |
| a proposed settings change applies on approval; a person's own hint cannot carry one; a bad one is refused up front | S11 | notYet |
| suggest: the server's planner model reads the hint; code sends an unknown target back; the proposal waits for approval | S11 | notYet |
| daily cap: once a manager's metered spend today reaches its dailyUsd it starts nothing (said once); raised, it goes on | S11 | notYet |

#### `oracle/automation/runs/ManagerRunSuite.txt` (15)

| section | responsible slice | state |
|---|---|---|
| selection, dispatch and the stop rules over runs: 3 runs to converge; max runs, no progress, churn | S11 | notYet |
| omission churn no longer stops an article whose open critique pairs go down (§6.8) | S11 | notYet |
| max runs per article and no progress stop with a task; a failed run backs off, the third stops | S11 | notYet |
| capacity: the global cap counts a person's runs; maxRuns; another writer on the article waits | S11 | notYet |
| pause stops new runs; pause with runs pauses them and resume brings them back; stop cancels | S11 | notYet |
| starved: a role with no usable model starts nothing and says so once; freed, it starts | S11 | notYet |
| holds: until a date, until a source exists; released by the tick | S11 | notYet |
| crash: a run committed but never submitted runs exactly once on restart, and is evaluated once | S11 | notYet |
| crash: a manager's run running at boot is paused interrupted and resumes by itself | S11 | notYet |
| restart: runs interrupted or paused at boot hold their places; maxRuns 2 never has more than 2 running (#1803) | S11 | notYet |
| lease: one holder; another takes over only after it expires; renewing keeps it | S11 | notYet |
| lease: a second server's agents wait for the lease; its holder's start runs them | S11 | notYet |
| hints: snapshotted into the run, they reach the fixer's and the skeptic's user message; a once-hint is retired | S11 | notYet |
| hint effects: prioritise by target, hold until a date, skip | S11 | notYet |
| the Review button: enqueue routes to the review manager (created paused), priority 10 | S11 | notYet |

#### `oracle/automation/runs/ModelChainRunSuite.txt` (9)

| section | responsible slice | state |
|---|---|---|
| the first model below its allowance is passed over: the chain's next one runs every step, the run says so once | S9 | notYet |
| every model below its allowance: the run PAUSES with the reset time, and resumes by itself once a window frees | S9 | notYet |
| a model that runs out DURING a step hands it to the chain's next model; the cut attempt is not a retry | S9 | notYet |
| a plan's own usage limit (claude -p) skips the model until its reset; the chain's next takes the step | S9 | notYet |
| a provider failure still pauses the run (provider) — only a plan's limit moves down the chain | S9 | notYet |
| chains and allowances saved over config survive a restart; reset goes back to config; bad input is refused | S9 | notYet |
| a saved chain decides which model a run uses; an unready chained model is shown, not refused | S9 | notYet |
| doctor: the free model listing (GET only), a model missing upstream, an unpriced model, claude-code's login without the account | S9 | notYet |
| /mcp/agent answers only to a live run token, with ITS agent's tools; the settings and the doctor are reachable over REST | S9 | notYet |

#### `oracle/automation/runs/PlanQuotaRunSuite.txt` (9)

| section | responsible slice | state |
|---|---|---|
| a plan below its floor PAUSES the run (plan-quota) until the reset — never falls through to the paid key | S9 | notYet |
| a held pool later in the chain: the run still resumes by itself at the other pool's reset | S9 | notYet |
| with fallthrough on for the role, the chain falls from the plan to the paid key; a free local model never needs it | S9 | notYet |
| the hold switch, a provider refusal, a stale reading: the pick's view; floors saved over config | S9 | notYet |
| a plan model with NO price is ready, costs 0 USD, and its run is still budgeted by tokens | S9 | notYet |
| a METERED unpriced model is still refused; claude-code set to use an API key needs a price | S9 | notYet |
| readings: the newest per window wins, an older observation never overwrites it | S9 | notYet |
| the quota-guard report: recorded, and answered with stop once the pool is below its floor | S9 | notYet |
| REST: quota, hold, and the guard endpoint takes a RUN TOKEN where writes need the API key | S9 | notYet |

#### `oracle/automation/runs/PlanRefreshRunSuite.txt` (12)

| section | responsible slice | state |
|---|---|---|
| #989: a run wanting a pool paused only on a STALE reading takes a fresh one first, and goes on | S9 | notYet |
| #989: below its floor on a FRESH reading the run pauses with no refresh; a hold is never refreshed away | S9 | notYet |
| #989: the allowance check resumes a run paused on a stale reading once a fresh one shows headroom (throttled) | S9 | notYet |
| #989: a run paused on a pool still below its floor stays paused; nothing is read without such a run | S9 | notYet |
| #989: no reading yet — the pool is read before its first use | S9 | notYet |
| #4035: on its schedule a pool is read while the autopilot is on and work wants it, once per interval; a run's reading counts | S9 | notYet |
| #4035: no scheduled read without a login, with the schedule off, or before the scheduler has left work waiting | S9 | notYet |
| #1827: a model parked after its plan's limit comes back once a reading taken SINCE says the pool is usable | S9 | notYet |
| #989: single flight — concurrent picks wanting the same pool take ONE fresh reading | S9 | notYet |
| #989: no login — the pool is unavailable and its models never offered (and nothing is probed) | S9 | notYet |
| #989: the ChatGPT plan — a stale reading is refreshed through the app-server; no codex login is unavailable | S9 | notYet |
| #989: `agent quota refresh` over HTTP — the API key, a FAKE claude probed, the count in `agent quota` | S9 | notYet |

#### `oracle/automation/runs/PluginAiRunSuite.txt` (4)

| section | responsible slice | state |
|---|---|---|
| the plugin from its own jar is registered with its secret resolved, and reported by reference only | S9 | notYet |
| enrich-source runs on the third-party provider through the server's own factory and the host's tool loop | S9 | notYet |
| a chain passes over a plugin model whose plan reports its limit, to the chain's next model | S9 | notYet |
| agent models, the doctor and models set see the provider while it is registered, and refuse it once it is gone | S9 | notYet |

#### `oracle/automation/runs/ProbeRetrySuite.txt` (4)

| section | responsible slice | state |
|---|---|---|
| an empty title and a null year are sent back with the problems; the second answer matches | S6 | notYet |
| a model that never fills them: the probe reports the answer incomplete, never as matching | S6 | notYet |
| claude-code: a prose answer is asked again with why; the typed second answer matches (#915) | S5 | notYet |
| claude-code: prose every time — no typed answer, and the probe says why | S5 | notYet |

#### `oracle/automation/runs/ReviewArticleRunSuite.txt` (31)

| section | responsible slice | state |
|---|---|---|
| review only: the panel runs in parallel with its own tools, merged by code; a proposal becomes an approval | S10 | notYet |
| fix: the fixer's revision is written with ifUpdatedAt; a rejection raised again is escalated to the backlog | S10 | notYet |
| fix: a revision rejected by a check is retried WITH that revision, to be amended rather than redone | S10 | notYet |
| fix: a retry after a bad anchor carries the previous edits back, and the amended edits are written | S10 | notYet |
| fix: the skeptic's evidence is verified against the record and reaches the fixer under its finding | S10 | notYet |
| fix: check_edits, called inside the step, reports exactly the problems the validation then raises | S10 | notYet |
| check_edits: a whole draft body, an unknown article, and neither edits nor body | S10 | notYet |
| fix (#958): coverage drift is a mechanical finding; the fixer answers it with a reason and deletes the hand-written list | S10 | notYet |
| review (#958): an article with no filter keeps the old rule (a hand-written Not used is required) and the run says so | S10 | notYet |
| fix: a concurrent writer wins — the fix is dropped on 412 and the next round reviews their text | S10 | notYet |
| resume after a provider failure in the panel replays the finished parallel steps | S10 | notYet |
| refused up front: an unknown article, a role with no model, too many rounds | S10 | notYet |
| fix: pass 1 full → fixer → targeted re-check → fixer → re-check → a full panel confirms | S10 | notYet |
| fix: the confirming panel is skipped while a MAJOR is open (final-panel = clear), and runs with always | S10 | notYet |
| #934: one backlog item per article listing its open MAJORs — rewritten by the next run, closed when none is open | S10 | notYet |
| #934: an open item of the article the ledger does not know (the interactive skill's) is rewritten, not duplicated | S10 | notYet |
| the term count: a MAJOR count finding an earlier run stored is superseded by the minor one; the article is MINOR | S10 | notYet |
| the ledger is the article's: it follows a rename and goes with the article | S10 | notYet |
| fix dry run: nothing is written, yet round 2 reviews the fixer's unwritten revision | S10 | notYet |
| --model-for: the overridden role's calls use its model, the other roles keep theirs; over --model too | S10 | functional (§17.6) |
| compare: two review-article runs — verdicts, findings per reviewer and kind, the major findings they share | S10 | functional (§17.6) |
| #1840: a rules answer that reports spot-checks with no lookup is sent back; the retry that reads the record stands | S10 | notYet |
| #1840: on the last attempt an answer without verified spot-checks is kept, with a warning on the run | S10 | functional (§17.6) |
| #1840: the ledger tells the reviewers that read the database it does not replace their look-ups; not the cold reader | S10 | notYet |
| critiques: the skeptic rules on every open pair; one is taken up in one paragraph, one is not material — converged | S10 | notYet |
| critiques: a missing-critique MAJOR on no pair, and an unruled open pair, are sent back; the fixer sets one aside | S10 | notYet |
| critiques (§6.9): a missing critique on an edge not yet recorded is minor in pass 1 too; its proposal waits for a person | S10 | notYet |
| §6.9 late new critiques: what the final pass finds new is deferred — the run ends MINOR, the next run fixes it and converges | S10 | notYet |
| §6.9 not-fixed co-citation: a paragraph that names the work it answers gets the citation from code; the re-check confirms | S10 | notYet |
| §6.9 not-fixed co-citation: a claim without the citation is sent back, then recorded not fixed — the next fixer is told where it goes | S10 | notYet |
| §6.9 regression: a later fix that splits a closed critique from its claim is sent back; the amended fix keeps it | S10 | notYet |

#### `oracle/automation/runs/SchedulerDbSuite.txt` (12)

| section | responsible slice | state |
|---|---|---|
| goal-first, 3 runs at once: the pinned goal, then a person's priority, then the oldest; the queue says why; nothing is held | S12 | notYet |
| with agents idle the status is a dry pass: what one would start, nothing started | S12 | notYet |
| goal-plan manual: the plan's run waits for a person and holds no place; the next goal's work takes it | S12 | notYet |
| gathering goals keep their place: a goal still gathering sources starts beside the pinned goal under review | S12 | notYet |
| goal plans are decided by code whatever the focus, within the open sub-goals | S12 | notYet |
| goal plans wait while too many planned goals are unfinished: no plan-goal run, none decided by code, a person still may | S12 | notYet |
| the digest: open approvals by kind; one worklog line a UTC day after digest-hour; a kind decided at once | S13 | notYet |
| the daily caps scale with the backlog, up to the ceiling | S13 | notYet |
| drain: nothing new starts, the runs in flight finish, drained once none runs; undrain and on lift it | S13 | notYet |
| stalls: every unfinished goal with no progress, the reason and the action | S12 | notYet |
| seed before the plan: sourceless goals sweep their candidates (no model) and ingest legal open access within the caps | S13 | notYet |
| #3763: no proposal while a goal's articles are in progress; once they are done, the next one is proposed | S12 | notYet |

#### `oracle/automation/runs/SchedulerRunSuite.txt` (8)

| section | responsible slice | state |
|---|---|---|
| currency-check: assess and followups over the goal's sources; one edge proposal, one acquisition item — never twice | S9 | notYet |
| acquisition-sweep: the goal's queries searched, corpus and queue left out, the ranking model's picks queued once | S9 | notYet |
| #3761 acquisition-sweep over the stored candidates: the unseen ranked, the picks queued and the rest seen; none new, no model | S9 | notYet |
| schedules: a cron is checked, too frequent is refused; setting one makes a PAUSED watcher of the goal with that sweep | S11 | notYet |
| migration: goal_schedules rows become the goal's paused watcher (cron, sweeps, budget, next firing), logged, once | S11 | notYet |
| a run a schedule started (origin scheduler) that pauses leaves a backlog item; a person's does not | S11 | notYet |
| currency-check dry run: assess without applying; the edge proposal, the acquisition item and the log are only recorded | S9 | notYet |
| acquisition-sweep dry run: the ranking runs; the picks it would queue are recorded, none is queued | S9 | notYet |

### 2.2 Workflow and agent/tool sections

`oracle/automation/workflows.txt` contains the following nine workflow entries (each description included),
fifteen agent entries and ten tool entries. Compare their original order and full sentences, then compare the
generated typed role/definition/step dispatchers. The permission-intersection test is additional evidence,
not a reason to widen the reference allowlist.

| exact entry header | responsible slice | state |
|---|---|---|
| workflow enrich-source · v2 · source · roles=extractor | S9 | notYet |
| workflow review-article · v6 · article · roles=reviewer,cold-reader,skeptic,fixer | S10 | notYet |
| workflow plan-goal · v1 · goal · roles=planner | S9 | notYet |
| workflow compile-article · v2 · article · roles=extractor,writer | S10 | notYet |
| workflow currency-check · v1 · goal · roles= | S9 | notYet |
| workflow acquisition-sweep · v1 · goal · roles=planner | S9 | notYet |
| workflow infer-filter · v1 · article · roles=planner | S10 | notYet |
| workflow hint-effect · v1 · manager · roles=planner | S11 | notYet |
| workflow propose-articles · v1 · goal · roles=planner | S10 | notYet |
| agent acquisition-ranker · tools= | S3 | same (§10) |
| agent article-cold-reader · tools= | S3 | same (§10) |
| agent article-fixer · tools=get_source,passages,neighbors,search,query,check_edits | S3 | same (§10) |
| agent article-planner · tools=search,facets,get_article,article_coverage,get_source | S3 | same (§10) |
| agent article-rules-reviewer · tools=get_source,passages,neighbors,search,query,article_coverage | S3 | same (§10) |
| agent article-skeptic · tools=get_source,passages,neighbors,search,query,followups | S3 | same (§10) |
| agent compile-extractor · tools= | S3 | same (§10) |
| agent compile-writer · tools=check_edits | S3 | same (§10) |
| agent enrich-classify · tools=facets,search | S3 | same (§10) |
| agent enrich-findings · tools= | S3 | same (§10) |
| agent enrich-notes · tools= | S3 | same (§10) |
| agent filter-inferrer · tools=search,facets,get_article,get_source | S3 | same (§10) |
| agent goal-planner · tools=search,facets,get_source | S3 | same (§10) |
| agent hint-reader · tools= | S3 | same (§10) |
| agent probe · tools=get_source | S3 | same (§10) |
| tool get_source | S3 | same (§10) |
| tool passages | S3 | same (§10) |
| tool search | S3 | same (§10) |
| tool facets | S3 | same (§10) |
| tool neighbors | S3 | same (§10) |
| tool query | S3 | same (§10) |
| tool get_article | S3 | same (§10) |
| tool followups | S3 | same (§10) |
| tool check_edits | S3 | same (§10) |
| tool article_coverage | S3 | same (§10) |

### 2.3 Engine registry sections

All 27 rows of `oracle/registries/engine.txt` are owned here. Duplicate/missing tool, workflow,
manager-kind, item-kind, objective and effect registration must fail construction. Descriptions, versions,
targets, ordering and per-role allowlists are compared as well as counts. Tabs are displayed as ` · ` below.

| exact row | responsible slice | state |
|---|---|---|
| workflow · enrich-source · v2 · source · extractor:facets+search · outputs=true | S9 | notYet |
| workflow · review-article · v6 · article · reviewer:article_coverage+get_source+neighbors+passages+query+search,cold-reader:,skeptic:followups+get_source+neighbors+passages+query+search,fixer:check_edits+get_source+neighbors+passages+query+search · outputs=true | S10 | notYet |
| workflow · plan-goal · v1 · goal · planner:facets+get_source+search · outputs=false | S9 | notYet |
| workflow · compile-article · v2 · article · extractor:,writer:check_edits · outputs=false | S10 | notYet |
| workflow · currency-check · v1 · goal ·  · outputs=false | S9 | notYet |
| workflow · acquisition-sweep · v1 · goal · planner: · outputs=false | S9 | notYet |
| workflow · infer-filter · v1 · article · planner:facets+get_article+get_source+search · outputs=false | S10 | notYet |
| workflow · propose-articles · v1 · goal · planner:article_coverage+facets+get_article+get_source+search · outputs=false | S10 | notYet |
| workflow · hint-effect · v1 · manager · planner: · outputs=false | S11 | notYet |
| tool · get_source | S3 | same (§10) |
| tool · passages | S3 | same (§10) |
| tool · search | S3 | same (§10) |
| tool · facets | S3 | same (§10) |
| tool · neighbors | S3 | same (§10) |
| tool · query | S3 | same (§10) |
| tool · get_article | S3 | same (§10) |
| tool · followups | S3 | same (§10) |
| tool · check_edits | S3 | same (§10) |
| tool · article_coverage | S3 | same (§10) |
| manager kind · review · items=article-review,infer-filter,article-extend · cron=- | S11 | notYet |
| manager kind · enrich · items=source-enrich · cron=- | S11 | notYet |
| manager kind · seed · items=propose-articles,article-compile,plan-goal · cron=- | S11 | notYet |
| manager kind · watch · items=acquisition-sweep,currency-check,oa-ingest · cron=@weekly | S11 | notYet |
| objectives · 1 | S10 | same (§17.6, `AutomationRegistrySuite`) |
| approval subject kinds · ArticleFilter | S10 | notYet |
| roster tools · get_source,passages,search,facets,neighbors,query,get_article,followups,check_edits,article_coverage | S3 | same (§10) |
| roster roles · extractor,reviewer,cold-reader,skeptic,fixer,planner,writer,probe | S3 | same as `AgentRole`'s roles (§10); the production roster holds them once S9–S11 register their workflows |

### 2.4 Generated trees and toolbox sections

| reference and owned section | responsible slice | state | proof |
|---|---|---|---|
| `oracle/automation/agent-trees.txt`, whole 367-line answer: definitions fingerprint, answer summary, known tools and every generated directory/file length/hash | S3 | intended (§10; 363 of 367 equal on master's `histmersion-dev` skill and 4 intended (the plugin author), 355 same and 12 intended on next's, migration §6) | Generate from canonical agents/skills/writing guide; byte equality of actual trees for every runtime, normalized generatedAt only; idempotence, path confinement and stale-file pruning |
| `contract/toolbox.json`, whole 1,673-line contract | S3 | `tools` six same and four intended, every role's `tools` same (§10); each role's `answer` schema waits for S4 and the workflows that own it (S9–S11) | All ten tool schemas/descriptions and fifteen definitions' offered tools; role/step/permission intersection and refusal tests; record any owner-approved registry shape differences explicitly |
| Roadmap `PluginTreeSuite` requirement | S0/S3/S5 | S3's share met (§10): master's `PluginTreeSuite` sits in master's `AgentGeneratorSuite.scala`; its `plugin/` check is `AgentTreesSuite`'s plugin-tree check and its interactive-agents case is ported; its `.claude/skills` check does not apply to next's layout | S0 locates current equivalent task: no path with that suite name was found in the inspected master tree; current generator/oracle suites do not justify assuming a missing check passed |

### 2.5 Supporting and cross-area sections

These entries remain `notYet` for M9's contribution. They do not reset or promote evidence already
recorded in another milestone's ledger. S0 identifies the exact captured section/request within each family.

| reference sections owned or supplied by M9 | responsible slice | state |
|---|---|---|
| `oracle/job-kinds.txt`: agent kind/detail; `oracle/data/storage.txt`: run/job counts; `oracle/data-tree.txt`: AgentHomes/CodexSessions and automation stores | S7/S15, composed with M1/M8 | notYet |
| `oracle/registries/data.txt`: automation tables/stores/entries/worker contributions; `oracle/alias-tables.txt`: goals; automation goal/queue/alias rows of `data/{bundle,import,merge}.txt` | S2/S15 retain M8 S5e/S6; global replay stays M8 | notYet |
| `research/articles.txt`: successful R6 puts including `tool put_article (a culture)`, R7 patches, R9 retext versions, R12 lint/fix versions and their `_Created by_`/SQL creators | S1 with M5 | notYet |
| `research/articles.txt`: `delete eps` (captured line 6439), `rows after the renames and deletes` (6467); article-rename goal links; library referrers' automation columns/worklog | S2 with M5/library | same (§9.1; rerun §9.5) |
| M7 S8 restored source-note import source/asset creator kind/surface, plus corresponding media/source read and stored-row sections | S1 with M7 | notYet |
| `contract/openapi.json`, MCP/CLI/help/settings/plugin contracts: every M9 operation/config/provider/runtime and global provenance flags; agent MCP schema/token projection | Each owning slice; S15 audit | notYet |
| About/config/counters/activity projections: agent counts/enabled state, five boards' counts/latest/fresh/seen, run/manager worklog and structured log | S2/S7/S13/S15 | notYet |

## 3. Contracts, grants, laws and proof gates

Every service contract runs against populated Postgres `Implementation` and shared-state `InMemory`
twins, including real higher-owner port implementations. List suites, revisions, cases, failures and limitations
when evidence lands. Existing M8 owner tests do not establish the public engine or its verification.

| gate | state | required evidence |
|---|---|---|
| ownership and canonical data | notYet | No automation import of higher domains, cross-owner SQL or second models; jobs/identity/util.log owner APIs; all owned tables/stores and contributed callbacks registered |
| attribution | notYet | Q1 decision, request→service→stored creator→view/Markdown and approval/model/replay provenance; existing creators retained, invalid input atomic, no creator exclusions |
| services and transactions | notYet | Contracts for Goal, Queue, AgentState, Run, Approval, ModelSettings/Quota/Budget, Lease, Manager, Focus, Scheduler, Autopilot and Drain; refusal/races/rollback across owner state |
| capability grants | notYet | Correct per-role/definition/step tools and starter intersection; enforcement §5.8 negative/positive/flag-off canaries, no forge/write/escape/undeclared read; token expiry/revoke/cross-scope checks |
| plugins and runtimes | notYet | Six real plugins, guarded generation lifetime, manifest host/process/file/secret grants, external jar/testkit/template/SPI/safety/scan checks; bounded streams and owned process cleanup, native registration |
| models and spending | notYet | Q2/Q5, concurrent reservation/accounting/window/floor/readings/fallthrough laws; no paid fallback by accident; unknown usage/failure states explicit |
| lifecycles and durability | notYet | Production run/step/approval CAS calls verified tables; deterministic parallel checkpoints, dry-run persistence, crashes/restart/restore/lease loss and cancel races; no repeated completed model call |
| managers and scheduling | notYet | Four manager kinds, bounded retries/backoff/holds/cron; dispatch commit-before-submit/evaluate once; non-blocking tick, read-only dry pass, fair deterministic strategy/caps/target exclusions |
| autopilot and approvals | notYet | Manual defaults, Q5 scheduled roles, approving principal/System write grants, bounded auto policies, drain/recheck/backlog/housekeeping/digest; no duplicate or unauthorized effects |
| proof report | notYet | Same shipped source, generated check project, production adapter laws; source/compiler/solver/config pins, fresh cache-off VC/termination counts and report hashes, zero invalid/unknown/timeout |
| definitions and parsing | notYet | Canonical include/audience/placeholder validation, no missing/duplicate registration, D21 boundary; parse/render/codec/cron/order laws; generated output byte equality and safe paths |
| operations and ordering | notYet | All REST/MCP/CLI/settings/Markdown/reference rows, gated reads/writes, idempotency/revisions; unique-key/code-point/COLLATE C and tied/permuted/Unicode/nested-array tests |
| M8 maintenance and exchange | notYet | All worker quiesce/fence/reconcile/resume registrations; existing Goal/Queue aliases/creators/carried/mirror/follow-ups preserved, no extra carried run/approval/manager kind |
| build and native | notYet | Affected compile/test, uncached testOnly, architecture, import audit, format/docs, canary/integrity jobs and native server/CLI plus plugin-template smoke; required CI on the head |

Plan §4 assigns the pure decisions to S6/S7/S8/S11/S12/S13. Cron/JSON/YAML/Markdown/quote processing,
network/process behavior, concurrency and full loops are verified by laws/contracts/oracles, not by a claim
that Stainless proves the whole engine. Exactly-once external billing is not established by a checkpoint proof.

## 4. Restored-copy equivalence and budgets

**Not run.** Record backup date/hash, anonymization, master/next/source/toolchain revisions, schema,
aggregate table/file/blob counts, runtime/machine characteristics and guarded `*_test` targets on port 55473.
Never connect a test to the live database. No provider credentials or personal/runtime-home data enter fixtures.

Run identical scripted reads/writes, lifecycle actions and workflows through public operations on independent
restores, then compare every affected owner table and file. Include deleted/refused/rollback states, clocks,
stable identity, nested creator fields, alias/tombstone/trigger effects, steps/messages/usage, proposals,
review ledgers and generated trees. State each normalization and assert raw bytes/identity independently.

| equivalence direction or scenario | state | evidence required |
|---|---|---|
| master scripted runs/public operations → next | notYet | Same responses/status/Markdown, all row/file effects, checkpoint/approval/manager scheduling and refusal states |
| next-written automation database/checkpoints → master | notYet | Original app reads every retained shape/creator/problem/step during rollback window, without lost relationships |
| master/next M8 backup and Goal/Queue bundle cross-reads | notYet | Existing automation table/creator/alias/queue preservation with M8's complete global proof; engine activity not newly shared |
| source/article/figure attribution held by M5/M7 | notYet | Identical attribution inputs at both surfaces; full original row/Markdown assertions and accepted Q1 behavior, no filtered creator fields |
| active work during reload/restore/drain/lease takeover | notYet | Old generations cannot publish stale results; no duplicate committed dispatch/effect/checkpoint; bounded stop/reconcile/resume |
| TACIT supervised sidecar experiment | local measurements recorded (§15); native/production integration open | [S14 report](s14-tacit-report.md): stable compilation passes but session initialization fails; nightly positive reads and 18 refusals, memory/startup and bounded parent cleanup measured; no product adoption inferred |

Measure cold/warm p50/p95/max with sample/query counts, concurrency, returned sizes and contention at actual
restored densities, including messages/steps/approvals/managers/goals/queues. Interactive target: **≤100 ms**
for admission/progress/status, list/detail, approvals, goal/worklist/scratch, models/quota, scheduler/why/
focus/stalls and counters. Bound the tick while candidate search, refresh, model calls and housework stall.
Record long job/model completion separately. A tiny fixture, compile, warmed result or scripted zero-latency
provider does not establish restored-copy latency. Record created scratch-resource cleanup and exact gaps.

## 5. Inherited holds and owner decisions

The owner decided Q1–Q7 on 2026-12-16; plan §6 records the answers. Migration §6 accepts Q2, Q3, Q7
and Q6's additions. Implementation evidence remains pending; these decisions promote no replay row.

| question | state | gate |
|---|---|---|
| Q1: attribution | decided: yes, master's full model | S1, held M5/M7 rows and Markdown |
| Q2: budgets | decided: reserve before each call | S6 spending proof and provider accounting |
| Q3: lease loss | decided: fence and stop | S7 admission/publication and takeover |
| Q4: oracle drift | owner decided 2026-12-16: current master is the M9 reference | S0 replaces the 191 original blocks and adds the three current-master tests without frozen answers; old answers remain in git history only |
| Q5: unattended permissions | decided: least-privilege configured system roles; concrete defaults to propose when needed | S7/S11–S13 activation, reload/revocation tests |
| Q6: parity+ | decided 2026-12-16: all #121/#124–#129/#131/#148/#72/#11/#116 and #130 before cut-over; narrowed by the owner 2026-12-23: #121, #124–#129, #131, #148, #72, #11 and #116 move to after the cut-over (s11-s13-plan §9.4), #130 stays a cut-over gate | #130: S12 `NonBlockingTick` and S15 final audit; the others are post-cut-over work, their parts already built keep their tests |
| Q7: approvals | decided: atomic final decision | S8 terminal-state proof and crash/failure behavior |

Plan §5 assigns every literal M9 hold found in M5/M7/M8 acceptance and migration:

| inherited obligation | state | owner evidence to attach |
|---|---|---|
| M5 pairing controller registration and R11 fixer validation | notYet | S3/S10 actual check_edits/DraftService.checked/review pipeline, critique regression cases |
| M5 R6/R7/R9/R12 and source/article migration attribution | notYet | S1 full creators/versions/Markdown with exact attribution inputs, owner Q1 |
| M5 R9 renamed article goal links | notYet | S2 transactional automation callback, alias/refusal/rollback contracts |
| M5 R9c source-delete logEntry and final rows | notYet | S2 real worklog write and full causal rename/delete sequence |
| M7 S8 four source/asset creator kind/surface differences | notYet | S1 restored local file/directory CLI→REST source/figure replay; accepted file/figure protocol alone is insufficient |
| M8 S5e/S6 rich Goal/Queue/alias/carried/plan/follow-up foundations | notYet for M9 runtime | S2 regression, S7/S11–S13 runtime/proofs; preserve M8's existing credit without claiming its pending sessions/import/apply complete |
| Migration source createdBy/via/import/rename/delete/referrers | notYet | S1/S2 request context and actual owner effects, independent surface differences preserved |
| Migration About agent counts and agentsEnabled | notYet | S7/S15 jobs projection and UI-config contract |
| Migration board counters/latest/fresh/agents | notYet | S2/S13/S15 owner facts and live-density budgets, personal seen marks retained |

M7's separate Kindlings/provider-policy/grammar holds remain M7's; M5's old R3 capture gap was later closed.
M8's global sessions/import/apply/ledger/jobs/final rows remain M8's. None becomes an accepted exemption.
The automation data check and live measurements remain explicit evidence work. The #67 capture is not: under the
owner's functional bar (#626) the agent-engine transcripts are not regenerated and stay a specification only
(`milestone-status.md`, M9 S0).
TACIT's local feasibility experiment is recorded in §15; native and production integration remain open.
The seven owner answers are decided in plan §6; implementation is unproved.

## 6. Planning change verification

The planning commit contains only `rewrite/m9/plan.md` and this file. Local document/build-check results are
reported with the commit; they do not promote any oracle, contract, proof or latency row above. No M9
implementation test, current-master capture, DB run, native image or CI execution is claimed by this skeleton.

Local checks on 2026-12-16 use the audit base's unchanged code. The final run uses the pinned GraalVM CE
25.6.5.1 (Java 25.0.5.1), sbt 2.1.2 and Scala 3.10.2-RC2. The command was
`sbt --server -batch "automation-model/compile; automation-model/test; automation-model/testOnly *; architecture/testOnly *"`:
the fresh server form retained the selected JDK after a thin-client retry disconnected. Compile passed;
uncached automation-model ran three suites/four cases, and architecture ran twelve suites/24 cases,
with zero failures, errors or ignored cases. The preceding `test` used cached results; only `testOnly *`
is counted as fresh execution. Automation's verified part still has zero declarations, not M9 proof credit.
The log is `target/m9-plan-checks-final.log`.

`bash scripts/enforcement/format-check.sh` passed its negative parse canary and all tracked sources with
the pinned JDK (`target/m9-plan-format-pinned.log`). `just -f docs/Justfile build` passed with no issues.
The document audit checked all 21 reference hashes, all 191 exact transcript labels once each as `notYet`,
both files' S0–S15/Q1–Q7 coverage, local links and absence of absolute local paths. `git diff --check`
passed after removing an extra final blank line. No Scala changed, so no changed-source import audit applies.

The first thin-client checks passed under the shell's Java 22; the subsequent retry failed with
`[error] sbt server disconnected`. The fresh pinned run above resolves that verification gap.
The first formatter hung with `UnsupportedClassVersionError`: its dependency requires class-file version
67.0, while Java 22 supports only 66.0. Its owned process remains: stopping it failed with
`operation not permitted`, then automatic approval review rejected the elevated stop with
`Rejected("approval request failed")`, without further reason. No alternate stop mechanism was used.
The pinned formatter passed independently. The build also emitted the existing nonblocking version lookup
`fatal: No names found, cannot describe anything.` No code or enforcement change was made to address it.

One coherent signed planning commit owns both documents, with subject
`Plan M9 automation slices and acceptance evidence`. Nothing was pushed.

## 7. S0 local evidence, 2026-12-16

The [capture report](capture.md) records the current-master run, compact causal inputs, ownership and
every check's result. It supersedes the planning-only statement above that no capture was performed.
The owner selected current master on 2026-12-16. Its freshly recorded answers replace all 191 original
blocks and add the three tests listed in `fresh-tests.json`. The executable ledger adds these tests to
their existing owners (S9, S13 and S12), giving 257 sections. Every production section remains `notYet`;
recorded answers and passing supporting tests establish no production equivalence. Clock/identity,
HTTP/SPI, process and file capture completeness is tracked precisely in the report.

## 8. S1 attribution, first part (branch `m9-s1`, 2026-12-17)

Q1 is applied with master's model and rules; ADR 0029's "On `next`" section records how it is carried.

| part | built | proof |
|---|---|---|
| transport context | `operations.registry.Caller` carries the surface and the request's `Creation.Requested` (header `X-Histmersion-Creation`, strict, refused 400 `creator`/`Unreadable` before any handler); `RequestedCreator.of(caller[, body])` is the one parse boundary (body over header; REST unattributed, `via` → manual, `createdBy` → automated on the actual surface, MCP ignores `via`, partial/malformed refused); `RequestedCreator.creation` is the single wire conversion (the copies in library and research surfaces removed) | `RequestedCreatorSuite` (5), `RequestAttributionSuite` (4: REST/CLI/web/body-over-header/automated; six refusals write nothing; MCP unattributed and automated; article put and patch versions) |
| wire | `createdBy`/`via` restored on source put, patch, rename, import and article put, patch, import (master's records); `Creation.Requested` | `McpSuite` (the unknown-key list now master's), `OpenApiContractSuite`, `McpContractSuite` |
| owners | library writes (put, patch, rename, import with and without figures, delete, resolve, format fix), research writes (put, patch, rename, format fix, note import), media imports, covers, licences and asset links, personal bookmarks take the caller's creator; research articles/versions and library edges/findings/unresolved edges store creators through `StoredCreator.column` (absent outer fields omitted, as master) | `LibraryHandlersSuite`, `ArticlePutSuite` (master's answer with its creator, master's MCP Markdown whole), asset contract (a REST note import's figure is `unattributed`/`rest`), research/library infra DB suites |
| CLI and web | global `--by-plugin/--by-workflow/--by-agent/--by-provider/--by-model` over `histmersion.cli.agent.*`, sent with `via: cli` on every request; the web page sends `via: web` on every change | `ShellSuite`, `FetcherSuite` |
| held M5 comparisons | `ResearchOracleReplaySuite` R6, R7, R9a/b/c, R12 compare creators exactly: article rows include `creator`, every version projection includes `creator`, R6's MCP Markdown is compared whole (no `_Created by_` removal) | 454 tests pass on `histmersion_test` |

Ledger states in `oracle/research/ledger.tsv` are unchanged: the R6 successful puts stay `intended` for their
generated UID, which the replay still maps; attribution is no longer part of any difference there.

### 8.1 Second part (branch `m9-s1b`, 2026-12-17)

Owner decision 2026-12-17: every write from the CLI or the web is attributed, including writes whose body carries no
`createdBy`/`via`; migration §6's header row is accepted.

| part | built | proof |
|---|---|---|
| owners | catalogue (places and overrides, period seed/import/fetch, events put/patch/rename/delete and their three jobs, attestations put/patch, event links compute/apply, gazetteer jobs and imports, site-type refine), library acquisition (queue additions, discovery references/follow-ups/assessment, recheck, sweep, identifier ingest, collections, upload and re-OCR), util data (bundle import from REST and from the stream, restore, vacuum, reindex), basemap fetch and personal notes take `RequestedCreator.of(caller)`; no creator is derived from the principal or recorded as `Manual(Unrecorded)` any more. A queue addition without a named creator is `manual` on its surface, master's queue rule (`Worklist.queuedBy`). Streamed requests carry the `Caller` too (`Handlers.receive`) | `RequestAttributionSuite` (queue: plain REST, CLI, web, automated; places: CLI and plain REST), `QueuedBySuite` |
| frozen answers credited | the creator projections are removed and the answers compare whole: the queue writes of `acquisition/acquire.txt` (`AcquireOracleReplaySuite`: six additions and `acquire done`; `AcquireWorkflowReplaySuite`: the same queue answers inside its 35 blocks, no longer projecting the manual surface; M4 A4); the five successful puts of `library/written.txt` (`LibraryWrittenReplaySuite`) and of `acquisition/discovery.txt` (`DiscoveryReplaySuite`); "the source written" of `acquisition/ingest.txt` (`IdentifierIngestReplaySuite`); "GET the imported note" of `library/sources.txt` (`LibraryImportReplaySuite`) | the named suites on `histmersion_test` |
| stored shape | personal notes, jobs, periods, events and their corrections, event imports, attestations, event-link candidates, places and overrides, gazetteer loads, the catalogue's bundle auxiliaries, acquisition candidates, watches, queue items and assessments write `StoredCreator.column` (absent outer fields omitted, as master's `DropNulls`); `StoredCreator.written` is left only inside `column` | the catalogue, acquisition, data and jobs DB suites and replays listed in the lane report |

Remaining for S1:

- The write bodies of places (`Add`, `OverrideSet`), attestations, events (put, patch, the three jobs' requests),
  site-type refine, the queue addition, the acquisition requests and the collections' requests do not carry
  master's `createdBy`/`via` yet; their creator comes from the request (header and surface) only, so an MCP caller
  of those tools cannot name itself (§6 rows on places, refine, A4, `put_attestation`, `event_links`,
  `patch_event`). Restoring them is a wire change with contract snapshots of its own.
- Run, approval, replay and proposer fallbacks and answer-producing model attribution (`RunCtx.byAnswer`) wait for
  S7/S8 (the engine does not exist yet). The plan's `RunCreatorSuite`, `CreatorParseSuite` and
  `StoredCreatorSuite` blocks are covered only where the kernel and request rules already exist.
- M7 S8 restored-copy rerun: `scripts/dev/media-restored-notes.py` now sends master `via: cli` when next imports
  through the local CLI, so both sides are compared as `manual`/`cli`, the way master's CLI stamped them. The rerun
  needs two restored copies (about 19 GB and a 15-minute restore) and has not been run in this slice.

## 9. S2, first part: `GOALS.md` (branch `m9-s2`, 2026-12-18)

| part | built | proof |
|---|---|---|
| model | `goals.GoalsFile`: master's `GoalsExport.render` over the stored goals (summary in lifecycle order, the parent tree by slug with cycle members at the top, headings capped at `######`, period/regions/tags/parent/run-cap facts, notes, Articles/Sources/Searches/Queue items, the approved plan); `GoalsFile.Titles`, the automation-owned port for source and article titles; a queue item's title and open/done state come from automation's own `QueueService`, matched on the item number's exact spelling | `GoalsFileSuite` (12): master's `GoalsExportSuite` whole-file answer and cases (empty, shuffled input, updated times left out, missing/renamed items, gone targets, multi-line text, parent cycle, heading cap), plus run cap, open period and plan works |
| surface and wire | `GoalOperations.ExportGoals` (`goals_export`, `GET /api/export/goals`, REST only as on master, research-read), `GoalControllers`, `GoalHandlers`; `MetaMirror` lists `GOALS` after the three work lists, so `histmersion export` writes `meta/GOALS.md` | `GoalsExportSuite`: the same populated file from the in-memory and PostgreSQL twins; the endpoint, `/api/mirror/meta/GOALS` and the mirror index over HTTP |
| composition | `server.views.GoalLinkTitles` implements the port over `SourceService.known` and `ArticleService.refs`, exact citekey/slug only, as master's join | the server suites above |

Blocks that wait:

- **Schedules** (`**Schedules**`, `- <kind> · \`<cron>\` · on|off · cap … USD`): master renders `goal_schedules` rows
  only, while `StoredGoal.schedules` merges them with the `watch:<goal>` managers' crons for the bundles. The block
  is not rendered until S11 owns schedules and watchers and can tell them apart; a goal with a `goal_schedules` row
  renders without its block until then.
- **Approved plan** and **run cap** render from the stored `plan`/`budget_usd`, as master does; the writers are
  S9 (plan-goal approval) and S6 (run caps). No placeholder is rendered for a goal without them, as on master.

Remaining for S2 (not started on this branch): public goal CRUD, links, rename and referrers on REST/MCP/CLI;
`AgentStateService` and its operations; activity, log and counters; queue add/patch/delete/list operations beyond
the file import/export; Goal referable through identity; the research→automation article-rename callback (M5 R9)
and the source-delete worklog entry (M5 R9c); Q6 #124 status history; the shared contracts named in plan §2 and the
interactive budgets.

### 9.1 Referrers: goal links, worklist mentions and the deletion's log entry (branch `m9-s2b`, 2026-12-18)

| part | built | proof |
|---|---|---|
| automation ports | `GoalService.References` (a goal link's kind and refs: `linking`, `unlinked`, `followed`, the last moving a link unless its goal already links the new ref, master's `UPDATE … NOT EXISTS`) and `QueueService.Worklog` (`mentioning`: items other than notes whose text or reason holds a needle, by id; `logged`: one `log` item), each over the repository in the caller's transaction, with `InMemory` twins on the shared state (the worklog shares the queue's id sequence) | `AutomationReferrerContract` on both twins (`InMemoryAutomationReferrerSuite`, `PostgresAutomationReferrerSuite`: 4 each) |
| library | `AutomationSourceReferrer` (master's `GoalSourceReferrer` and `WorkListSourceReferrer`): a source's goal links counted and removed; worklist items linking `[[key]]` (any of its citekeys, case-insensitive) reported as mentions; after the delete, master's line (`deleted <key> (<title>): <n> <part>, …, <n> stored originals, Calibre entry <id> kept`) logged under the UTC day as `manual`/`internal`, its id the deletion's `logEntry`. `Source.Referrer.recorded` is the protocol's new step, run last in the delete's transaction; the planned originals reach the delete through `Deletion.Expected`, so the line counts them | dry run reports and writes nothing; apply removes the link and logs item 4 with master's text, topic and creator; a referrer failing after automation's leaves links and worklog unchanged (both twins) |
| research | `Article.Rename.Follower`, called by `ArticleService.renamed` inside the rename's transaction; `GoalLinkFollower` moves goal links of kind `article` (M5 R9); an article delete leaves them, as master does | the contract's rename case on both twins |
| composition | production registers the referrer after the catalogue's, and the follower on the writing service | `ResearchOracleReplaySuite` (454), the library replays |

Frozen answers credited:

- `research/articles.txt` **`delete eps`** (line 6439): compared whole, `logEntry` included, plus the logged row
  (`(1,log,"deleted zreps1999_lost (A Lost Report): 1 chunks",open,<day>,manual/internal)`); its ledger row is `same`
  and it left `r17-audit.tsv` (same 163, notYet 199). `rows after the renames and deletes` was already `same`.
- `library/referrers.txt` deletes: `goal-links` counts, `mentions` and `logEntry` are no longer projected out of
  `LibraryReferrersReplaySuite`; master's `mentions: [1]` and `logEntry: 3` are matched.

### 9.2 Public goal operations (branch `m9-s2c`, 2026-12-18)

| part | built | proof |
|---|---|---|
| model | `GoalRecordService` (put, patch, delete, rename, link, unlink by slug, an old slug followed to its goal), its pure plans over `GoalService.State` (`written`, `patched`, `renamed`, `located`: period checked by `Span.from`, parent and new slug checked, creator and creation time kept on a replace, a bound given alone replacing that bound, a run cap of 0 or less clearing it) and `GoalService.State` reads (`listed`, `children`, `parent`, `located`); `Implementation` over the repository in one transaction, `InMemory` over the shared goal state through `GoalService.InMemory`; repository `link` (a held link keeps its note unless a new one is given) and `unlink`, both touching `updated_at` with the clock | `GoalRecordContract` on both twins (`InMemoryGoalRecordSuite`, `PostgresGoalRecordSuite`: 6 each) |
| identity | `GoalReferable`, the `Reference.Kind.Goal` owner (live slugs and old slugs from the goal state), registered in `PersonalOwners` beside sources, articles and events | `ReferrerSuite` (G102): kept, renamed and deleted goals bookmarked and described `Live`, `Renamed`, `Deleted` |
| wire and surface | `api.automation.goals.Goal` (master's record, list, put, patch, deleted, renamed, link, link add, removed, view with plan and run cap; master's Markdown), `GoalOperations` `goals`, `goal`, `goal_view`, `put_goal`, `patch_goal`, `goal_delete`, `goal_rename`, `goal_links`, `goal_unlink`; `GoalControllers` (the one parse boundary, `RequestedCreator.of(caller, body)` for put and link, `RequestedCreator.of(caller)` otherwise) and `GoalHandlers` under research read/write; refusals in `ServerAnswers` (`goal`/`Missing`, `Unnamed`, `Orphaned`, `Taken`, `UnknownStatus`, `UnknownKind`, `Concurrent`) | `GoalMarkdownSuite` (3), `McpSuite`, `McpContractSuite`, `OpenApiContractSuite`, `CliHelpSnapshotSuite` (the goal family against master's help, the generated `update` request) |
| composition | `Composition.goalRecords`, production over `PostgresGoalRepository` with the server's `Carried.Site`; `TestComposition` shares one goal state between `goals` and `goalRecords` | the suites above |

Frozen answers credited: master's nine goal requests of the S2 operations capture
(`m9/capture/operations/scenario.json` events 4, 9, 14, 19, 24, 29, 34, 109, 114: get missing, put, get, patch, put with
an inverted period, get the refused goal, put with an unknown key, delete, get the deleted goal) answer master's
statuses, and the 200 bodies compare whole with null fields dropped and `updatedAt`/`createdAt` taken as the replay's
clock (`GoalOperationsReplaySuite`, since 9.3 `AutomationOperationsReplaySuite`). The capture's other fourteen requests (queue and agent state) stay `notYet`, so the
`operations` evidence entry stays `notYet` (9 of 23).

Remaining for S2: the view's `schedules` (S11), `goals plan`/`schedule`/`schedules` (S9/S11); queue list, add, patch,
delete operations; `AgentStateService` and its operations; activity, log and counters; Q6 #124 status history;
interactive budgets (the goal reads and writes load the whole goal state per request).

### 9.3 Queue operations and the agents' scratch state (branch `m9-s2d`, 2026-12-18)

| part | built | proof |
|---|---|---|
| queue model | `QueueItem.Addition`, `Patch` (a field kept, cleared or set), `Breadth`, `Scope` (open or every item, a goal's own and linked items, a job's items) and `Refused` (`Missing`, `BlankText`); the pure rules `added` (master's: blank text refused, a log item without topic under the UTC day, `done_at` for a done item, the actor from the creator), `patched` (done keeps the first completion, any other status clears it and the closing job, the stamp advanced past the previous one) and `queuedBy` (an unnamed caller is the person on its surface); `QueueService.scoped`, `addition`, `patched`, `removed` on both twins, the repository's `scoped`, `located` (`FOR UPDATE`), `changed`, `deleted`, every query ordered by id | `QueueOperationsContract` on both twins (`InMemoryQueueOperationsSuite`, `PostgresQueueOperationsSuite`: 3 each) |
| scratch model | `Scratch` (key, normalised JSON document, update time; keys in byte order), `AgentStateService` (`listed`, `found`, `put`, `delete`; `Refused.Missing`), `Implementation` over `PostgresAgentStateRepository` (`agent_state`, `ORDER BY key COLLATE "C"`, the document stored as `jsonb` and read back as its text), `InMemory` over a shared map | `AgentStateContract` on both twins (`InMemoryAgentStateSuite`, `PostgresAgentStateSuite`: 3 each), including eight documents whose normalised text PostgreSQL returns unchanged |
| wire and surface | `api.automation.worklists.QueueItem` (master's item, `Listing{list, items, checks, goals}`, `Add`, `Patch`, Markdown) and `QueueOperations` `queue_patch`, `queue_delete`, `queue_list`, `queue_add` (CLI `queue done`, `rm`, `list`, `add`); `QueueControllers` (one parse boundary; `RequestedCreator.of(caller, body)` for an addition; `QueueControllers.Acquisitions`, the port through which an acquisition item goes to the library); `api.automation.agents.AgentState` and `AgentStateOperations` `agent_state_list`, `agent_state`, `put_agent_state`, `delete_agent_state` (CLI `agent-state list`, `get`, `set`, `delete`); `AgentStateControllers` (the document parsed and normalised as `jsonb` prints it); refusals in `ServerAnswers` | `McpSuite`, `McpContractSuite`, `OpenApiContractSuite`, `CliHelpSnapshotSuite` (both families against master's help, three generated requests) |
| library | A4's `acquire_edit` and `acquire_remove` removed; `server.AcquisitionQueueItems` implements the port over `WorklistService` under library-write; the acquisition operations are routed before the work lists' `{list}` | `AcquireOracleReplaySuite`, `AcquireWorkflowReplaySuite` (`acquire done`, `acquire rm`, `acquire rm (again)` unchanged), `AcquisitionHandlersSuite` |

Frozen answers credited: all 23 requests of the S2 operations capture replay in order on one server
(`AutomationOperationsReplaySuite`): master's statuses, and every 200 body compared whole with null fields dropped,
`creator` included (`manual`/`rest` for the addition that named no creator), and `updatedAt`, `createdAt`, `doneAt` taken
as the replay's clock. Event 74 (`PUT /api/agent-state/zzm9_invalid` with a value that is not JSON) answers 400
`agentState`/`NotJson` where master answered 500; the replay asserts that intended difference (migration §6), and event 79
shows nothing was written, as on master. The `operations` evidence entry is `intended` (22 same, 1 intended, of 23).

Remaining for S2: the view's `schedules` (S11), `goals plan`/`schedule`/`schedules` (S9/S11); `queue_list`/`queue_add`
for the acquisition list (it stays A4's `acquire_list`/`acquire_add`, whose checks are the library's); activity, log
and counters; Q6 #124 status history; interactive budgets (the queue list reads the whole goal state per request for
the items' goals); a bound on a JSON number's expansion in a scratch document (PostgreSQL refuses more than 131072
integer digits; an enormous exponent is expanded in memory before that refusal), which needs a configured limit.

### 9.4 Bounded scratch values (branch `m9-s2e`, 2026-12-18)

| part | built | proof |
|---|---|---|
| model and config | `Scratch.Limits` (`Digits`, `Bytes`); `config.automation.AgentStateConfig` reads `histmersion.agents.state.number-digits` (1000, 1 to 16383) and `max-bytes` (1 MiB), each with its `HISTMERSION_AGENTS_STATE_*` variable; the server builds them as a live setting (`Composition.agentStateLimits`) | `AgentStateConfigSuite` (3), `SettingsContractSuite` (9: the two keys are the additions migration §6 lists) |
| surface | `AgentStateControllers.document(value, limits)`: the text's UTF-8 size checked before parsing; each number's digits in plain notation and the normalised document's size computed from precision and scale, before anything is written out; refusals `agentState`/`LongNumber` and `agentState`/`TooLarge` (400). The JSON reader already refuses an exponent beyond ±6177 as `NotJson` | `AgentStateServiceContract` (renamed from `AgentStateContract`, as plan §2 names it) on both twins (`InMemoryAgentStateSuite`, `PostgresAgentStateSuite`: 6 each): a number at the digit limit round-trips through PostgreSQL before and after the point, longer ones and `1e1000000000` are refused and nothing is listed, a document exactly at the byte limit as stored is kept and one byte under is refused, sizes count UTF-8 bytes; `AutomationOperationsReplaySuite` unchanged (22 same, 1 intended) |

Migration §6 has the proposed row for the two settings and the refusals.

Remaining for S2 after this branch, in the brief's order:

- **Activity and counters.** `/api/log`, the MCP `log` tool and `histmersion log` are util.log's and already served.
  Master's activity (`/api/activity`, MCP `activity`, CLI `activity`) is one SQL union over `jobs` (with the run
  columns `pipeline`, `goal_slug`, `target_kind`/`target_id`, `acquire_item` and `detail` keys, which util.jobs'
  `Job` does not carry), the worklog's `log` items and the person's approval decisions; `/api/ui/counters` (REST only on
  master) joins the work lists' open counts and latest change, open approvals, goals, the agents' glance (running and
  queued `agent` jobs, the autopilot's switch and drain, only while `agents.enabled`) and personal's seen marks. Proposed
  shape: a page of facts from each owner in the same order (`t` descending, then the key in byte order, `limit + 1` each)
  — util.jobs for jobs and runs, automation's `QueueService` for the worklog and an approvals read for decisions —
  merged in automation with master's cursor; counters as one automation board read beside util.jobs' per-kind counts,
  joined with the seen marks in `server.views`. Both need S7's run columns and S8's approval rows read through their
  owners; not started.
- **Q6 #124.** Neither master nor the adopted schema has a place for a goal's status history (#121's diagnosis asks for
  a `goal_status_history` row per transition); the plan forbids a migration in the cut-over. The choice — a new table
  through migration §3, or worklog `log` items linked to the goal (editable and deletable by a person, so not an
  immutable history) — is the owner's. Not started.
- **Contracts and budgets.** `AgentStateServiceContract` is written; `GoalRecordContract` and `QueueOperationsContract`
  hold what plan §2 calls `GoalServiceContract` and `QueueServiceContract` and keep their names until they are
  consolidated. The queue list's goal lookup (`QueueControllers.goalsOf`: every item against every goal's links, after
  reading the whole goal state) is unmeasured: no restored copy exists on the test cluster.

### 9.5 Targeted worklist reads and service laws (branch `m9-s2`, 2026-12-21)

The branch starts at S6e and already contains S2 through 9.4. This step replaces the queue listing's whole-goal
snapshot and per-item link scan with `GoalService.queueLinks` and `worklist`: PostgreSQL reads only the selected
item references and goal labels, and `InMemory` projects the same shared goal state. The controller groups links
once and keeps an item's own goal first, followed by linked goals in master's title-then-slug order. SQL uses
`COLLATE "C"`, matching the twin on tied titles and supplementary Unicode characters. Exact item reference spelling
is retained (`7` does not match `07`). No new schema, part, dependency, enforcement rule or operation is introduced.

`GoalRecordContract` becomes `GoalServiceContract` and `QueueOperationsContract` becomes `QueueServiceContract`,
the plan's names. Each still runs on both populated twins. The goal contract adds status put/patch idempotence,
alias composition and returning to an owned alias, parent cycles across rename, atomic period refusals, targeted
worklist projections and the public queue controller's own-first/deduplicated goal associations. The queue contract
adds repeated completion, strictly advancing revisions, note exclusion and replace/merge content laws, including
prose and preservation of another list. `QueueItemSuite` checks the UTC log day immediately before and at midnight
for every whole-hour clock zone from UTC−18 to UTC+18, and all queue vocabularies' round trips.

Focused validation (`m9-s2-worklist-tests.log`): automation model, infra and surface compile; goal contracts **12 on
each twin**, queue contracts **5 on each twin**, UTC/vocabulary **2**; **36 passed, zero failed or ignored**. The
format check passes, including its negative canary. The import audit's one ordering error was corrected and its
recheck passes. No frozen answer or contract snapshot has been re-recorded.

Regression validation (`m9-s2-regressions-gates.log`): **26 model**, **5 wire**, **3 scratch-config**, **520 server**
and **9 CLI** tests pass, zero failed or ignored. This includes both scratch twins (6 each), both referrer twins
(4 each), `AutomationContributionSuite` (22: M8 carried/merge/follow-up regressions), `QueueFilesSuite` (3),
`GoalsExportSuite` (2), `ResearchOracleReplaySuite` (455), `LibraryReferrersReplaySuite` (2), `ReferrerSuite` (1),
MCP contracts (2), MCP behavior (9), OpenAPI contracts (3) and CLI help/request snapshots (9). The existing snapshots
remain byte-identical: inputs, outputs and catalogue entries have not changed.

`AutomationOperationsReplaySuite` still matches the operations capture's **22 unchanged requests and 1 accepted
refusal difference out of 23** (event 74, `agentState`/`NotJson`); it runs the original exchanges in order without
updating their answers. R9's article-link rename, R9c's `delete eps` including its `logEntry`, and the library
referrers' counts/mentions/worklog remain matched whole. `gitleaks git --log-opts="origin/next..HEAD"` passes
(41 commits through implementation commit `0051db29e3`, no leaks).

The same regression invocation finishes with **26 architecture tests passing** (`architecture/testOnly *`,
including `ConceptSuite`), then successful root `Test/compile` for JVM and Scala.js. Its complete test count is
**589 passed, zero failed or ignored**, in addition to the earlier focused run (the two `QueueItemSuite` tests run
in both). Build loading emits `fatal: No names found, cannot describe anything.` because the clone has no
describable tag; both validation invocations exit successfully. No local native-image build was run; native
validation belongs to CI.

Implementation commit `0051db29e3` was made with `git commit -S` and contains a PGP signature. Local trust
verification could not open `trustdb.gpg` (`Operation not permitted`); the escalation request was rejected with
`approval request failed`. No enforcement paths were changed and nothing was pushed.

The holds in 9.4 remain open. `JobService` has no activity page or run-context projection for `pipeline`, `goal_slug`,
`target_kind`/`target_id` and `acquire_item`; S7 and S8 have not supplied the run/approval reads required for complete
activity and counters. No alternate jobs store, cross-owner SQL or empty activity response has been added. The
owner's status-history choice (#124) is unresolved: the adopted schema has no history table and worklog entries
are editable. There is no restored live-density test database; the preflight found about 10 GiB free, insufficient
to restore a roughly 20 GiB copy and preserve the required 10 GiB margin. Targeted queries are not a latency proof.
S2's row therefore remains `notYet`.

Commit grouping:

| subject | files |
|---|---|
| `Read worklist goal links without loading the complete goal state` | automation model `goals/GoalService.scala`, infra `goals/PostgresGoalRepository.scala`, surface `worklists/QueueControllers.scala`, model test `worklists/QueueItemSuite.scala`; server tests `GoalServiceContract.scala` (renamed), `QueueServiceContract.scala` (renamed), `InMemoryGoalRecordSuite.scala`, `PostgresGoalRecordSuite.scala`, `InMemoryQueueOperationsSuite.scala`, `PostgresQueueOperationsSuite.scala`, `ReferrerSuite.scala`; `docs/user-guide/reference/rest-api.md`; `rewrite/migration.md` (byte-collation row, accepted by the owner's bulk decision) |
| `Record S2 law and worklist query evidence` | `rewrite/m9/acceptance.md` |

## 10. S3: registry, definitions, generator and tool grants (branches `m9-s3`, `m9-s3b`, `m9-s3c`, `m9-s3d`, 2026-12-18; `m9-s3e`, 2026-12-19)

| part | built | proof |
|---|---|---|
| protocols and grants (`m9-s3`) | `Contributions`, `Workflows.of` (every duplicate or missing registration refused at once), the fifteen typed `AgentDefinition`s, `AgentTool.Grant`, `Toolbox.lent`, `RunTokens` | `WorkflowsSuite`, `ToolboxSuite`, `RunTokensSuite`; `AutomationRegistrySuite` (the fifteen `agent` lines of `workflows.txt`, `roster roles` of `engine.txt`) |
| canonical definitions | automation-model `agents.generation`: `Definition` (master's fingerprint text), `Skill`, `Fragment`, `Canonical` (audience parts, markers, placeholders, the headless system prompt, the checks, the definitions hash, the known tools), `AgentGeneration`, `AgentTree`; automation-infra `DefinitionFormat` (front matter through `boundary-yaml`), `CanonicalFiles` (the checkout's `agents/`, `agents/_shared/`, `docs/writing-guide.md`, `skills/*/SKILL.md` through `util.storage`) | `DefinitionFormatSuite` (9): defaults, CRLF, every header refusal, unused role, skill name, audience parts, marker flaws, placeholder rendering, missing include/skill/tool |
| generator and writer | `RuntimeTrees` (master's Claude Code, Codex and opencode trees and the repository's `plugin/`), `QuotaGuardMod`, `PrettyJson` (master's layout), `TreeWriter` (every path a `util.storage.Key`, refused before anything is written; a file rewritten only when its text changed; a file the previous manifest listed under a generated runtime and no longer produced is removed, nothing else; `claude-code/login`; `manifest.json`); automation-config `GenerationConfig` | `AgentTreesSuite` (7): `agent-trees.txt` on master's `histmersion-dev` skill (`oracle/m9/inputs/histmersion-dev-SKILL.md`, the hash S0 recorded) differs only in the three manifests naming the plugin author and `manifest.json`; on next's skill exactly the twelve lines of migration §6; the configured author names the manifests and the marketplace's owner; each file's `tools.histmersion` and `model-role` equal its typed `AgentDefinition`; idempotence; pruning that keeps unlisted files and other runtimes; confinement. `GenerationConfigSuite` (2), `SettingsContractSuite` (the three added settings) |
| owners' read tools (`m9-s3c`) | library-wire `agents.LibraryToolInput` and research-wire `agents.ResearchToolInput` (the ten tools' input records, descriptions as `@description`, `followups.since` as `int32` and `check_edits`'s `op` as a string enumeration, as master showed them); operations `ToolInput` (a record's JSON Schema as sttp-ai wrote it: options nullable, no `$schema`, no titles; arguments read into the record, an unreadable one refused as `Undecodable` usage); library-surface `agents.LibraryAgentTools` (get_source, passages, search, facets, neighbors, query, followups over `LibraryControllers`, `SearchControllers`, `QueryControllers` and `DiscoveryControllers`, each answering the Markdown its operation renders); research-surface `agents.ResearchAgentTools` (get_article, check_edits, article_coverage over `GetControllers`, `DraftControllers`, `CoverageControllers`); a report-only `Discovery.proposed` and `DiscoveryControllers.proposed` for followups, which never apply edges and need no write grant; `Contributions[C^]`, `Workflows[C^]` and `Toolbox.lent[C^]` carry the tools' capture set (followups captures the discovery's HTTP) | `AgentToolboxSuite` (6): every name and description, every input schema (six byte for byte, four with the §6 row's nullable fields), each definition's offered tools, the `tool` lines of `workflows.txt` and `engine.txt` and `roster tools`, and `Workflows.of` over the real contributions refusing nothing but the fourteen roles no workflow registers yet |
| server registration (`m9-s3c`) | `server/AgentRegistry` (the ten tools in master's `ToolboxOrder` order, the fifteen bundled definitions), built in `Composition` as `agentRegistry` | `AgentToolboxSuite` on `TestComposition` |
| bundled definitions (`m9-s3d`) | util-storage `Files.bundled`, a read-only twin over a class loader's resources and their `index.txt` (every change refused as `StorageProblem.ReadOnly`); `CanonicalFiles.Layout` (the checkout's and the bundle's) and `CanonicalFiles.bundled` over #601's `agents/` resources | `ReadableFilesContractSuite` on all three twins, `BundledFilesSuite` (8); `AgentTreesSuite`: the bundle reads as the checkout and generates the same tree |
| generate (`m9-s3d`) | wire `AgentOperations.Generate` with master's `GenerateRequest`/`GenerateResult` at `POST /api/agents/generate` and `histmersion agent generate [--runtime …]… [--out …]`, REST and CLI only as master served it (settings.write); model port `TreeGenerator`, infra `BundledTrees` (bundled definitions, live `GenerationConfig`, the registry's offered tools, `agents.runtimes.dir` else `<data>/agents`), surface `AgentTreeControllers`/`AgentHandlers`; server wiring | `AgentTreeControllersSuite` (3), `AgentGenerateSuite` (2: a real generation into a temporary store, idempotent; refusal without settings.write), `CliHelpSnapshotSuite` (master's usage line and the request posted); `AgentTreesSuite`'s plugin-tree check: `plugin/` and `.claude-plugin/marketplace.json` equal `RuntimeTrees.repository` and `plugin/` holds nothing else |
| result caps (`m9-s3d`) | model `ToolResultCap` (master's cut at a line with its trailer, body slice, row cap, compact source record shortening notes then mentions, plain chip links), `ToolResultCapConfig` over `histmersion.agents.tools.*` (0 = off), live; the library's seven and research's three tools shape their answers with master's hints | `ToolResultCapSuite` (8, master's cases), `ToolResultCapConfigSuite` (2), `QueryRowsSuite` (3) |
| agent gateway (`m9-s3d`) | `RunToken.Text.presented` (the boundary constructor from the `Authorization` header: `Bearer hmrt_…` only, so an API key is never taken for a run token); `RunToken.Grace` and `RunTokenConfig` over `histmersion.agents.run-tokens.grace-seconds` (60, 1–3600); `AgentGateway` (`admitted`, then `during` the admitted step until S7 supplies the current one, then `Toolbox.lent`; `listed` and `called`) | `AgentGatewaySuite` (3: each of the ten tools through every definition lent it, refusals by definition and by reads, other agent, forged token, API key and malformed headers), `RunTokenConfigSuite` (2), `AgentGatewayToolsSuite` (the ten registered tools reached through the gateway on `TestComposition`) |
| agent MCP endpoint (`m9-s3e`) | a run token carries the reads its starter may lend, fixed at issue (`RunTokens.issued(definition, step, reads, lifetime)`, `RunToken.Admission.reads`), so `AgentGateway.listed`/`called` take no caller permissions and lend the definition's tools ∩ the token's reads ∩ its step; `LentTools.readable(authorizer, principal)`, the starter's `library.read`, `research.read`, `catalogue.read`, `media.read` → `Contribution.Read`, for S7 to call at issue; util-settings `Access.reached` (a listed network, a declared proxy, a known host, a same-site change; no key or session); operations `Authentication.reached` and `Mcp.gated`/`Registry.gatedMcp` (a Chimp server per request over a `Mcp.Gate`'s tools, the network admitted first); automation-surface `LentTools` (the gate over `AgentGateway`: `/mcp/agent` routes to the token's agent, `/mcp/agent/<agent>` refuses another agent's token, a deeper path is `Unrouted`); `ServerAnswers` words the refusals (`agent`/`Unauthenticated`, `OtherAgent`, `OtherStep`, `NotOffered`, `Withheld`, `Undefined`, `Unrouted`); `Composition.runTokens` (`SecureRandom`, the server's clock) and the endpoint served before the fallback | `AgentMcpSuite` (6, over HTTP on `TestComposition`: `tools/list` on both paths equals each of the fifteen definitions' tools in order; a held tool answers, one not held is unknown to its server; reads not issued are neither listed nor answered; no token, an API key, a forged token, another agent's path 403 and a deeper path 404; a revoked step's token 403; an unlisted network 403 with a live token), `AgentGatewaySuite` (4: the reads withheld and refused as `Withheld`, a tool not lent `NotOffered`, revocation), `RunTokensSuite` (8), `AccessSuite` (`reached`), `LentToolsSuite` (1), `AgentGatewayToolsSuite`, `McpSuite` |
| start-time generation (`m9-s3e`) | automation-config `GenerationConfig.atStart` (`agents.enabled` and `agents.runtimes.generate`) → `AgentGeneration.AtStart`; `AgentTreeControllers.started`; the composition's `startWorkers` generates the three runtimes into the runtimes dir and logs the counts, or warns with the problems, as master's `AgentsControllers.start` | `GenerationConfigSuite` (the four combinations), `AgentTreeControllersSuite` (nothing generated unless asked; all three runtimes into the configured dir when asked) |
| roster (`m9-s3e`) | `Definition.Flaw.RoleUnused` names the roles there are, as master's | `AgentRosterSuite` (3, master's: every bundled definition takes a roster role; the roles are master's eight in order; without `skeptic` exactly `agents/article-skeptic.md` is refused naming the seven), `DefinitionFormatSuite`; `AgentToolboxSuite`: the fifteen `agent` lines of `workflows.txt` and `roster roles` of `engine.txt` |

MCP read latency (`m9-s3e`, local, the in-memory twin over the library oracle's bundle, loopback HTTP on the Netty
server, 60 calls each after 60 warm-up rounds): `get_source` p50 2.2 ms, p95 2.9 ms; `search` p50 2.4 ms, p95 3.1 ms;
`tools/list` p50 2.3 ms, p95 2.8 ms. No restored copy was measured (S15).

Frozen answers credited: `agent-trees.txt` whole (intended: 355 same, 12 intended of 367; 363 same and 4 intended, the plugin author, on master's inputs). `contract/toolbox.json`'s `tools` (ten tools: six same, four intended by the §6 row of 2026-12-18) and every role's `tools` (fifteen same); each role's `answer` schema waits for the workflows that own the answers (S9–S11) and S4's schema rendering. The ten `tool` lines of `workflows.txt`, the ten `tool` rows and `roster tools` of `engine.txt`: same. Since `m9-s3e`, the fifteen `agent` lines of `workflows.txt`: same; `roster roles` of `engine.txt`: same as `AgentRole`'s roles (the production roster holds only `probe` until S9–S11 register their workflows). S3's whole share: 37 of the 37 `workflows.txt`/`engine.txt` lines it owns equal (one on the role enumeration), `agent-trees.txt` 367 of 367 accounted for (355 same, 12 intended), `toolbox.json` `tools` and roles' `tools` (six schemas same, four intended), the roles' `answer` schemas not S3's.

Suite ports (`m9-s3e`): `AgentGeneratorSuite` (14, automation-infra: master's cases on `CanonicalFiles`, `RuntimeTrees` and `BundledTrees`, `PluginTreeSuite`'s interactive-review-agents case among them), `PromptTrimSuite` (6), `AgentRosterSuite` (3). Master's cases next already proves are not duplicated: the refused header and the placeholders (`DefinitionFormatSuite`), the writer's idempotence, pruning, foreign files and manifest hash (`AgentTreesSuite`), `plugin/` up to date (`AgentTreesSuite`'s plugin-tree check). Not ported: `PluginTreeSuite`'s `.claude/skills` link check (on next `.claude/skills` links the `docs/contributing` skills, #470, and `.claude/` is outside a lane), and `PromptTrimSuite`'s per-role ceiling, whose total includes the answer schema that S4 and S9–S11 bring; it is ported with them rather than loosened.

S3's own work is done (`m9-s3e`). What its sections still wait for belongs to other slices:

- S7: issuing a step's token with `LentTools.readable` of the run's starter and the lifetime `grace.after(step
  limit)`, and revoking it when the step ends;
- S9–S11: the workflows that use the fourteen non-probe roles, after which `Workflows.of` over the real contributions
  succeeds and the production roster holds all eight roles (`AgentToolboxSuite` pins today's refusals to exactly
  those roles);
- S4 with S9–S11: each role's `answer` schema in `toolbox.json`, and `PromptTrimSuite`'s per-role ceiling over it;
- S15: the agent MCP's read latency on a restored copy.

## 11. S4, first part: AI SPI, guarded host and HTTP plugins (branch `m9-s4`, 2026-12-19)

Base `a791208ef2`. Frozen answer: master's `traffic/ai.txt` (733 lines, 46 sections, 46 recorded requests, SHA-256
`0254a082dbbe542d5af659a3b7af78af3c5ee8cb7c7da61e48cce872496584c6`), copied unchanged to
`modules/plugins/ai-http/src/test/resources/aihttp/traffic.txt`. Nothing was recorded again; no paid API was called.

- **SPI generation 21** (`plugin-api`): `AiProvider` (`check`, `turn(request, http: AiHttp^)`), data-only `AiTurn`
  with `AiTurn.Request`, `AiMessage`, `AiTool`, `AiUsage` (input, output, cache read/write, reasoning), `AiStop`,
  `AiCapabilities` (features: tools, structured output, iteration markers, verbatim failures, personal plan),
  `AiFailure` (the SPI's own: unset, unusable, unsupported, answered with status, unreadable, unreachable, ungranted,
  limited with retry-after) and the lent capability `AiHttp`; `Plugin.Context.aiProviders`. No kernel problem and no
  sttp-ai type in the SPI. Record `spi/21/plugin-api-api.txt` (4,061 lines); `SpiSurfaceSuite` passes on it.
- **Host** (`util-plugins`): the `ai-providers` registry grant and staged kind (the first-party names `anthropic`,
  `openai`, `local`, `claude-code`, `codex`, `opencode` reserved for the host's own plugins), `PluginSet.ai`, carried
  over a targeted rebuild like the other kinds; `guard.AiCall` (describe, check, turn, each through `PluginCall`'s
  guard and budget, lending the provider for the one call; a turn with negative token counts or an unnamed tool call
  is the plugin's defect); `guard.GrantedAiHttp`, the lent `AiHttp` over util.http (one HTTP/1.1 POST under the call's
  timeout, the key filled in as a hidden header, any status answered, a host outside the manifest's hosts and its new
  `endpoints` grant refused unsent). The providers read master's settings `histmersion.agents.providers.<name>.*` as
  first-party host paths; their raw `api-key` is a literal credential as `acquire.core.api-key` already was.
- **Testkit**: `PluginHarness.ai` and `PluginHarness.turn` (the host's guard and granted client), `TestkitProblem.NoAi`;
  `api/public-api.txt` recorded again deliberately.
- **Plugins** (`plugins-ai-http`, package `com.histmersion.plugins.aihttp`): `AnthropicPlugin`, `OpenAiPlugin`,
  `LocalPlugin`, discovered through `ServiceLoader` like every first-party plugin, with their native reflection and
  resource metadata, defaults and grants; safe mode, capture checking, separation checking and explicit nulls as the
  generated policy requires.

Evidence, local, uncached `testOnly`: `plugins-ai-http` 53 (`RecordedRequestsSuite` 40, `AiHttpPluginsKitSuite` 8,
`AnswerReadingSuite` 5); `util-plugins-host` 13 suites, 88 tests, `GrantedAiHttpSuite` 5 new and `SpiSurfaceSuite` on
generation 21; `util-plugins-model` 5 suites (`StagedSuite` +1); `util-plugins-config` 3 suites; `plugin-api` 7 suites;
`plugin-testkit` 5 suites; `architecture` and root `Test/compile` (§11 below the push).

Frozen answers matched: of the 46 recorded requests, the 37 first requests (`request 1` of every section that sends
one) are master's byte for byte, method, path, every header but the host's own (User-Agent, Accept-Encoding: the
first §6 row of M9 S4) and the whole body, through the real plugins, the testkit's guard and util.http's client
against a loopback server. They cover both tool schema modes (OpenAI strict and as given, with master's key orders),
the closed and strict answer schemas, answer descriptions, the iteration-free first call, trailing-slash base URLs,
keyless and keyed local servers. The structured-output refusal is master's sentence. One schema (`Findings`, local
with a key and strict tools) exists in the transcript only in its strict form, so that request is checked as
`strict` over its own output. Answer reading (`AnswerReadingSuite`) follows master's scripted answers: tool calls in
the order master returned them, cache tokens counted in the input, unnamed and id-less calls, error messages and
the paths master named (`choices[0].message.role`, `usage`).

Not yet, with their slice:

- S4b (stacked on this branch): the automation-model client port and the host's bounded tool loop (iteration
  markers, the last call without tools, unknown tools answered `Tool not found`, a forced final answer, answer
  decoding), the server's guarded adapter over `AiCall`; then the 9 later requests and every `answer`, `raw answer`,
  `finish`, `tool call`, `usage`, `engine usage`, `call`, `served by`, `trace`, `engine:` and `client:` line of
  `traffic/ai.txt` (the second §6 row of M9 S4 for the wording), the `hello-ai` third-party fixture through the actual
  factory, the switched-off provider, and doctor/model listing (S6's doctor uses them).
- S9, as §2.1 assigns: the four `PluginAiRunSuite.txt` blocks.
- Enforcement (owner): `PluginScan.firstPartyEntrypoints` and `Canary.pluginScanTargets` do not list
  `plugins-ai-http`, so its bytecode scan and approved entrypoints are not checked yet. Done in §11.1.

### 11.1 Second part: the client port, the bounded loop and the guarded adapter (branch `m9-s4b`, 2026-12-19)

Stacked on `m9-s4` (`de8f194dff`). The frozen answer is the same `traffic/ai.txt`, also copied unchanged to the
server's `traffic/ai.txt` (master's path; `AiTrafficSuite` checks its SHA-256). Nothing was recorded again; no paid
API was called.

- **Enforcement** (owner decision 2026-12-19): `plugins-ai-http`'s three entrypoints are in
  `PluginScan.firstPartyEntrypoints` and the part is an E-PLUGINSCAN canary target; the build canary fails
  `plugins-ai-http/compile` on a planted `java/io/File`, and the real scan passes. The `endpoints` grant is recorded
  as approved in `design/plugins.md` §2.
- **SPI generation 21** (not landed, so its record is written again): `AiProvider.models` and `AiProvider.doctor`
  (`AiCheck` with its level and reach), defaulting to nothing as master's did; `guard.AiCall` lends both. The
  generation keeps each registered plugin's grants and settings block (`PluginSet.Access`), carried over a targeted
  rebuild.
- **automation-model** (`domain.automation.models`): the client port `ModelClient` (one turn) and `ModelClients`
  (client, providers, models, doctor) with its problems; `ToolLoop`, the host's bounded loop as sttp-ai 0.12 ran it
  for master: tools offered on every call but the last, `[Iteration n of m]` before each later call for providers
  with markers (sent, never kept in the history), an unknown tool answered `Tool not found: <name>`, a forced final
  answer through a `Decider`, the answer decoded through the step's `Answer` with the finish and opening excerpt.
- **automation-infra**: `PluginModelClients`, the adapter over `guard.AiCall` and `GrantedAiHttp` (switched-off and
  unknown providers, the personal-plan refusal beyond loopback, the provider's own check, the served-by fallback to
  the model asked); `JsonAnswer`, decoding against the schema's required fields, then the type.
  **automation-surface**: `ModelWording`, wired into `ServerAnswers`. **server**: `Composition.models`, its listening
  mode read from `histmersion.server.host`.

Evidence, local, uncached `testOnly`: 53 suites, 257 tests over `automation-model` (`ToolLoopSuite` 6 new),
`automation-infra`, `automation-surface`, `plugins-ai-http`, `plugin-testkit`, `plugin-api`, `util-plugins-model`,
`server` `AiTrafficSuite` (4 new) and `FirstPartyPluginsSuite`, `architecture`; `util-plugins-host` 13 suites, 88
tests (`SpiSurfaceSuite` on the new record); root `Test/compile`, the format check, the import conventions and
gitleaks.

Frozen answers matched: all **46 of 46** recorded requests of `traffic/ai.txt`, byte for byte but the host client's
own User-Agent and Accept-Encoding (the first §6 row of M9 S4), including the 9 later ones (markers, tool results,
`Tool not found`, the forced instruction, the last call without tools, master's echo of a tool input); every
`answer`, `raw answer`, `finish`, `tool call`, `usage`, `engine usage`, `call`, `served by` and `trace` line of the 46
sections; and of the `client:`/`engine:` lines all but twelve, each in `AiTrafficSuite` with next's words (§6, M9 S4b).
The switched-off provider's line is master's. Provider listing, model listing and doctor are proved through the real
plugins (a switched-off provider listed with its state; doctor naming why a model cannot run).

The `hello-ai` fixture, master's `AiProvidersSuite` cases on this path, staged rollback, targeted reload with
in-flight retention and the no-key-in-logs check are done in §11.2.

### 11.2 Third part: the third-party provider, reload, rollback and leaks (branch `m9-s4c`, 2026-12-19)

- **Edge** (owner decision 2026-12-19): `server → plugin-fixtures-hello-ai`, test scope only, like `media-trace`'s:
  `Architecture.testEdges`, pinned by `FixtureEdgesSuite`, listed in `design/modules.md`.
- **Fixture** `plugin-fixtures-hello-ai`: a scripted provider with no network, discovered through `ServiceLoader` like
  any installed plugin. It answers from its settings and calls a named tool once when it is offered. It refuses the
  model `broken` in its check and reports a plan limit for `limited`. It lists two models, answers doctor, and asks
  for an optional credential. A flag makes it a personal-plan provider. It is switched off by default, so the
  server's test class path lists it as Disabled (`FirstPartyPluginsSuite` counts 28).
- **Fix**: a plugin's `enabled` switch set through the environment arrives as text. The host refused it, and the
  plugin failed instead of being switched off. The switch now reads HOCON's boolean words
  (`PluginsConfigSuite` +1).
- **`AiProvidersSuite`** (server, 8 tests) runs through the real discovery, the host and `PluginModelClients`:
  - a third-party provider registers beside the first-party ones;
  - a reserved name (`local`, also while `ai-local` is switched off) or a malformed name is refused, and the
    plugin's staged contributions are rolled back;
  - providers switched off by settings or by the environment, and unknown ones, are refused by name, in master's
    words;
  - the provider's own check and the loopback rule apply;
  - a plugin's turns run in the host's loop: the tool runs, the answer is decoded, and each turn is counted;
  - its plan limit, models and doctor;
  - a targeted reload rebuilds only the plugin whose settings changed (`Rebuild.Only`, and the carried plugin does
    not register again), while a client in flight keeps its generation's provider;
  - a credential that does not resolve keeps the provider out; once given, doctor says so without showing it;
  - no key and no prompt appears in a plugin's log line, a problem or the generation's record.

Master's `AiProvidersSuite` cases left to their slices:
- the command-line runtimes (S5);
- the interceptors that see every turn: trace, budget, slots, the first-call probe (S6/S7, through `ToolLoop.Decider`
  and the runs);
- the rendered answer schema and reasoning options (S9–S11, with the answer records);
- billing and quota (S6).

S4's own evidence is complete. Still owned by other slices: S6/S7 call `ModelClients` and `ToolLoop` from model chains
and runs; S9–S11 render each role's answer schema from its record and own the four `PluginAiRunSuite.txt` blocks.

## 12. S5, first part: the runtime SPI, the commands grant and claude-code (branch `m9-s5`, 2026-12-19)

Stacked on `m9-s4c` (`7c26541de6`). The frozen answers are master's `ClaudeCodeSuite` and `CliProcessSuite` cases (its
recorded `claude -p` stream-json events, argument vectors and environments); nothing was recorded again, no real
`claude`, `codex` or `opencode` ran and no model was called. No user home was touched: generated trees and the step's
folders are scratch folders under `target/`.

- **Owner decision 2026-12-19, the `commands` grant**: a manifest lists settings keys whose values name an executable;
  the plugin runs exactly the program its own setting names, read at the call and resolved on PATH by the host. Recorded
  in `design/plugins.md` §2 beside `endpoints`.
- **util-process**: `Processes.streamed`, master's `CliProcess` at its owner: the server's environment with put and
  removed variables, a working folder from util.storage, the input on standard input, every output line seen as it
  arrives (a `Streamed.Watch` may stop the run), a bounded standard-error tail, and the owned process tree (its own
  process group through setsid or perl, every descendant seen while it ran) killed on overrun, a stop, the caller's
  interrupt, and when a grandchild keeps the output open after the program exited. **util-storage**: `Files.folder`, and
  a temporary folder mounted at its real path.
- **SPI generation 21** (not landed, so its record is written again): `AiRuntime` (an `AiProvider` whose `step` runs a
  whole agent step), the lent `AiRun` (scratch files, host-rendered `AiRun.Path`s, `launch` of the granted program),
  `Settings.entries`, and `AiFailure.LimitedUntil`, `UngrantedCommand`, `Unlaunched`, `Overran`. **Host**:
  `Grants.commands`, `guard.GrantedAiRun` (the scratch folder, the rendering, the grant, the bounds from the new
  `histmersion.plugin-host.runtimes` settings), `guard.AiCall.step`, the testkit's `PluginHarness.step` (public API
  recorded again deliberately). The model client port carries the new failures, worded by `ModelWording`.
- **plugins-ai-cli**: `ClaudeCodePlugin` registers `claude-code` from master's `agents.providers.claude-code.*`
  (first-party host paths; the reserved name owned by the host); it is a personal-plan provider unless
  `allow-non-loopback`, so the host refuses it beyond loopback as master did. Its bytecode is scanned: the entrypoint is
  in `PluginScan.firstPartyEntrypoints` and the part an E-PLUGINSCAN canary target (the build canary fails
  `plugins-ai-cli/compile` on a planted `java/io/File`; the real scan passes). Native metadata recorded.

Evidence, local, uncached `testOnly`: util-process `StreamedSuite` 9, `ServiceSuite` 7, `LaunchingProcessesSuite` 11;
util-storage 5 suites, 88; util-plugins-model, util-plugins-config, util-plugins-infra with `GrantedAiRunSuite` 4 new,
util-plugins-host (`SpiSurfaceSuite` on the new record), plugin-testkit, plugin-api, util-settings-config
(`SettingsContractSuite` with the four new settings), plugins-ai-http 53, plugins-ai-cli `ClaudeCodeSuite` 17 and
`ClaudeCodeKitSuite` 5 (the real plugin through the testkit's guard with a scripted executable: arguments, input,
environment, MCP configuration, an empty work folder, the generated agent launch, a missing and an unset command, an
overrun); server `FirstPartyPluginsSuite` 4, `AiProvidersSuite` 8, `AiTrafficSuite` 4, `PluginBootSuite` 2.

Frozen answers matched: of master's `ClaudeCodeSuite`, the argument (3), environment (2), MCP configuration, schema
marker and stream-json/result cases (9: trace and usage, last of two results, JSON as text, max turns, `jsonInText`,
the guard's abort, the usage limit with its reset time, denied tools and the MCP server, the served model) hold with
master's values; the probe argv and environment, the plan readings (`rate_limit_event`), the first-call tokens and the
pool-driven stop are S6's (plan quotas and probes). Of master's `CliProcessSuite`, all 7 cases hold, its process hooks
replaced by the watch and the caller's scope. Two §6 rows are proposed (M9 S5).

Not yet, with their part:

- S5b: `codex` (its generated CODEX_HOME, the profile, `--output-schema`, `-o`, the shared home lock and retention)
  and `opencode` (its generated config, isolation environment, the schema in the message) as plugins in
  `plugins-ai-cli`, with `CliClientsSuite` and `CodexHomeSuite`;
- S5c: the automation's step adapter, so a chain's `claude-code:`/`codex:`/`opencode:` model runs a step through
  `AiCall.step` (run grant, generated trees root, the server user's home and the runtime bounds from the composition),
  `ProbeRetrySuite`'s two claude-code blocks, and the JVM and native plugin/template smoke.

### 12.1 Codex, opencode and the step adapter (branch `m9-s5b`, 2026-12-19)

Stacked on `m9-s5` (`37bfaf8579`). No real `claude`, `codex` or `opencode` ran, no model was called, no user home was
touched (scripted executables and generated trees under `target/`), and nothing was recorded again.

- **plugins-ai-cli**: `CodexPlugin` registers `codex` (`codex exec --json -p <role> -m <model> --output-schema
  <scratch> --skip-git-repo-check -C <work> -o <scratch> -`, CODEX_HOME the generated `codex/home` or the folder
  `agents.providers.codex.home` names, the API keys removed unless `use-api-key`, the run token; the role's profile must
  be generated; the strict output schema; the `-o` file wins over the stream's last message; a personal-plan provider).
  `OpencodePlugin` registers `opencode` (`opencode run --agent <role> --format json -m <provider/model> --dir <work>`,
  the generated XDG and config folders, Claude Code's files and autoupdate off, the schema in the message; a model
  without its provider refused). Each runs exactly the program its own `command` setting names (the `commands` grant).
  Both entrypoints are in `PluginScan.firstPartyEntrypoints` and the host's built-in ownership list; their
  ServiceLoader entries are in the part's native metadata. The server discovers 31 plugins.
- **automation-model**: `StepClient` and `ModelStep` (role, known and built-in tools, the run's MCP grant, the quota
  URL); `ToolLoop.run(client, whole)` runs a `StepClient`'s step once and reads it as the loop's result.
  **automation-infra**: `PluginStepClient`, handed out by `PluginModelClients` for an `AiRuntime` provider, lending
  the step a `GrantedAiRun` (the plugin's grants and settings, the composition's launcher, generated trees, the server
  user's home and `histmersion.plugin-host.runtimes` bounds; refused by name without the bounds). **server**:
  `Composition.modelRuntimes`, built in `Serving`.

Evidence, local, uncached `testOnly`: plugins-ai-cli `CliClientsSuite` 7 (new), `ClaudeCodeSuite` 17,
`ClaudeCodeKitSuite` 5; automation-model `ToolLoopSuite` 8 (2 new); server `CliRuntimesSuite` 4 (new, the JVM smoke:
the three real plugins discovered as the server discovers them, one step each through the host's loop on a scripted
executable, the answer decoded), `AiProvidersSuite` 8, `AiTrafficSuite` 4, `FirstPartyPluginsSuite` 4,
`PluginBootSuite` 2; `architecture` 13 suites; root `Test/compile`, the format check, the import conventions.

Frozen answers matched: of master's `CliClientsSuite`, all 7 cases hold with master's values (codex's argument
vector, schema file in the strict form, CODEX_HOME, removed keys, run token, empty working folder, input, usage and
tool calls; its usage limit and missing profile; its prose answer passed to the validator; its loopback refusal;
opencode's argument vector, environment, schema in the message, fenced answer, usage and tool calls; its limit and
model shape; the fence and limit wording) but two assertions that are S6's: the ChatGPT pool read after a step and
the `chatgpt-plan` pool's name. Three §6 rows are proposed
(M9 S5).

Not yet, with their reason:

- master's `CodexHomeSuite`: done in §12.2 after the owner's decision.
- `ProbeRetrySuite`'s two claude-code blocks: they run through the probe operation and the step's retry with the
  validation's words, which do not exist yet (S6's probe, S7's retries); the step adapter they need is here.
- the native smoke: no operation runs a step yet (runs are S7), so a native binary has no surface to call it through.

### 12.2 The Codex home on the host and one strict schema (branch `m9-s5d`, 2026-12-19)

Stacked on `m9-s5b` (`03e4f2ea90`). No real `claude`, `codex`, `opencode` or `sqlite3` ran, no model was called, no
user home was touched (scratch homes under `target/`, scripted executables and a scripted `sqlite3`), and nothing was
recorded again.

- **Owner decision 2026-12-19, the Codex home is the host's**: retention is a host policy over the `CodexSessions`
  store; the plugin gets no SPI port or grant. `util.plugins.guard.HeldHomes` holds a store's shared lock for every
  `GrantedAiRun` launch whose rendered paths fall in it (the generated `codex/home` or the folder
  `agents.providers.codex.home` names). **automation-model** `CodexRetention` (master's pure rules: transcripts under
  `sessions/`/`archived_sessions/` older than `keep-sessions-days`, oldest first; the top-level `*.sqlite` files;
  a pass due once per `retention-every-hours`) and **automation-infra** `CodexHome`: after a command-line step, a due
  pass takes the home's exclusive lock without waiting (skipped while a run holds it, tried again after the next
  step), deletes the stale transcripts, prunes the emptied folders and vacuums each SQLite file with the configured
  `sqlite3` under its bounds; the server logs the pass. **automation-config** `CodexRetentionConfig`, live through the
  settings graph (`Composition.codexRetention`); the new `agents.providers.codex.vacuum-seconds` (§6).
- **Owner decision 2026-12-19, one strict schema**: `plugin.api.Json#strictSchema`, a pure value function, replaces
  `plugins-ai-cli`'s `OutputSchema.strict` and `plugins-ai-http`'s `SchemaJson.strict` (both deleted); third-party
  providers use the same copy. SPI generation 21's record is written again and gains only `Json.strictSchema`
  (`SpiSurfaceSuite` on it); `spi/README.md` says so.

Evidence, local, uncached `testOnly`: plugin-api `JsonSuite` 5 (2 new: the strict form of an awkward schema, its
idempotence, a boolean schema, a bare root); util-plugins-host `GrantedAiRunSuite` 5 (1 new: a launch inside a held
home holds its shared lock, one outside leaves it free), `SpiSurfaceSuite` 2; automation-model `CodexRetentionSuite`
2 (new); automation-config `CodexRetentionConfigSuite` 2 (new); automation-infra `CodexHomeSuite` 4 (new),
`ToolLoopSuite` 8; util-settings-config 11 suites (`SettingsContractSuite` 9 with the new key); plugins-ai-http 53;
plugins-ai-cli `CliClientsSuite` 7, `ClaudeCodeSuite` 17, `ClaudeCodeKitSuite` 5; plugin-testkit 5 suites; server
`CliRuntimesSuite` 5 (1 new: after a real codex plugin step the host deletes the old transcript and its emptied
folder, keeps the recent one and vacuums the home's SQLite file).

Frozen answers matched: of master's `CodexHomeSuite`, all 3 cases hold with master's values (two of three transcripts
of 100 bytes deleted, 200 bytes freed, the emptied month folder gone, `archived_sessions/` kept, `auth.json` and
`extractor.config.toml` untouched, `sqlite3 <file> VACUUM;` for `state_5.sqlite` then `thread_history_1.sqlite`, the
summary `2 transcripts deleted`; nothing done while a run holds the home, two deleted after; nothing with
`keep-sessions-days = 0` and the vacuum off, two failures for two failing vacuums, a missing home skipped), the
holder a shared lock on the same thread where master used a second thread. Of master's `CodexRetentionSuite`, the
two rule cases hold; its third (the defaults and About's shrink hint) is `SettingsContractSuite`'s snapshot and the
storage oracle. Of master's `AnswerSchemasSuite`, nothing moves here: next's strict form is the one S4 and S5 already
pin through `RecordedRequestsSuite` and `CliClientsSuite`. Two §6 rows are proposed (M9 S5).

The native smoke stays S7's: no operation, REST, MCP or CLI, runs a model step before runs exist, so a native binary
has no surface to drive a scripted step through; the step path's native reachability is checked when S7's run
operation lands.

## 13. S6, first part: the spending algebra (branch `m9-s6`, 2026-12-19)

Stacked on `m9-s5d` (`9ba18f05f8`). No provider was called, no runtime ran, no user home was touched and nothing was
recorded again. Owner decision Q2 (reserve before each call) is built in; its §6 row is marked decided.

- **automation-verified** (`domain.automation.verified.spending`, the area's first verified part): `Tally` (cap,
  settled, reserved) with `reserving`, `settling`, `expiring` and `available`. Stainless proves every condition: an
  admitted bound keeps settled + reserved within the cap and lowers the available amount by exactly the bound; a
  refused one (no positive bound, or one that does not fit) changes nothing; settling an actual use within its bound
  keeps the tally within the cap and gives back exactly the bound less the use; an aged-out spend never breaks the
  cap; the available amount is never negative.
- **automation-model** (`domain.automation.models`):
  - `Admissions`, the process-wide gate over `Tally`: a call claims a bound on every applicable cap and is admitted
    on all or none (claims on one cap summed); a call with no defensible bound is refused (`Unbounded`); settling
    records the actual use (an unknown use counts the whole bound, an overrun is recorded in full and named), releases
    the rest and is idempotent; caps are reconfigurable; settled history read at start counts. One atomic reference
    updated by compare-and-set; a reservation lives in memory (§6).
  - `Window` (rolling, UTC calendar day and month), `Spend`, `Limit` with its state, verdict and headroom, `Allowance`
    and its targets, `Price` and `Billing` (a free metered model is not paid), `Measure` with whole-unit rounding up,
    `Chain` and its pure choice (master's grouping of passed models; a paid model after a spent plan only with the
    role's fallthrough), `Misread` for the settings grammar, `ModelRef.Wire`.

Evidence, local, uncached `testOnly`: automation-verified `TallyLawSuite` 5 (5,000 cases each); automation-model
`AdmissionsLawSuite` 10 (eight concurrent reservers and an observer over 60 generated plans of 40 calls each: no
observed state ever holds more than a cap, every reservation settles to zero held; settle-then-release gives back
exactly the unused bound; a refused claim holds nothing; unbounded calls refused; idempotent settling; overruns;
summed claims; a day cap freeing at midnight; a release before dispatch; history), `WindowLawSuite` 7 (a spend counts
exactly from its time until it is freed; frees on the next UTC midnight or month start, across leap days and the
year's end; never counts again; text round trip), `ChainLawSuite` 6 (the pick equals a reference walk; with
fallthrough the first usable model; every earlier model passed once in master's order; the choice is stable and
ignores models after the pick; the earliest reset and held pools), `AllowanceSuite` 10 (master's `ModelChainsSuite`
cases for limits, allowances, limit states, freesAt, verdict, headroom and the 99 % reserve; prices; USD rounding
law). Stainless: automation-verified 347 conditions valid. `architecture` 13 suites; root `Test/compile`; the format
check and import conventions.

Frozen answers: none of S6's oracle sections is matched yet. `ModelChainRunSuite`, `PlanQuotaRunSuite` and
`PlanRefreshRunSuite` run whole agent runs (S7's lifecycle; §2.1 assigns their blocks to S9), and
`ProbeRetrySuite`'s two S6 blocks need the probe operation. Master's pure `ModelChainsSuite` cases above are the
parity this part shows.

Not yet, with their part:

- S6b: the model settings service twins over `agent_role_chains`, `agent_role_fallthrough` and `agent_allowances`
  (saved over config, reset to config), the settings readers (`agents.roles`, `agents.prices`, `agents.allowances`,
  `agents.budgets`, `agents.quota.fallthrough`), the turn's bound and the gate around every `ModelClient` turn and
  command-line step, the spends read back at start, and the shared contract suites on both twins.
- S6c: plan pools (`claude-plan`, `chatgpt-plan`), readings (the newest per window wins), floors, holds, refusals,
  refresh with single flight and fake clocks, the cool-down a plan's limit sets, and the ChatGPT pool read after a
  step.
- S6d: the wire and surface (models, reset, allowance, quota, hold, floors, fallthrough, refresh, guard, doctor and
  probe) on REST, MCP and CLI, with their Markdown.

### 13.1 Second part: the settings twins and the gate around a turn (branch `m9-s6b`, 2026-12-19)

Stacked on `m9-s6` (`a5d6c982d4`). No provider was called and nothing was recorded again.

- **automation-model**: `ModelSettings`, what is saved and what is in effect for a role or a target with its source
  (saved over config; config's allowances first, the saved ones after, as master listed them); `ModelSettingsService`
  with its `Implementation` and `InMemory`; `ModelSettings.Fallthrough`, master's comma list of roles.
  `ReservingClient`, a `ModelClient` that reserves a turn's bound on the caps it is given before the call, refuses the
  call unasked when one does not fit, and settles the reported use after it (a failed call without usage and a thrown
  one settle the whole bound). The bound: the UTF-8 bytes sent plus a fixed overhead, plus the call's max tokens; in
  USD the input at the dearest input rate. `ModelTurn.Request.sent`, the bytes a request sends.
- **automation-infra**: `PostgresModelSettingsRepository` over `agent_role_chains`, `agent_role_fallthrough` and
  `agent_allowances` (queries ordered with `COLLATE "C"`), `stored.StoredLimit` for master's `limits` JSON; a stored
  allowance whose target or limits no longer read is kept as unreadable, so it blocks what it covers.
- **automation-config**: `ModelSettingsConfig`, `agents.roles`, `agents.prices`, `agents.allowances` and
  `agents.quota.fallthrough` into `ModelSettings.Defaults`.

Evidence, local, uncached `testOnly`: server `InMemoryModelSettingsSuite` 5 and `PostgresModelSettingsSuite` 6 (the
shared `ModelSettingsServiceContract` on both twins, plus master's stored shapes on Postgres), automation-config
`ModelSettingsConfigSuite` 2, automation-model `ReservingClientSuite` 5 (two laws: the bound's arithmetic over
generated prompts; a provider within its bound never settles more than was reserved), `ToolLoopSuite` 8.

Not yet, with their part (S6c): which caps a call claims (the run's tokens and USD from S7's runs, `daily-usd`,
`monthly-usd`, every allowance limit covering the model) and the composition that wraps every client in
`ReservingClient`; the overhead's setting; the spends read back from `agent_steps` at start; the pick over the chain
with each model's standing; a command-line runtime's step, which has no provider-enforceable bound (§6, question to
the owner); then plan pools, readings and refresh, and the surface (S6d).

### 13.2 Third part: the caps a call claims, plan pools and refresh (branch `m9-s6c`, 2026-12-20)

Stacked on `m9-s6b` (`7fdfe88612`). No provider was called, no runtime ran, no user home was touched and nothing was
recorded again. The owner's decisions of 2026-12-20 are built in: a plan model claims no token or USD cap (§6,
decided), and the per-call overhead is the setting `agents.budgets.call-overhead-tokens` (§6, decided).

- **automation-model**: `Spending` (the caps in effect and which of them a call claims: `daily-usd`, `monthly-usd`,
  each allowance limit covering the model less its reserve, the run's tokens and USD; a plan model none; a metered
  command-line step refused; the spends read back mapped onto the caps), `Budgets`, `PlanPool` with the logins,
  `ReservingClients` (every client the composition hands out reserves first), `Admissions.include`/`exclude` for a
  run's caps and `frees`; `PlanReading`, `PlanFloors`, `PlanStanding` (window states, the verdict, the refresh need),
  `PlanPoolService` with its `InMemory`; `PlanRefresh` (the decision, single flight with the leader's re-check, the
  throttle, the cool-down a plan's limit sets, the ChatGPT read after a step); `ModelPicker` (each model's standing,
  then the chain's choice); `FirstCallClient`. **util.runtime**: `SingleFlight`.
- **automation-infra**: `PostgresSpendHistory` (the model steps since the earliest window, totally ordered),
  `PostgresPlanPoolRepository` over `plan_pools`, `plan_quota_readings` (newest per window wins in SQL by the same
  total order) and `plan_quota_refreshes`. **automation-config**: `SpendingConfig`. **server**: `ModelSpending`; the
  composition wraps `PluginModelClients` in `ReservingClients`, and the server reads the spends back at start (a read
  failure stops the start).
- **plugins/ai-cli**: master's probe argv and environment on `ClaudeCodeRuntime`.

Evidence, local, uncached `testOnly`: automation-model `SpendingLawSuite` 8 (plan models claim nothing, metered steps
refused, every covering limit claimed once, caps never above the limit less its reserve, history mapping, a run's caps
across reconfigures, the composition's gate refusing a call past the day's cap before the provider is asked),
`PlanStandingLawSuite` 8 (newest per window in any order, an older observation never changes the verdict,
order-insensitive verdict, holds and active refusals block whatever the readings, floors monotone, the refresh need,
floors' text round trip, master's floor lookup), `PlanRefreshLawSuite` 7 (single flight over 2–16 concurrent picks in
400 trials: one reading and every pick sees it; at most one run of a key in flight and every waiter takes a leader's
answer; no reading read first; a failed read retried only after stale-minutes on a fake clock; a stale reading
refreshed, a fresh one below its floor not; no login, a hold or refresh off read nothing; a plan's limit blocks until
its reset and a reading since lifts it; the ChatGPT read after a step throttled by poll-seconds), `ModelPickerSuite` 6
(an unpriced plan model is ready; a plan below its floor never falls through without consent; with fallthrough the paid
key, a free local model regardless; a held pool named; an unpriced metered model passed unready; a spent day cap frees
at the next UTC midnight; the consent law over generated chains), `FirstCallClientSuite` 1, and every earlier suite of
the module; automation-config `SpendingConfigSuite` 1; util-settings-config `SettingsContractSuite` 9; server
`InMemoryPlanPoolSuite` 4 and `PostgresPlanPoolSuite` 4 (one `PlanPoolServiceContract`), `PostgresSpendHistorySuite`
1; plugins-ai-cli `ClaudeCodeSuite` 18.

Frozen answers: master's pure cases above; `PlanQuotaRunSuite`, `PlanRefreshRunSuite` and `ModelChainRunSuite` run
whole runs (S9). Not yet:

- the production reader of a pool. Master ran `claude -p` (the probe) and `codex app-server` from the server; here
  processes run only inside the runtime plugins (S5's commands grant), and the AI SPI has no call that returns a plan's
  windows. The probe's argv and environment are in the plugin; reading its `rate_limit_event` and the app-server's
  rate limits needs an SPI addition (a question to the owner).
- S6d: the surface, with `PlanRefresh` and `ModelPicker` wired into the composition.

### 13.3 Fourth part: the surface (branch `m9-s6d`, 2026-12-20)

Stacked on `m9-s6c`. `ModelOperations` (automation-wire, `api.automation.models`, with `ModelsInfo` and `QuotaInfo`)
declares nine operations over one `ModelControllers` (automation-surface), so the REST route, the MCP tool and the CLI
command of each bind the same method: `agent_models` and `set_agent_models` on REST, MCP and CLI; `reset_agent_models`,
`set_agent_allowance`, `reset_agent_allowance`, `agent_quota`, `set_agent_quota`, `set_agent_fallthrough` and
`refresh_agent_quota` on REST and CLI. The views never take a reading (`ModelPicker.view`). The composition builds
`PlanRefresh` over `PostgresPlanPoolRepository` with the live `agents.quota` settings (automation-config `PlanConfig`)
and `PlanRefresh.Reader.none`. The problems have their words (`ModelWording`) and answers (`ServerAnswers`).

Evidence, local, uncached `testOnly`: automation-surface `ModelControllersSuite` 5 (config's chain with each standing and
the active model; a saved chain decides and reset goes back; bad models and roles refused; allowances saved, refused and
dropped; hold, floors and fallthrough; refresh recorded and counted), automation-config `PlanConfigSuite` 2,
automation-model `ModelPickerSuite` 6 and `PlanRefreshLawSuite` 7 again, server `McpContractSuite` 2 (the two restored
tools named) and `OpenApiContractSuite` 3, cli `CliHelpSnapshotSuite` 9 (the family's nine commands and their usage;
`agent models set` puts `{"models": [...]}`).

S6's acceptance row is not met yet: `agent doctor`, `agent probe` and the quota guard are not served (§6, open), a
pool's production reader needs an SPI addition, and the whole-run blocks of `ModelChainRunSuite`, `PlanQuotaRunSuite`
and `PlanRefreshRunSuite` are S9's.

### 13.4 Fifth part: the plugins read the pools; doctor and probe (branch `m9-s6e`, 2026-12-20)

Stacked on `m9-s6d` (`6b9754da00`). No real `claude` or `codex` ran, nothing paid was called, no user home was touched
and nothing was recorded again. The owner's decisions of 2026-12-20 are built in: plan readings come from a new plugin
call (SPI generation 22); doctor and probe finish here, and the quota guard moves to S7 with the run-token route (the
coordinator's scope decision); S6's proposed §6 rows are accepted in bulk.

- **plugin-api** (SPI generation 22): `AiRuntime.plan(request, run)` returns `AiRuntime.Plan` (the usage windows, the
  provider's refusal of ordinary use, the plan's kind), asked with `AiRuntime.Plan.Request` (the probe turn's model and
  output tokens, the read's time); the default answer is `Unsupported`. `spi/22/plugin-api-api.txt` is recorded beside
  21's, which is unchanged; `spi/README.md` describes the generation. **util-plugins**: `AiCall.plan` lends the read
  through the guard and refuses a window with no limit or kind or a percent that is negative or not a number;
  `ProviderCalled.Ai.Plan`. **plugin-testkit**: `PluginHarness.plan`, its public API recorded again.
- **plugins/ai-cli**: `ClaudeCodeRuntime.plan` runs master's `claude -p` probe (the argv and environment S6c put on
  the runtime) through the `commands` grant and `GrantedAiRun`, and reads every `rate_limit_event` window
  (`ClaudeRateLimit`, master's `claudeReadings`), or the plan's usage limit as the `usage_limit` window; a probe with
  neither is a failure naming its exit and what it said. `CodexRuntime.plan` sends master's three app-server lines
  (`initialize`, `initialized`, `account/rateLimits/read`) on the runs' `CODEX_HOME` with no API key, and reads the
  answer (`CodexRateLimits`, master's `codexReadings`).
- **automation-infra**: `PluginPlanReader`, the production `PlanRefresh.Reader` (claude-plan through `claude-code`,
  chatgpt-plan through `codex`, over `PluginModelClients.plan`), replacing `Reader.none` in the composition.
  **automation-config**: `PlanConfig.probe` (`agents.quota.claude-plan.probe-*`, `agents.doctor-timeout-seconds`, at
  least five seconds each, as master's) and `StepConfig` (`agents.step.*`, with the new
  `agents.step.probe-answer-chars`).
- **automation-wire/surface**: `agent_doctor` (`GET /api/agents/doctor?offline=`) and `agent_probe`
  (`POST /api/agents/probe`) in `ModelOperations`, on REST, MCP and CLI, both bound to `ProviderControllers`
  (`DoctorInfo`, `ProbeInfo` with their Markdown; problems worded in `ModelWording`, answered by `ServerAnswers`). The
  probe is master's: the probe role's chain or the asked model through `ModelPicker`, the bundled probe definition as
  the system prompt (`ProbeSubjects`), only `get_source` (`ProbeTools`), master's answer schema through `ToolLoop`,
  retried with master's wording up to `agents.step.max-retries` times while the title or year is empty, usage summed,
  the answer checked against the record.

Evidence, local, uncached `testOnly`: plugins-ai-cli `PlanReadSuite` 9 (master's recorded `rate_limit_event` and
2026-10-05 app-server answer through the fake executable: argv, stdin, environment, readings, refusal, plan kind; the
usage limit with and without its reset; a probe and an app-server with no reading; two round-trip laws over 500
generated plans each: a `rate_limit_event`'s windows and an app-server read's buckets read back exactly as written) and
the earlier `ClaudeCodeSuite` 18, `ClaudeCodeKitSuite` 5, `CliClientsSuite` 7; util-plugins-host `SpiSurfaceSuite` 3
(generation 22 matches the compiled API and keeps every signature of 21), `AiPlanGuardSuite` 3 (a law over 1,000 sound
reads; invalid percents and names refused), `GrantedAiRunSuite` 5, `GrantedAiHttpSuite` 5; automation-infra
`PluginPlanReaderSuite` 6 (a law over 300 generated plans: stored and read back as the same readings, every field kept;
the cool-down for a refused window; the login; what each pool asks; single flight with the plugin reader over 2–16
concurrent picks in 60 trials, one plugin read; a failed read recorded with nothing stored); automation-config
`PlanConfigSuite` 3, `StepConfigSuite` 1 and the module's other suites; util-settings-config `SettingsContractSuite` 9;
automation-surface `ProviderControllersSuite` 4 (`ProbeRetrySuite`'s two S6 blocks; the law that the probe asks at most
1 + max-retries times and stops at the first sound answer, over 200 generated cases; the doctor online and offline) and
`ModelControllersSuite` 5; automation-model `ToolLoopSuite` 8, `ModelPickerSuite` 6, `PlanRefreshLawSuite` 7; server
`McpContractSuite` 2, `OpenApiContractSuite` 3, `McpSuite` 9, `AgentMcpSuite` 6; cli `CliHelpSnapshotSuite` 9.
`architecture` 13 suites; root `Test/compile`; the format check and import conventions. Native: CI-proved.

Frozen answers: none newly matched. `ProbeRetrySuite`'s two S6 blocks freeze only the fixture's source row; their
behaviour is ported as `ProviderControllersSuite` cases, and the ledger credits a run block only through the run
replay (`AutomationLedgerSuite` keeps every section `notYet`). The whole-run blocks stay S9's.

## 14. S7, first part: plan reads as master's, lifecycle tables and lease tenures (branch `m9-s7`, 2026-12-20)

Stacked on `m9-s6e` (`a5238333f6`). No real `claude` or `codex` ran, nothing paid was called, no user home was touched
and nothing was recorded again. Owner decisions built in: Q3 (fence and stop) for the lease, Q1 unchanged.

- **S6e's two differences from master, fixed** (SPI generation 23, generation 22's record unchanged):
  `AiRun.converse` holds a program's input open until a line answers, it exits or its time runs out, then stops it
  and closes the input (`Streamed.Closing.AtEnd` in the launcher); the Codex runtime's plan read uses it, as master's
  `readCodex` did. `AiRuntime.login` runs master's `claude auth status` (its environment, its three answers and its
  words) or looks `auth.json` up in a generated Codex home; `PluginPlanReader` asks it at most once per
  `poll-seconds` before a read, so a pool's login is present or missing rather than unknown, and a missing one skips
  the read (`PlanRefresh.Skip.NoLogin`). The testkit lends it as `PluginHarness.login`.
- **automation-verified** (`domain.automation.verified.lifecycle`): `RunPhase` (master's `Run.State.next` table),
  `StepPhase` (pending → done | failed, failed → pending; attempts count up; at most 1 + max-retries tries),
  `Replay` (a checkpoint is reused only when it finished, has the asked name and reads back; a finished one of
  another name or unreadable is refused), `Tenure` (a lease's holder, fence and expiry: renew keeps the fence, a
  takeover or a new tenure after expiry raises it; at most one holder and fence acts at any time; a takeover and an
  expiry fence the old tenure). Stainless: automation-verified 493 conditions valid (S6's 347 and these).
- **automation-model** (`domain.automation.agents`): `RunState` and `StepState` (wire words, compare-and-set moves over
  the verified tables), `Checkpoint` (sequence numbers reserved in program order, the replay verdict),
  `Lease` and `LeaseService` (claim, takeover for a restore, holder, release, and `fenced`, which runs a publication
  only while the publisher's tenure is live, in the same transaction) with `InMemory`; **automation-infra**
  `PostgresLeaseRepository` over the adopted `agent_leases` table (the row locked for update to claim, for share to
  publish; the fence carried in `owner`, §6).

Evidence, local, uncached `testOnly`: automation-model `LifecycleLawSuite` 9 (the run table equals master's edge for
edge; terminal states have no exit and every state is reachable from queued; compare-and-set only along an allowed
edge from the expected state; wire round trips; steps finish once; attempts over 2,000 generated retry settings;
replay over 5,000 generated checkpoints; a checkpointed step resumed after a crash at any of 500 generated points
gives the same results with every step run exactly once; parallel numbering over 500 cases); server
`InMemoryLeaseSuite` 7 and `PostgresLeaseSuite` 7, one `LeaseServiceContract` (first tenure, renewal, another owner
waiting; Q3 expiry with takeover: the old holder's writes fenced and the loss seen; the same owner's new tenure;
release; a restore's takeover; 2–16 owners claiming at once, exactly one takes; the law over 2,000 (in memory) and
300 (Postgres) generated two-holder steps on a fake clock: at most one publishes, and only the newest tenure);
util-process-infra `StreamedSuite` 11 (an input held to the end stays open until the answer, then the program is
stopped; closed when the program overruns); plugins-ai-cli `PlanReadSuite` 12 (the Codex read through a scripted
app-server that answers only while its input is open and records that it was, stopped within the bound; master's
`claude auth status` answers through the fake CLI; the Codex login file), `ClaudeCodeSuite` 18, `ClaudeCodeKitSuite` 5,
`CliClientsSuite` 7; util-plugins-infra `SpiSurfaceSuite` 4 (23 keeps every signature of 22 and adds the two calls),
`AiPlanGuardSuite`, `GrantedAiRunSuite`; automation-infra `PluginPlanReaderSuite` 8 (the login cache on a moving
clock; a missing login skips the read, an unreadable one reads). `architecture` 13 suites; root `Test/compile`; the
format check and import conventions.

Frozen answers: none newly matched; the run replays that credit S7's sections come with the run service (later
parts). Still S7's: `RunService` and its contract, the checkpointed code/model/parallel steps with the trace,
attempts, retries that feed back the validation's words and the dry-run gate, the engine, worker, generation and
watchdog over the jobs owner port, the lease keeper that stops owned work within a grace and reconciles a new tenure
before resuming (Q3's process half), the run token's issue (`LentTools.readable`, `grace.after(step limit)`) and
revocation, the quota guard `POST /api/agents/quota/claude`, the Codex retention pass as a supervised background job,
the run surfaces, and the native smoke (CI-proved).

## 15. S14: the isolated TACIT sidecar experiment (branch `m9-s14`, 2026-12-22)

The [S14 report](s14-tacit-report.md) records local evidence from standalone
[`rewrite/spikes/tacit/`](../spikes/tacit/README.md), starting at `next-base`,
`7f25bc37b0`. Code commits: `e5c9e38321` (pinned build, safe read interface, generated
role/starter policy and its tests), `b3a2535dda` (stdio supervisor, refusal/lifecycle
probes and measurements). No production part, edge, dependency, enforcement change,
stored schema or runtime registration was added. No oracle answer was re-recorded
or newly credited.

Unmodified TACIT 0.2.3 (`9b036bcd25915ac26b684413b2a61b3c133963f6`), with its pinned
Scala nightly, executes a synthetic Histmersion `LibraryRead` interface compiled in
safe mode without a new trust annotation. Policy generation intersects the fixture
role's tools with the starter's declared permissions; three tests cover all 32
subsets and malformed declarations. Both allowed source projections succeed before
and after 18 refusal probes: filesystem/exec/network scopes, direct and aliased JDK
effects, forged constructors/subclasses, widened role/scope, escaped grants/closures,
hidden policy access and reconfiguration. The policy's filesystem, command and
network outer bounds are empty.

Local measurements on shared arm64 macOS, with a 768 MiB maximum JVM heap:

- Three fresh timing trials: median JVM-to-first-read 4,445.863 ms, maximum
  6,897.608 ms; six additional warm-session creations median 303.525 ms; 24 warm
  reads median 54.219 ms, p95 142.017 ms. These tiny synthetic reads prove no
  restored-density interactive budget.
- Twelve independent processes with zero through three sessions: first session's
  marginal peak about 221–250 MiB; further sessions about 29–52 MiB each. Timing
  trials peak at 518,256 KiB (506.109 MiB) RSS. These are kernel lifetime peaks,
  not retained heap or proof that session deletion reclaims memory promptly.
- The 1,500 ms internal timeout answers in 1,506.366 ms, but the next expression
  also times out: that session is unusable in the observed probe. In-band MCP
  cancellation gives no reply during one second; the parent stops the child in
  21.254 ms, and a parent deadline stops it in 24.525 ms. A SIGSTOPped JVM forces
  SIGKILL after the 500 ms grace (517.344 ms total). Every child is reaped, reader
  joined and temporary directory removed; normal session deletion and EOF also pass.

Stable Scala 3.10.1 compiles and assembles both jars, but `create_repl_session`
exits 1 with `NoClassDefFoundError: dotty/tools/repl/StopRepl`. Stable runtime
compatibility is unproved. Upstream also omits MCP `isError` on runtime policy
exceptions; the refusal evidence records the original denial text rather than
claiming successful outcome signaling. Neither defect was worked around.

Validation: standalone compile/test/bundle on nightly and stable (three actual
policy tests); the complete nightly measurement/probe run; root
`architecture/testOnly *`, 13 suites with none cached; the format check and its
canary; import conventions (one added Scala source, no changes needed). The stable
runtime probe fails as above. No native image was built locally.

**Open:** the report's CI-only native-server → JVM-sidecar proof recipe, actual
owner-service/run-token callbacks, production registry equality and permission
revocation/generation fencing. The fixture uses synthetic immutable projections
and builds policy into its library jar, not a production policy distributor.
Recommendation: retain the spike until stable-runtime, failure-signaling,
termination, memory-admission and integration evidence is adequate. D18's adoption
decision remains with the owner after cut-over; this ledger records no adoption.
### 14.1 S7 continuation, blocked (branch `m9-s7b`, 2026-12-21)

This continuation is **not S7 acceptance**. It starts at `695f970807`. No paid call, real AI command-line runtime,
user home, native-image build, schema change, enforcement change or oracle re-record was used. No new frozen answer
is credited; the ledger remains unchanged.

The following implementation is present, in separate logical parts:

Signed implementation commits, in order (no push): `303aba1720` scoped cancellation; `0790d1db69` jobs owner/run
lifecycle; `8e184db174` checkpoint execution; `e9c303a96d` engine/keeper models; `45252b8f39` durable rows, shared
contracts and the `DurableWorker` adapter; `7a0aaa61bc` token bracket; `d182eab04e` retention and its migration §6
row; `50bb0678e4` quota-report preparation. The acceptance ledger is a separate documentation commit.
`b15ec15395` fixes the new token/quota tests' newtype construction and captured field declaration.

| part | files relative to their Scala package roots | evidence and limits |
|---|---|---|
| scoped cancellation | util-runtime-model `OwnedWork`, `OwnedWorkSuite` | 2 tests passed: an interrupt waits for cleanup within the grace; an already completed work item retains its result |
| run lifecycle foundation | util-jobs-model `RunJobs`; util-jobs-infra `PostgresRunJobRepository`, `stored/RunJobRow`; automation-model `agents/RunService`; server tests `RunServiceContract`, `InMemoryRunSuite`, `PostgresRunSuite` | separate run rows over the jobs owner port, fenced admission/CAS/reconciliation, immutable dry mode, total creation-time/id order; the shared contract is present but its server compilation is blocked below |
| checkpoint execution foundation | automation-model `agents/Checkpoint`, `RunSteps`, `StepAttempt`, `StepJournal`, `RunStepsSuite` | 6 tests passed: replay across 40 crash cut points, validation words fed to a retry, dry writes recorded and replayed, rollback before a checkpoint, deterministic parallel numbering, refusal of a renamed checkpoint |
| engine and lease keeper foundation | automation-model `agents/Engine`, `EngineSuite`, `Lease`, `LeaseKeeperSuite` | 2 model tests passed: queued/running/done execution once, and two fake holders with reconciliation before resume and a stop receiving the configured grace; this is not the required two-holder process proof; production generation/watchdog wiring is unfinished |
| durable attempts, trace and worker adapter | automation-infra `agents/DurableWorker`, `PostgresStepRepository`, `agents/stored/AttemptRow`, `TraceRow`; server tests `StepJournalContract`, `InMemoryStepSuite`, `PostgresStepSuite` | append an attempt and its ordered trace together, reject replacement of a completed checkpoint and late fenced results; the worker adapter is not wired; infrastructure compilation is blocked, so no database/twin or process claim is made |
| token issue bracket | automation-model `agents/RunToken`; automation-surface `agents/StepTokens`, `RunTokensClockSuite` | 2 tests passed: issue through `LentTools.readable`, grace after the step limit, revoke on normal and exceptional exit; the bracket is not wired into production run execution |
| background retention | automation-infra `models/CodexHome`, `PluginStepClient`, `CodexHomeSuite`; server `Composition` | move the pass from the step callback into the server's supervised scope, retaining the home lock and retry of a busy home; the touched suite is blocked before execution |
| quota report preparation | automation-wire `models/QuotaGuardInfo`, `QuotaGuardOperations`; automation-surface `models/QuotaGuardControllers`, `QuotaGuardControllersSuite`; operations `registry/Gated`, `Registry` | 4 controller tests passed: a token reports without human credentials, a floor or hold stops the session, a revoked token and a read-only person write nothing; not registered as a live route, no HTTP/generation contract or reference-page credit |

The blocking dependency is Magnum 2.0.0's `DbCodec` derivation under separation checking. Both new stored records
fail at `derives DbCodec`, in upstream `DbCodec.scala:729`:

```text
Found:    (iArrays : Seq[IArray[Int]])
Required: Seq[Array[? <: Int]^{any.rd}]
```

The same expansion also fails at `DbCodec.scala:633` with `Found: IArray[Int]^{any}`, `Required: IArray[Int]`
(`capability any cannot flow into capture set {}`). Both stored rows report both diagnostics.

The build already records that upstream defect for other parts in `SeparationChecking.deferred`; this lane adds
no exemption, changes no checker flag, and substitutes no handwritten codec. Continuing requires the upstream
derivation fix and its reproducible dependency update, with any build pin change in an enforcement-only commit.
That is not a request to loosen the rule.

Final verification of this continuation:

| check | result |
|---|---|
| `util-runtime-model/testOnly *OwnedWorkSuite` | 2 passed |
| `automation-model/testOnly *RunStepsSuite *LeaseKeeperSuite *EngineSuite *LifecycleLawSuite *RunTokensSuite` | 25 passed in 5 suites |
| `util-jobs-infra/testOnly *InMemoryJobServiceSuite *PostgresJobServiceSuite` | 36 passed, 18 per twin; PostgreSQL on the test cluster at port 55473 |
| `automation-surface/testOnly *RunTokensClockSuite *QuotaGuardControllersSuite` | 6 passed |
| `automation-infra/testOnly *CodexHomeSuite` | failed infrastructure compilation at the four Magnum diagnostics above; no tests executed |
| `server/testOnly *InMemoryRunSuite *PostgresRunSuite *InMemoryStepSuite *PostgresStepSuite` | failed infrastructure compilation at those diagnostics; no tests executed |
| `architecture/testOnly *` | failed infrastructure compilation at those diagnostics; no architecture suite executed |
| root `Test/compile` | failed infrastructure compilation at those diagnostics |
| format check and import conventions | passed; 38 changed Scala files inspected by the import audit |
| `gitleaks git --log-opts="origin/next..HEAD"` | no leaks found |

Thus 69 tests passed; the missing store/process/surface evidence is not replaced by those regression counts. The
native scripted-step smoke is still unimplemented, not CI-proved. No contract snapshot or frozen answer was
re-recorded, and no new frozen run section is matched.

Still unfinished even after that prerequisite: full adopted run metadata and former-problem golden reads; canonical
JSON round trips on both twins; recording failed code attempts; the real model-client/trace adapter and retry
continuation laws; production worker/generation/watchdog/reload/restore wiring and bounded process cancellation
with two holders; run-token integration and revocation on ownership loss; registering and testing the quota route;
the run REST/MCP/CLI controllers, contracts and reference pages; recorded run replay, latency evidence and the native
scripted-step smoke. The existing accepted Q3 difference remains the migration row in §6; this blocked foundation
establishes no additional parity difference or acceptance claim.

### 14.2 S7 codec blocker reduced (branch `m9-s7b`, 2026-12-21)

Investigation starting at `1a7ede7b30`, following the owner's instruction to compare working rows, reduce
the trigger and use the upstream-only fallback if row restructuring cannot retain clean derivation.
No production code, library, schema, enforcement or checker setting changed. No S7 acceptance or new
frozen-answer match is claimed. The issue draft and self-contained reproduction are in the shared lane
notes as `magnum-cc-codec.md`; the owner files the issue.

The smallest failing product is `final case class Empty() derives DbCodec`, with only Magnum's
`DbCodec` imported. A public one-field `Int` row also fails. Both use Scala `3.10.2-RC2`, Magnum
`2.0.0` and the capture- and separation-checking flags, independently of Histmersion's compiler plugin.
Thus a newtype, an optional newtype, private visibility, field count, an explicit companion or a
file-local language import is not needed to trigger the error. Independently compiled probes confirm
that a package-private `Option[Int]` row with a companion given, and a row containing a precompiled
`(Int, Int)` tuple, fail identically. Splitting the record into derived products retains the failing
expansion in the inner and outer products.

The apparently working deriving rows use different checker settings: all application-source
`derives DbCodec` rows outside automation-infra found in this investigation belong to personal-infra,
util-identity-infra or util-jobs-infra. Each part already has a `SeparationChecking.deferred` entry for
this Magnum failure. In particular, jobs' package-private nine-field `RunJobRow` and public
fourteen-field `JobRow` (optional newtype and companion) are not counterexamples under the same flags.
Library-infra's `stored/AttemptRow` has no derived row codec on this head: its repository queries a
nested tuple of precompiled arity-four codecs and maps it with `fromTuple`. That would avoid derivation,
rather than make either automation row derive cleanly as required.

Magnum's product macro always terminates `buildColsExpr` by concatenating a `Seq[IArray[Int]]` and
assigns that result to the generated capture-free `cols: IArray[Int]`. Every reduced product reports:

```text
Found:    (iArrays : Seq[IArray[Int]])
Required: Seq[Array[? <: Int]^{any.rd}]
Inline stack trace: DbCodec.scala:729

Found:    IArray[Int]^{any}
Required: IArray[Int]
Note that capability `any` cannot flow into capture set {}.
Inline stack trace: DbCodec.scala:633
```

The final upstream repair may belong in Magnum, Scala, or both; this investigation supplies the
reproduction rather than a library patch. No additional separation deferral, handwritten row codec or
replacement tuple mapping is proposed. Per the brief's explicit fallback, the lane remains blocked at
this prerequisite; §14.1's remaining implementation and acceptance work is unchanged.

Verification for this investigation, without oracle or contract updates:

| check | result |
|---|---|
| standalone empty product, primitive product, nested tuple-field product, private optional product with companion | each failed with both E007 errors above; Scala CLI `1.19.0`, Scala `3.10.2-RC2`, Magnum `2.0.0`, both checkers enabled |
| standalone primitive product with capture checking alone | passed; diagnostic control only, no repository checker setting changed |
| standalone summon of `DbCodec[((Int, Int), (Int, Int))]` with both checkers | passed; uses precompiled tuple instances without product derivation |
| `sbt --client "automation-infra/compile; library-infra/compile"` | failed at both automation row derivations with the `Seq[IArray[Int]]` E007 at `DbCodec.scala:729`; library compilation did not execute after the failed command |
| separately requested `library-infra/compile` | passed, including library's tuple-decoded `AttemptRow`; library-verified 718 conditions valid |
| `architecture/testOnly *` | exited 1 on the cached automation-infra compilation failure, replaying both E007 diagnostics for each row; no architecture suite executed |
| existing verified dependencies during that rebuild | automation 493, util-jobs 213, util-data 329, kernel 150 conditions valid; no runtime suite executed |
| format check under JDK 24 | passed, including the deliberate parse-error canary; the first attempt under JDK 22 was interrupted after a formatter dependency raised `UnsupportedClassVersionError` (class version 67 versus supported 66) |

### 14.3 S7 tuple projections (branch `m9-s7b`, 2026-12-21)

The owner's continuation instruction adopts library-infra's tuple precedent and supersedes §14.2's
upstream-only disposition for these two rows. Neither row derives `DbCodec`; every tuple group has at
most four elements. Each SELECT projection has one column fragment, preserving the database's column
order and the twin's `(seq, attempt, message number)` ordering. Writes bind typed fields, as the library
repository does. No enforcement code, checker setting, schema, native build or recorded answer changed.

Chimney 2.1.2 cannot derive the nested-tuple-to-flat-product transformation. The standalone nine-field
probe reports `source ... is of arity 3, while target type Row is of arity 9`. Both conversions therefore
follow library-infra's explicit `fromTuple` assignments, as authorized. The decision is recorded in
[ADR 0101](../../docs/adr/0101-decode-agent-attempts-through-magnum-tuples.md).

The adopted `agent_steps.error` projection reads the array of problem entries from V110, rather than a
plain string. Its derived shape lives in `domain.automation.stored`, the area's existing permitted
derivation scope. New validation words are encoded as `Stored.Unrecognised`; former entries retain all
their text in order. Malformed entries, an empty array and plain text are refused without fallback.

| part | evidence on this working tree |
|---|---|
| tuple decoding and canonical error storage | `automation-infra/compile` passed with separation checking enabled; `FailureSuite` 3 passed; `InMemoryStepSuite` and `PostgresStepSuite` 7 each passed, including every projected column and total trace order |

The first build exposed a public primitive parameter in the unfinished message-number helper; it is now
package-private. A subsequent build caught the error codec's incorrect derivation package and a 5-second
Kindlings timeout in the unchanged `GoalLine`; after correcting the package, infrastructure compilation
passed without changing the timeout. No S7 acceptance or frozen run section is credited by this part.

### 14.4 S7 execution assembly, local working tree

The following parts are assembled after the tuple prerequisite. This is not acceptance of the complete
production engine. No native build, paid provider call, contract re-record or frozen-answer match is claimed.

| part | files relative to their Scala package roots | evidence and limits |
|---|---|---|
| production durable storage | server `RunStorage`, `Serving`, `Composition`; `InMemoryStepSuite`, `PostgresStepSuite`; repaired fixture/parser and traversal in `StepJournalContract`, `RunServiceContract` | production constructs the jobs-owner, lease, run and step services together; both journal fixtures use the same factories; `server/compile` passed; run 5, step 7 and lease 7 tests passed per twin, 38 cases total on the guarded test cluster |
| captured model and parallel callbacks | util-runtime-model `Scope`; automation-model `agents/RunSteps`, `models/ToolLoop`, `agents/RunStepsSuite` | named capture parameters retain the model client and borrowed toolbox through retry and joined parallel work; no impure public model callback or hidden root capture is used; runtime, model and surface compilation passed; `RunStepsSuite` 8, `ToolLoopSuite` 8 and `OwnedWorkSuite` 2 passed; all 198 unchanged enforcement-canary cases passed |
| typed checkpoint boundary | automation-model `agents/Checkpoint`; automation-infra `agents/JsonCheckpoint`, test `stored/JsonCheckpointSuite` | 2 tests passed: nested values, escaping and non-BMP text round trip; an incompatible schema is refused; this is not canonical JSON coverage on both storage twins |
| checkpointed model and token adapter | automation-surface `agents/RunModels`, `RunModelsSuite` | the adapter lends the starter's reads, invokes the client inside the token bracket, records trace/usage/configured and served models, and feeds validation words to retries; the output-limit halt is recorded before pausing without another retry; surface compilation and the 1 adapter test passed; `RunTokensClockSuite` 2 and `QuotaGuardControllersSuite` 4 passed; the production engine does not yet invoke it |
| supervised Codex retention wiring | server `Serving`, `Composition`; automation-infra `models/CodexHome` | one home is constructed at the composition root and shared with runtime clients; its timer starts inside the server scope, avoiding an existential capability extracted from the composition; `server/compile` and the earlier 4 `CodexHomeSuite` cases passed |

The remaining production engine, process-stop, watchdog/generation/reload/restore, surface, quota,
canonical-storage/retry and replay obligations of §14.1 remain open. No additional S7 section is marked met.

Final verification for this assembly, using uncached `testOnly` executions: server run/step/lease twins
38 cases (19 per twin); automation-model `RunStepsSuite` 8 and `ToolLoopSuite` 8; automation-surface
`RunModelsSuite` 1, `RunTokensClockSuite` 2 and `QuotaGuardControllersSuite` 4; util-runtime-model
`OwnedWorkSuite` 2; automation-infra `FailureSuite` 3, `JsonCheckpointSuite` 2 and `CodexHomeSuite` 4.
Thus 72 focused cases passed. All 198 unchanged enforcement-canary cases and all 13 architecture suites
(26 cases) passed. The format check passed, including its deliberate parse-error canary. Import conventions
passed over all 22 changed Scala files (21 in the full audit, plus the repaired run contract in the final
four-file audit). Test databases used port 55473 and names ending `_test`; no suite skipped.

### 14.5 S7 durable starter identity (branch `m9-s7b`, 2026-12-21)

The authenticated starter is separate from the run's attribution. `RunService.Request` and the jobs
owner's `RunJobs.Row` carry an optional `Principal`; `PostgresRunJobRepository` writes its derived
`StoredStarter` shape into the existing agent job's `detail` JSONB column. A legacy null remains an
absent identity. An incompatible non-null value is refused at `jobs.detail`, without an administrator
or local-person fallback. No schema, enforcement setting, migration pin or recorded answer changes.

The starter is retained across lifecycle transitions and reconciliation on both twins, independently
of `Creator`. Master's `AgentRepo.runFrom` does not select `detail`, and its `RunRow`/`JobRuns.create`
path supplies no starter identity. This is source-level compatibility evidence, not a restored-copy
or master-runtime cross-read claim. Production execution must resolve the stored identity rather
than infer authorization from a manual or automated attribution.

Evidence, local uncached `testOnly`: util-jobs-infra `StoredStarterSuite` 2 passed (all three principal
forms round trip; missing and incompatible shapes are refused); server `InMemoryRunSuite` and
`PostgresRunSuite` 6 each passed, including the independent starter through reconciliation. PostgreSQL
used the guarded test cluster on port 55473 with scratch names ending `_test`; no suite skipped.
The remaining production dispatch, generation, watchdog, restore, surface, quota, storage/retry and
replay obligations are still open; this part does not establish S7 acceptance.

### 14.6 S7 program and model assembly (branch `m9-s7b`, 2026-12-21)

Production `Composition.runEngine` now assembles the durable run and journal services with the
contributed program port (`RunProgram`, `RunPrograms`), the checkpointed `RunModels` adapter, per-run
`RunBudgetClients`, `StepTokens` and `RunWhole`. The registry currently contributes no executable
workflow programs; the library/research program bodies remain their later slices'. Worker startup
is not established by this assembly. `Engine` retains its workflow capability and uses the durable
record's creator when executing a queued run; a program receives the scoped model port and that
creator. `RunStarters` resolves the independently stored principal, refusing a missing or anonymous
identity without consulting attribution.

The model token checks the run's running state and lease fence on every admission. Its original
reads are intersected with the starter's current permissions, so a permission reload can remove a
read and cannot add one to that token. Token grace is a live graph setting. The whole-step request
keeps its bearer in `Secret` until the existing HTTP signing boundary prepares the MCP authorization
header for the plugin transport. Its role, MCP URL and quota URL come from the production generation
settings; no built-in runtime tool is lent.

The per-run model factory exposed and fixed an integration gap in `ReservingClients`: run claims
were counted but their caps were not included in the shared admission ledger. Including a run's caps
retains other runs' caps and settled usage when global settings refresh. This is not yet a claim about
restoring per-run spending or the adopted run's full budget metadata.

Evidence, local uncached `testOnly`: automation-model `ReservingClientSuite` 6 (including independent
run caps across repeated factory/settings calls), `EngineSuite` 1, `RunStepsSuite` 8,
`LifecycleLawSuite` 9 and `LeaseKeeperSuite` 1; automation-surface `RunModelsSuite` 1 (also replayed
through the new program/engine boundary without another model call) and `RunTokensClockSuite` 2
(including permission removal without enlargement); server `RunWholeSuite` 2 (production transport,
reloaded endpoints, secret representation and independent starter). All 30 cases passed. Production,
surface and infrastructure compilation passed. The 13 architecture suites (26 cases), the format
check and the then-current 26-file import audit passed before the subsequent starter projection was
added; final-head checks are recorded with the continuation's final verification.

No contract or oracle was re-recorded and no frozen run section is newly credited. Dispatch startup,
generation retention, watchdog/reload/restore wiring, run surfaces, the quota route, canonical storage
and retry coverage, replays and the native scripted-step test remain open.

### 14.7 S7 two-holder process-stop contract (branch `m9-s7b`, 2026-12-21)

`DurableWorker` retains the active run identity with its owned work and revokes that run's tokens
before waiting for cleanup. Its engine reference is a tracked shared capability. A stop that overruns
still returns `StopOverran` and retains the work; it does not resume new admissions as though cleanup
had finished. The design is [ADR 0108](../../docs/adr/0108-fence-run-model-tokens-at-admission.md).

`DurableWorkerContract`, shared by the existing journal twins, executes a real shell and child process
inside a model-token bracket. The lease clock advances past expiry without sleeping. The token is
refused before the old worker polls; a second keeper takes the lease and reconciles the running row
to paused before its worker is resumed. The old keeper detects loss, revokes and stops within its
15-second test grace, and both PIDs are dead when stop returns. The interrupted callback deliberately
returns a successful late answer: neither its checkpoint nor its trace publishes, and the reconciled
row stays paused. A further old-worker tick starts nothing.

Evidence, local uncached `testOnly`: `InMemoryStepSuite` and `PostgresStepSuite` 8 each passed, including
the physical two-holder expiry case and the prior seven journal contracts. The starter projection's
follow-up run also passed both run twins (6 each), both step twins (8 each), and `RunWholeSuite` 2:
30 server cases; util-jobs-infra `StoredStarterSuite` 2 passed separately. PostgreSQL used port 55473
and scratch names ending `_test`; no suite skipped. No native build or provider call was used.

This establishes the process half for an expiring tenure in the shared adapter. It does not yet
establish production keeper startup or the reload/restore process cases. Watchdog, retained generation,
reload/restore, surfaces, quota publication, canonical storage/retries and replay evidence remain open.

### 14.8 S7 cooperative shutdown outcome (branch `m9-s7b`, 2026-12-21)

Stopping a still-live tenure now sets `Engine.Control` before token revocation and interruption.
That control refuses further checkpoint admission, replay and token use; code steps check it again
inside their transaction before publishing, and model steps check it after a provider returns and
before journaling. The requested pause wins over a callback's successful late answer when the engine
settles. This prevents a clean shutdown or maintenance stop from accidentally completing a run merely
because its callback swallowed interruption. The persisted state is paused; the full supervision
metadata and maintenance wiring are not established by this change.

The physical shared contract now checks both expiry/takeover and closing an unexpired tenure, each
with the real shell/child pair and a deliberately successful late callback. Local uncached `testOnly`:
`InMemoryStepSuite` and `PostgresStepSuite` 9 each passed; automation-model `RunStepsSuite` 8,
`EngineSuite` 1 and `LifecycleLawSuite` 9 passed. Thus 36 cases passed, with PostgreSQL only on port
55473 and scratch names ending `_test`; no skipped database suite, native build or recorded answer.

### 14.9 S7 bounded dispatch (branch `m9-s7b`, 2026-12-21)

The jobs owner now selects a bounded oldest-first queue, filtering registered pipelines before the
limit. Its database query and in-memory order agree on creation time then UUID, and reuse the run
projection. An empty program registry selects nothing; executing an unknown program refuses it while
leaving its row queued. This protects legacy queues before their later workflow slices are installed.

`DurableWorker` fills a configured-width pool rather than dispatching one item per tick. Stopping sets
every active control and revokes every token before waiting for the owned work in parallel, so grace
does not multiply by pool width. Propagated interruption, as well as a swallowed interruption's late
answer, settles a live run as paused. Queued work outside the pool stays queued.

Evidence, local uncached `testOnly`: `EngineSuite` 2 passed; the run twins 8 each passed (including
bounded order and filtering before the cap); the step twins passed the 10 inherited journal/worker
contracts each, including two concurrent runs stopped while a third remains queued. PostgreSQL used
port 55473 and scratch names ending `_test`. No schema, enforcement, native build or recorded answer
changed. Production supervision and the remaining acceptance obligations are still open.

### 14.10 S7 retained live reads (branch `m9-s7b`, 2026-12-21)

`Graph.pinned` carries the callback's named captures. `Live.retained` reads through the caller's
existing pin; `Live.current` still opens a current-generation read. This lets a run hold its original
execution settings and resources while ordinary readers see a reload, without storing a scope or a
borrowed model capability. Local uncached `testOnly`: util-runtime-model `GraphSuite` 17 passed,
including the new retained/current/release case and the existing concurrent-reader, refusal, rollback
and release contracts. Production run assembly and its evidence follow in the next part.

### 14.11 S7 production supervision and restore (branch `m9-s7b`, 2026-12-21)

Production starts `DurableSupervisor` in the server's supervised scope and waits for the first lease
poll before serving. Disabled agents take no lease. The supervisor owns its keeper, worker pool and
work handles inside that scope; the composition and maintenance service retain a mailbox control
port. Shutdown closes that port before the server scope exits, including startup and listener
failures. The wakeup retains a request arriving before its wait. The design is
[ADR 0109](../../docs/adr/0109-own-run-supervision-inside-the-server-scope.md).

The keeper reads TTL and stop grace live; the renewal loop reads its period live. The three positive
`agents.lease` settings, their environment overrides, documentation and migration §6 row are added;
renewal must precede expiry. The existing enabled/width settings remain set-once. A rejected reload
publishes neither a partial policy nor a new generation.

`RunMaintenance` quiesces before the database's exclusive restore bracket and resumes after its gate
reopens. Cleanup joins the owned work before restore proceeds. Resume rotates the owner identity,
takes over and reconciles before dispatching from the restored database. The supervisor has no cached
queue to replay into a replacement database. A failing maintenance body also resumes before its
exception propagates. An overrun remains a refusal rather than pretending cleanup succeeded.

`RunGenerations` retains the executing program's graph generation. Production snapshots its plugin
clients, spending terms and transport endpoints through that pin and releases it on exit. Admission
continues checking live authorization and lease/run validity. This establishes executing-generation
retention; it does not establish retention from the time a run was queued.

Evidence, local uncached `testOnly`: both step twins 14 each passed, comprising the ten journal/pool
contracts, three supervisor contracts and the executing-generation contract. `RunRestoreSuite` 1
passed through the real backup and maintenance wiring: a running target and its shell/child are
stopped, the backup replaces that run's identifier with a queued replacement, the old owner is fenced,
the stale queued target disappears, and only the replacement executes with no stale checkpoint.
The source and target were scratch databases on port 55473, ending `_test`; no suite skipped.
`GraphSuite` 17, `WakeupSuite` 2, `RunSupervisorConfigSuite` 2, `SettingsContractSuite` 9,
`RunSupervisionReloadSuite` 1 and `MaintenanceWiringSuite` 3 passed in the corresponding checks.

The first real-restore attempt failed with `NonEmptyVector(ToolMissing)` because the thin client's
server PATH lacked PostgreSQL tools. The successful run used the documented environment-sensitive
`sbt --server -batch` form with the test PostgreSQL tools in PATH. No native build, paid provider,
schema/enforcement edit, oracle re-record or newly credited frozen run answer was used.

Final verification of this part, with uncached `testOnly`:

| part | result |
|---|---|
| automation-model: run steps, run tokens, engine, lease keeper, lifecycle laws, reserving clients | 34 passed |
| automation-config: supervisor settings | 2 passed |
| automation-surface: run models and token clock/permission brackets | 3 passed |
| util-settings-config: settings contract | 9 passed |
| server: run twins, step twins, real restore, whole-step transport, supervisor reload and maintenance | 51 passed |
| util-runtime-model: graph and wakeup | 19 passed |
| architecture: all 13 suites | 26 passed |
| format check, including its unparseable-source canary | passed |
| import-convention audit of the continuation's 55 Scala files | passed, no changes required |

Thus 144 cases passed in this final verification set, with no ignored case or skipped database suite.
All seven continuation commits carry signatures. Local `git verify-commit` could not read the GPG
trust database (`Operation not permitted`); its escalation request failed (`approval request failed`).
This is a local signature-verification limitation, not an implementation blocker. Nothing was pushed.

The continuation's commit/file map below uses Scala basenames under the named parts; every commit also
updates this ledger. No WIP commit was present to replace.

| subject | implementation and evidence files |
|---|---|
| `d4db8700a3` Persist run starters independently of attribution | automation-model `RunService`; jobs-model `RunJobs`; jobs-infra `PostgresRunJobRepository`, `RunJobRow`, `StoredStarter`, `StoredStarterSuite`; server `RunServiceContract` |
| `54017003ce` Wire run programs through fenced model execution | automation-model `Engine`, `RunProgram`, `RunSteps`, `RunToken`, `RunTokens`, `ModelStep`, `ReservingClients`, `ReservingClientSuite`; automation-surface `RunPrograms`, `RunModels`, `StepTokens`, `RunModelsSuite`, `RunTokensClockSuite`; automation-infra `PluginStepClient`; server `AgentRegistry`, `Composition`, `Serving`, `ModelSpending`, `RunBudgetClients`, `RunStarters`, `RunWhole`, `RunWholeSuite` |
| `af7c46c625` Prove lease loss stops owned process trees | automation-infra `DurableWorker`; server `DurableWorkerContract`, `InMemoryStepSuite`, `PostgresStepSuite`; ADR 0108 and its index |
| `78d2fa258f` Pause stopped runs before accepting late results | automation-model `Engine`, `RunSteps`; automation-infra `DurableWorker`; server `DurableWorkerContract` |
| `58469f561b` Bound durable dispatch by registered programs and pool width | jobs-model `RunJobs`; jobs-infra `PostgresRunJobRepository`; automation-model `RunService`, `Engine`, `EngineSuite`; automation-infra `DurableWorker`; server `RunServiceContract`, `DurableWorkerContract` |
| `de57abc685` Read live settings through a retained caller generation | util-runtime-model `Graph`, `Live`, `GraphSuite` |
| Supervise durable runs across restore and settings reload | automation-model `Lease`, `RunSupervisor`; automation-infra `DurableSupervisor`; automation-config `RunSupervisorConfig`, `RunSupervisorConfigSuite`; util-runtime-model `Wakeup`, `WakeupSuite`; server `Composition`, `Serving`, `ModelSpending`, `MaintenanceWiring`, `RunOwners`, `RunMaintenance`, `RunGenerations`, `TestComposition`, both step suites, `RunSupervisorContract`, `RunSupervisorFixture`, `RunSupervisionReloadSuite`, `RunGenerationContract`, `RunRestoreSuite`; settings `reference.conf`, `SettingsContractSuite`; configuration reference, migration §6, ADR 0109 and its index |

S7 is still unfinished. Its remaining implementation and acceptance work is the watchdog and full
adopted supervision metadata/budgets, queued-generation retention, the REST/MCP/CLI run operations
with contracts and reference pages, the quota route and fenced publication, canonical JSON and former
problem reads, failed-code/retry continuation coverage, frozen run replays and latency evidence.
The native scripted-step smoke is still unimplemented; no local native build was attempted. No owner
decision or proposed enforcement change is needed for the completed parts.

### 14.12 S7 adopted columns and atomic notes (branch `m9-s7b`, 2026-12-21)

`RunJobs.Row` now retains the existing job's complete run specification: pipeline version, target
kind, citekey, configured model, USD/token caps, acquisition item, goal, parent, origin and manager
identity/item. Its observations retain progress, structured error entries, warnings, result, resume
time and heartbeat. The repository has one expanded projection; Chimney derives its specification
and observation conversions. It validates the existing error-entry shape rather than replacing an
unreadable non-null error. The original columns, including nullable legacy values, remain in place;
no schema or enforcement change is introduced.

`RunService.observed` transforms the current observations inside the lease fence and row lock. Notes
therefore preserve each other's fields and cannot publish after expiry. Lifecycle changes retain the
specification and observations. `RunBudgetClients` selects the stored run caps; a missing legacy cap
does not silently inherit the server's new defaults. Restoring settled run spending into its admission
ledger and supervision outcome publication still need their own integration evidence.

Local uncached `testOnly`: run twins 10 each and step twins 14 each passed (48 cases). The two new run
contracts retain distinct values in every adopted column across pause/resume, reject an expired note,
and retain both concurrently appended warnings. The PostgreSQL twin used only the guarded scratch
test cluster on port 55473. These cases do not establish canonical arbitrary JSON round trips or the
former-problem golden reads required by the remaining S7 work.

Commit `a919e06aeb` formats five supervision sources that scalafmt discovery excluded while they were
untracked; its hash is recorded in `.git-blame-ignore-revs`. The earlier format result in §14.11 was
for the then-tracked sources and must not be read as checking the newly committed files. This is
corrected by formatting the tracked sources and rerunning their compile gates. No formatter rule was
changed or suppressed. The functional files in this part are jobs-model `RunJobs`, jobs-infra
`PostgresRunJobRepository`/`RunJobRow`, automation-model `RunService`, and server
`RunBudgetClients`/`RunServiceContract`.

### 14.13 S7 observed model progress (branch `m9-s7b`, 2026-12-21)

`Engine.Control` retains the active step, latest sign of life and requested stop, with cancellation
taking precedence over a later stop request. Checkpoint boundaries and model-client adapters report
progress. Observing a whole-step client retains that capability; the plugin step forwards output
progress through `GrantedAiRun` without changing the plugin SPI. A stop request prevents subsequent
model progress from reviving the control. This records observed activity, not a timer's claim that
a blocked provider is alive.

`Streamed` now reports stdout lines and stderr chunks as they arrive. Stderr retains only its configured
tail through a character buffer instead of collecting an unbounded byte array at exit. UTF-8 decoding
retains characters split across reads. The scripted launcher reports output through the same observer
port. See [ADR 0110](../../docs/adr/0110-observe-model-progress-at-host-boundaries.md).

Local uncached `testOnly`: `ModelProgressSuite` 2, `EngineSuite` 2, `RunStepsSuite` 8,
`GrantedAiRunSuite` 6 and physical `StreamedSuite` 12 passed (30 cases). The integration follow-up
passed `RunModelsSuite` 1, scripted process twin 2, launching twin 11, and step twins 14 each
(42 cases). All 72 cases passed. The new physical case reads 5,000 Unicode diagnostic characters,
checks the exact bounded tail and observes progress callbacks. The step twins retain their
physical stop/restore evidence on the guarded database cluster. This is the progress path; watchdog
decisions and durable heartbeat/stop outcomes are not established by this part.

Files: automation-model `ModelClient`, `StepClient`, `ModelProgressSuite`, `Engine`, `RunSteps`;
automation-surface `RunModels`; automation-infra `PluginStepClient`; plugin host `GrantedAiRun` and
its suite; process launcher `Processes`/`Streamed` and `StreamedSuite`; ADR 0110 and its index.

### 14.14 S7 structured error preservation (branch `m9-s7b`, 2026-12-21)

The jobs store writes its existing `StoredEntry` shape through the derived codec. It canonicalizes
nested data object order and equivalent decimal spellings while retaining every group, case, data
value and text. `RunJobRow` reads that canonical entry document into the run observations, so a JSONB
field reorder does not change the domain record. Null entries or discriminators and missing required
fields are refused; they are not replaced with a message or an empty error. The two existing
`StoredEntrySuite` cases remain alongside the three new cases.

The shared run contract extracts every distinct non-null jobs error from the unchanged frozen
`AgentEngineSuite.txt`, writes each complete entry through supervision storage and reads it back
unchanged on both twins. This covers the former error documents in that fixture, including nested
causes and failures. It does not claim that the engine now produces those errors, a run replay match,
or canonical round trips of arbitrary parameters, checkpoint outputs and results.

Local uncached `testOnly`: `StoredEntrySuite` 5, run twins 11 each, all 27 passed. PostgreSQL used the
guarded test cluster on port 55473. No frozen answer was re-recorded or credited. No build dependency
or enforcement rule changed: entry normalization stays with the jobs owner, which already depends
on the JSON tree library. Files: jobs-model `RunJobs.Entries`; jobs-infra `StoredEntry`, `RunJobRow`,
`StoredEntrySuite`; server `RunServiceContract`.

### 14.15 S7 live watchdog and durable stop outcomes (branch `m9-s7b`, 2026-12-22)

The engine now persists interruption, cancellation and watchdog outcomes as complete stored entries.
It clears transient progress at settlement, keeps the actual last heartbeat, and publishes state and
observations under the same lease and row lock. Queued admission clears a previous error and deadline
atomically. Restart reconciliation writes `Run.Interrupted` and schedules only known unattended origins;
a person, an absent origin and an unknown origin stay paused. A due pause returns to the durable queue
once, with its checkpoint history kept.

`RunWatchdog` checks strict elapsed silence against a live policy, counts existing warnings for the
exact checkpoint, and requests a scheduled pause or terminal failure at the configured maximum. The
worker revokes the run's tokens before stopping its owned process tree. Concurrent stalls share the
same grace interval through parallel cleanup. The halt is checked again inside final publication, so
a provider's late successful answer cannot replace it. A timer persists observed activity at the
configured heartbeat interval; it does not manufacture activity.

`RunWatchdogConfig` reads the existing watchdog settings and six provider timeouts. Its automatic
threshold rounds the longest timeout up to minutes and adds `stall-grace-minutes`, default five;
positive explicit stall minutes override it. The margin is documented in the configuration reference
and migration §6. The graph rebuilds this policy on relevant reloads, independently of an executing
workflow's retained generation. See [ADR 0111](../../docs/adr/0111-stop-stalled-runs-through-the-owned-worker.md).

Proof already completed for this part: the step twins passed 18 cases each, including four new fake-clock
contracts with real held process trees (two stalls through pause/resume/failure, revocation and rejected
late checkpoints; heartbeat throttling and no revival; a live threshold change; restart origins).
The run twins passed 11 each. `RunErrorsSuite` matches complete newly produced interruption,
cancellation and stall errors against the frozen engine fixture, applying its existing elapsed-minute
text normalization while retaining numeric data. `EngineSuite` 2, `RunWatchdogSuite` 3,
`RunWatchdogConfigSuite` 2, `RunModelsSuite` 1, `SettingsContractSuite` 9 and `StreamedSuite` 13 passed.
The new process case holds the process open and requires stderr progress before exit; this strengthens
§14.13's completed-output callback check. Architecture passed all 26 tests in 13 suites. The import
audit inspected 75 changed Scala sources; the sole import-group mismatch was fixed and rechecked.
`RunSupervisionReloadSuite` 1 and `MaintenanceWiringSuite` 3 passed. The format check passed,
including its deliberate parse-error canary. No database suite was skipped,
no native build ran and no enforcement setting or frozen answer changed.

Files for this coherent commit: automation-model `RunErrors`, `RunWatchdog`, `Engine`, `RunService`,
`Checkpoint` and model suites; automation-infra `DurableWorker`/`DurableSupervisor`; automation-config
watchdog reader and suite; automation-surface `RunModelsSuite`; jobs-model origin/warning helpers;
server composition/serving, error encoder and suite, watchdog fixture/shared contract and their twin
registrations, existing constructor fixtures; process `StreamedSuite`; settings defaults/contract;
configuration and migration references, ADR 0111/index and this ledger.

This is not whole S7 acceptance. The run surfaces, live quota route, general canonical JSON/retry
coverage and replays still follow. The generic new-problem fallback retains every rendered message but
does not yet reproduce master's typed provider/budget errors. Queue-time generation retention,
pipeline-version refusal and resumed run-budget history also remain unproved; the retained executing
generation and restore contract do not establish those properties.

### 14.16 S7 queued generation ownership (branch `m9-s7b`, 2026-12-22)

The graph owns queued generation pins under UUID tickets. Retention returns no resource handle and
creates no waiting thread. Execution consumes a ticket and lends its pinned context in a bracket;
normal or exceptional exit releases it. A run loaded without a ticket takes the current generation.
Replacement, explicit discard and graph close balance queued pins. Ownership loss and reconciliation
discard queued retentions, so a restored run cannot reuse an old generation through an identical ID.

The engine retains before fenced admission commits and releases a retention when admission or its
transaction fails. Scheduled resumption uses that same path. The shared generation contract now holds
both an executing run and a queued run across reload: both finish on the earlier generation, its
resources are released only after the queued run finishes, and a later run uses the new generation.
Another reload followed by reconciliation discards queued state before execution. A refused retention
rolls the run row back on both twins and releases its generation.

Local uncached `testOnly`: `GraphSuite` 20 passed, including three new cases for exceptional execution,
replacement, repeated cleanup, close and ticket reuse. Step twins passed 19 each, including the new
admission rollback case and the strengthened generation case. Production automation-model and server
compiled with their checkers enabled. See
[ADR 0112](../../docs/adr/0112-retain-queued-run-generations-inside-the-graph.md).

The fresh environment-sensitive follow-up passed `RunRestoreSuite` 1 (real dump/restore, colliding IDs,
process cleanup and a new lease owner) and `EngineSuite` 2. Formatting and the import audit of all six
changed Scala files passed. The first restore attempt overlapped source edits and failed on stale graph
class files; the successful rerun held sources steady and replaces that attempt as evidence.

Files for this coherent commit: runtime `Graph`/`GraphSuite`; automation-model `Engine` workflow
admission/release hooks; automation-infra `DurableWorker` ownership-loss release; server
`RunGenerations` and `RunGenerationContract`; ADR 0112/index and this ledger. This closes §14.15's
queue-time generation gap; it does not change the remaining surface, budget, canonical retry or replay
requirements.

### 14.17 S7 live worker capacity (branch `m9-s7b`, 2026-12-22)

`DurableWorker` reads its pool width through a live handle once per tick, and the production supervisor
supplies the current supervision setting. Expanding the width admits more queued work on the next
tick. Contracting it preserves existing work and admits nothing until capacity is available. The
shared worker contract now starts one run, expands to two, contracts to one with both runs active,
keeps the third queued, then stops the two owned runs together.

Clarification from §14.22: this proves changes to the worker's supplied live policy. The public restart catalogue
still pins `agents.max-concurrent-runs` until restart, preserving master's configuration behavior. A file/API
reload does not currently change that value. The later §14.20 wording implied more than this contract proves.

Local uncached `testOnly`: step twins passed 19 each, no skips. Automation-infra compiled with
separation checking enabled. The preceding queued-generation follow-up also passed all 26 architecture
tests, after its real restore and engine checks. Files for this coherent commit: automation-infra
`DurableWorker`/`DurableSupervisor`, server `DurableWorkerContract`, and this ledger. Formatting and
the import audit of all three changed Scala files passed.

### 14.18 S7 atomic lifecycle observations (branch `m9-s7b`, 2026-12-22)

`RunService.moved` takes the row lock and publishes a lifecycle CAS together with optional specification
and observation replacements in one jobs update. Ordinary transitions keep both records. A stale or
illegal CAS changes neither record. Admission, settlement, restart reconciliation and scheduled
resumption use this operation, avoiding a separate jobs update just to clear or attach observations.
Successful settlement retains the workflow's progress summary; paused, cancelled and failed settlement
clears transient progress.

The shared run contract checks an atomic budget/note movement, refusal of a stale movement without
changing either, and a resumed movement, retaining dry mode, creator and authenticated starter. Local
uncached `testOnly`: run twins passed 12 each and step twins 19 each (62 cases); `EngineSuite` passed
2, including the successful summary. Automation-model and server compiled. The import audit of the
four changed Scala files and the format check passed. Files for this coherent commit: automation-model `RunService`,
`Engine`, `EngineSuite`; server `RunServiceContract`; this ledger.

### 14.19 S7 fenced run controls and admission ownership (branch `m9-s7b`, 2026-12-22)

`Engine.control` implements queued pause, cooperative running pause, resume with optional budget
changes, and cancellation. A running pause returns the running record while the admitted model call
finishes and checkpoints; no next step or retry starts. Resume reuses that completed call and retains
dry mode, creator, authenticated starter and warnings. Terminal controls and unsupported resumed
pipelines are refused. Every control holds the current lease fence and row lock.

Cancellation immediately invalidates the active step's token authority. The worker revokes its stored
tokens before interrupting the process tree, and a successful late answer cannot checkpoint. Model
publication checks the control again inside the row lock; code execution and its checkpoint hold that
same lock. A stall or interruption can replace a pending cooperative pause, and cancellation wins.
Heartbeat activity cannot revive an interrupted step or advance to an unadmitted next step.

The control tests exposed an ownership race in queued generation cleanup: an earlier execution can
finish cleanup after its paused row has already been resumed. Admissions now carry data-only receipts,
and cleanup releases only its own receipt. A deterministic shared contract pauses old cleanup,
resumes under a second generation, completes the old cleanup, reloads again, then proves execution
still uses the second generation. Graph retention performs only atomic bookkeeping and does not wait
on a component rebuild or invoke release hooks inside the admission transaction; the graph contract
checks both properties and stale receipt refusal. See
[ADR 0113](../../docs/adr/0113-pause-between-checkpoints-and-fence-cancellation.md).

Local uncached `testOnly`: step twins 24 each; `GraphSuite` 22; `EngineSuite` 3; `RunStepsSuite` 8;
`RunErrorsSuite` 1; real `RunRestoreSuite` 1; architecture 26 in 13 suites. The earlier adapter follow-up
in this part passed `RunModelsSuite` 1 and `RunTokensClockSuite` 2. All 112 cases passed, with no
database skips. Formatting and the import audit of all 13 changed Scala files passed. The PostgreSQL
tests used the guarded cluster at port 55473. No native build, enforcement change, contract re-record
or new frozen-answer credit was used.

Files for this coherent commit: runtime `Graph`/`GraphSuite`; automation-model `Engine`, `RunSteps`,
`EngineSuite`; automation-infra `DurableWorker`; server `RunErrors`, `RunGenerations`,
`RunControlContract`, `RunGenerationContract`, `RunSupervisorFixture` and the two step-suite
registrations; ADR 0112's receipt clarification, ADR 0113/index and this ledger. The public run
operations, quota route, general canonical storage/retry checks and run projections still follow.

### 14.20 S7 shared run surfaces (branch `m9-s7b`, 2026-12-22)

The run catalogue now registers start, list, detail, compact status, comparison and the three controls in
production. REST and CLI keep their run operation meanings; MCP retains `start_run` and the combined
`run_status`. All transports use the same permission checks, principal/creator separation and fenced engine.
Admission validates bounded JSON document text, adopts configured budgets, refuses negative overrides and
acknowledges the queue before executing a program. No placeholder program is registered in production.
Chimney projects the adopted context, observations, every attempt and ordered traces into separate wire records.
The compact status operation supports the existing bounded CLI job-following projection; `--no-wait` returns
the acknowledgement. CLI flags retain numeric budgets and Boolean dry intent, and Markdown rendering remains
available after following as well as `--json`.

The new nine-line `contract/run-operations.txt` snapshot records paths, methods, permissions and offered surfaces.
`McpContractSuite` gains only the two restored tool names absent from the frozen M2 excerpt; no frozen contract
or oracle file is replaced. The three reference pages and migration §6 document the unreleased shapes, including
document strings, grouped context/observations and MCP's typed `body`. ADR 0114 records the shared adapter design.
The lease configuration migration row described the worker's live-policy behavior (§14.17); §14.22 corrects its
overbroad implication about public configuration reload, which retains the existing restart pin.

Local uncached checks: step twins 26 each, including real Netty REST and MCP adapters; CLI `RunCommandSuite` 4;
`RunCatalogueSuite` 2; `McpContractSuite` 2; `OpenApiContractSuite` 3; architecture 26 in 13 suites. All 89 cases
passed, with no database skips. The two API tests on each twin establish queue acknowledgement before execution,
strict unknown-key refusal, preserved dry mode/attribution, budgeted resume, terminal-control refusal and expired
holder refusal. The CLI tests cover typed projection, immediate JSON acknowledgement, Markdown following and
deadline termination. These tiny functional fixtures are not restored-density latency evidence.

Files for this coherent commit: automation-wire `RunInfo`, `RunOperations`, `ProbeInfo`'s USD Markdown operation;
automation-surface `RunControllers`, capture-aware `RunHandlers`, `RunWording`; automation-model `Usage.total`;
server `Composition`, `ServerAnswers`, `RunSurfaceContract`, its two step registrations, `RunCatalogueSuite`,
`McpContractSuite` and the new operation snapshot; CLI `CatalogueRendering`, `RunCommandSuite`; ADR 0114/index,
the three reference pages, migration §6 and this ledger. Remaining S7 work includes the broader run-list contract,
live quota publication, general canonical JSON/retry and fault coverage, run replay projections, restored-density
admission/progress measurements and the scripted native-step smoke. No native build or enforcement edit was used.
The full format check, including its rejecting canary, and the import audit of all 16 changed Scala files passed.

### 14.21 S7 summary reads and complete attempt projections (branch `m9-s7b`, 2026-12-22)

Correction: §14.41 replaces this part's reported-model preference with master's configured-model filtering.
The counts below describe this part's historical head.

List, admission/control acknowledgements and compact status now read summaries through `StepJournal.summaries`.
PostgreSQL aggregates the requested runs in one query over `agent_steps`; it does not fetch output documents or
read `agent_messages`. The parameter is a typed UUID array converted to text on the parameter side, preserving
the indexed text-key comparison. The projection is declared once, uses nested precompiled tuple codecs and is
ordered by the unique grouped text key with C collation. Chimney derives four token columns into `Usage` with
the adopted schema's zero reasoning field. No product `DbCodec` derivation, compiler setting or deferral changes.

Both twins sum every attempt, including failed validation, and select each attempt's reported model or its
configured fallback. Detail/comparison still return all attempts and ordered messages. The new shared case
checks a failed attempt followed by success: model identities, feedback, output, first-call tokens, turns,
tool input, skipped writes, cumulative tokens and nonzero cost survive projection; compact status agrees with
detail, and comparison preserves requested order and refuses duplicate ids or different targets. List status
accepts comma-separated alternatives, deduplicates them and refuses an unknown state rather than returning an
apparently valid empty list. The reference pages and ADR 0114 describe these reads.

Uncached checks: step twins 27 each; `EngineSuite` 3; `RunStepsSuite` 8. All 65 cases passed without database skips,
using only the guarded test cluster. Architecture adds 26 passing cases in 13 suites, for 91 cases in this part.
The full format check and import audit of all eight changed Scala files pass.
These are functional and query-shape checks, not restored-density latency measurements or frozen replay credit.

Files for this coherent commit: automation-model `StepSummary`, `StepJournal`; automation-infra
`PostgresStepRepository`, `stored/SummaryRow`; automation-surface `RunControllers`, `RunWording`;
automation-wire `RunInfo`; server `RunSurfaceContract`; ADR 0114, the three reference pages and this ledger.
The broader list contract, quota publication, canonical/retry/fault coverage, replays and latency/native evidence
remain open as recorded in §14.20.

### 14.22 S7 bounded run pages and facets (branch `m9-s7b`, 2026-12-22)

`RunRead` supplies the shared list query: repeated/CSV status, pipeline, manager, model, provider and origin;
goal and target text; inclusive since/exclusive until bounds; before/upTo keyset windows. Date bounds use UTC,
relative durations read one injected-clock instant, invalid ranges/vocabularies are refused and unknown cursors
answer not found. The owner supplies the total creation-time/id order. Pages use the existing search/default
maximum, including upTo refreshes; continuation can point beyond the refresh window, as on master. State counts
ignore the status filter and every facet ignores only itself. Configured run models join step-reported models;
absent legacy origins count as person for reads without inventing an execution principal.

REST/CLI return `{runs,page}` with total, older cursor, state counts and facets in the typed body rather than
master's headers. MCP's `run_status` accepts the same query under `body.filter`; its short status/pipeline/goal
inputs remain shortcuts. The new positive `agents.run-facet-values` setting exposes master's 40-value default,
with `HISTMERSION_AGENTS_RUN_FACET_VALUES`. The production graph reloads it and the shared page bounds atomically;
invalid decoding retains the installed generation. The four reference pages, migration §6 and ADR 0114 describe
these shapes and behaviors. The generated `contract/run-list-schema.json` is new; its 13 optional query fields
are checked against Kindlings' schema through the ordinary MCP schema adapter. `recordRunListContract` regenerates
it through util.storage. No existing frozen contract or run answer is replaced.

The public enabled/worker-width settings still have their existing restart pins in `Catalogue`. The worker's
live-policy law in §14.17 is valid, but §14.20's implication that a public reload changes width was too broad.
That documentation is corrected here; this part preserves master's restart behavior and changes no pin.

Local uncached checks: step twins 29 each, including real REST/MCP repeated filters, date bounds, strict nested
input refusal and complete attempt reads; `RunReadConfigSuite` 2; CLI `RunCommandSuite` 5; real graph
`RunSupervisionReloadSuite` 2; `RunCatalogueSuite` 3; `McpContractSuite` 2; `OpenApiContractSuite` 3;
`SettingsContractSuite` 9; architecture 26 in 13 suites. All 110 cases passed with no database skips. The facet
contract covers distinct runs, configured models, self-exclusion, legacy origin, keyset concatenation/caps and
case/accent/punctuation/non-BMP value order. The format check and import audit of all 22 changed Scala files pass.
No native build, enforcement edit, new deferral or replay credit is used. Reads avoid message traces, but their
restored-density cost is not established by these fixtures; the actual populated source has been requested.

Files for this coherent commit: automation-model `RunRead`, `Engine.pipelines`, `ModelRef.Wire.provider`;
automation-config `RunReadConfig`/suite; automation-wire `RunInfo`/`RunOperations`; automation-surface
`RunControllers`/`RunHandlers`/`RunWording`; server `Composition`/`Serving`/`ServerAnswers`, shared `RunReadContract`,
its two twin registrations, `RunSurfaceContract`, graph reload contract, catalogue/schema contract and capture
entry point/new schema resource; CLI `RunCommandSuite`; settings reference/catalogue contract; ADR 0114, four
reference pages, migration §6 and this ledger. Live quota publication, general canonical/retry/fault coverage,
the engine-owned replays, restored-density measurements and native-step evidence still follow.

### 14.23 S7 live quota publication (branch `m9-s7b`, 2026-12-22)

The production composition now registers `POST /api/agents/quota/claude` through the existing typed REST-only
catalogue and gated transport. It uses the live plan settings, production pool service and shared transaction,
under maintenance admission. A person requires settings.write; a step token authorizes only this quota report
and never falls back to human credentials. The strict request codec rejects unknown keys in either level.

Run-token authority now brackets publication as well as read admission. The token registry serializes a report
with revocation and checks expiry again after its work. A durable step holds the lease fence and run row lock
through the pool update, checks continuation and lease expiry before returning, and rolls every reported window
back on refusal. The step-token adapter retains the current permission intersection. No external model or tool
call is moved into a database transaction. ADR 0115 records the boundary and its reason.

Local uncached checks: `InMemoryQuotaPublicationSuite` and `PostgresQuotaPublicationSuite` 3 each (real HTTP
publication, replaced tenure, strict input; token and lease expiry after multi-window writes on fake clocks);
`RunCatalogueSuite` 5; `OpenApiContractSuite` 3; `QuotaGuardControllersSuite` 4; `RunTokensClockSuite` 2;
step twins 29 each; architecture 26 across 13 suites. All 104 cases passed, with no database skips. The first
HTTP fixture reused a changed body with its old content length and was corrected; the subsequent strict-input
check exposed the old permissive codec, which is now fixed. The import audit inspected 13 Scala files and passed;
the full format check and rejecting format canary passed.

Files for this coherent commit: automation-model `RunToken`, `RunTokens`, `RunSteps`, and the capture-aware
`RunService.publishing` callback; automation-surface `StepTokens` and `QuotaGuardControllers`; automation-wire
`QuotaGuardInfo`; server `Composition`, the new shared `QuotaPublicationContract` and its two store suites,
`RunCatalogueSuite`, and `RunContractCapture`; the additive generated `contract/quota-guard-schema.json`, ADR
0115/index, REST reference and this ledger. The capture entry point is now `recordRunContracts`; regeneration
leaves the existing run-list snapshot byte-for-byte unchanged. No frozen run answer, enforcement rule or
separation deferral changes. Canonical/retry/fault coverage, engine-owned replays and density/native evidence
still follow; no local native build was run.

### 14.24 S7 checked document-boundary refactoring (branch `m9-s7b`, 2026-12-22)

`da6cb5fafa` adds `tools/refactor/AppendCallArgument.scala` and its input/expected fixtures before applying the
mechanical storage-fixture change. It matches an exact callee and arity, inserts only the additional argument,
and leaves nested surrounding calls, unrelated calls and complete calls intact. Its self-test passes, including
exact idempotence; the expected parsed tree checks named arguments independently of formatting. The follow-up
formats the fixtures under the repository formatter. These tool-only commits precede the document-boundary
implementation and claim no new run replay or application acceptance.

### 14.25 S7 canonical durable JSON (branch `m9-s7b`, 2026-12-22)

The run owner now receives a document boundary. Parameters, checkpoint output, dry-write plans and result
documents are normalized before either twin writes them; the journal returns the normalized attempt it stored.
The boundary reuses the established scratch parser/normalizer, including duplicate-member resolution, JSONB
member order, exact decimal scale and escaping. Invalid JSON, NUL text and configured numeric/byte overflow
are refused before publication. Failed normalization leaves admission, observations and attempts unchanged.
Kindlings' existing typed codecs still encode and decode checkpoints; no JSON codec or database codec is added.

The production composition supplies the boundary with a live graph node. New reference settings under
`agents.run-documents` hold integer/fractional digit and byte limits, defaulting to PostgreSQL's native bounds.
They may be lowered for subsequent writes; a reload does not rewrite existing rows. A larger configured limit
does not enlarge the database format. The build's constant rule rejected hardcoded bounds, so all runtime
limits are configuration rather than a checker exemption. Invalid settings leave the installed generation intact.

Uncached local evidence: run twins 12 each, step twins 32 each, `RunSupervisionReloadSuite` 3,
`RunDocumentConfigSuite` 2, `EngineSuite` 3, `RunStepsSuite` 8, quota publication twins 3 each,
real `RunRestoreSuite` 1, `CodexHomeSuite` 4, `JsonCheckpointSuite` 2, `RunModelsSuite` 1,
`SettingsContractSuite` 9 and architecture 26 across 13 suites: all 153 cases passed with no database skips.
The new shared JSON cases check every document role, malformed/unstorable rollback, JSONB member/number/string
forms and 40 generated nested typed checkpoint values on each twin. The previously blocked supervised retention
suite now executes and passes. The full format check, rejecting format canary and import audit of 25 Scala files
pass. No native build or frozen-answer replacement was performed.

Files for this coherent commit: automation-model `RunService` and `StepJournal`, and the two model fixtures;
automation-surface `RunDocuments`, the shared `AgentStateControllers` parser, `RunWording` and `RunModelsSuite`;
automation-config `RunDocumentConfig`/suite; server `Composition`, `Serving`, `RunStorage`, `ServerAnswers`,
the new `RunStorageJsonContract`, both run/step/quota fixture registrations, `RunServiceContract`,
`RunRestoreSuite` and `RunSupervisionReloadSuite`; settings reference and catalogue contract, ADR 0116/index,
configuration reference and this ledger. The mechanical argument insertions use §14.24's checked tool.
Failed-code attempt recording, broader retry/fault coverage, engine-owned replays and restored-density/native
evidence still follow; this part does not declare S7 accepted.

### 14.26 S7 failed code attempts and durable faults (branch `m9-s7b`, 2026-12-22)

A refused or unexpectedly failing code body rolls its owner transaction back, then records a failed attempt
through a fresh publication bracket. Continuation and the lease are checked again, so a stopped or fenced holder
cannot publish even a late failure. Failed attempts retain their number, zero model usage and rendered error;
a subsequent execution retries the failed checkpoint, and a completed checkpoint replays without another body.

Unexpected nonfatal code and workflow exceptions now pass through the injected error boundary. Production mints
an id from the server's id source, logs the exception under that id and persists public wording with the id.
The run's structured fault entry retains its id separately; private exception details are absent from durable
attempts and run errors. A workflow exception outside a step reaches Failed rather than leaving Running until
reconciliation. InterruptedException keeps the existing interruption/cancellation path. ADR 0086 records why
failure recording is a separate transaction.

Uncached local evidence: step twins 35 each; `RunErrorsSuite` 1; `RunStepsSuite` 8; `EngineSuite` 3;
`RunModelsSuite` 1; quota publication twins 3 each; real `RunRestoreSuite` 1; architecture 26 across 13 suites.
All 116 cases passed with no database skips. The three new shared cases prove owner rollback on refusal and
exception, failed-attempt retention followed by retry/replay, and durable workflow fault ids. Fixture argument
insertions use §14.24's checked AST tool. The full format check, rejecting format canary and import audit of
21 Scala files passed. No frozen run block, new deferral, enforcement change or native build
is claimed.

Files for this coherent commit: automation-model `RunSteps`, `RunErrors`, `RunFault`, `Engine` and their two
fixtures; automation-surface `RunWording` and `RunModelsSuite`; server `RunErrors`, `ServerAnswers`, `Composition`,
the new shared `RunFailureContract`, both step registrations, quota/control/generation/worker fixtures and the
existing error contract; ADR 0086/index and this ledger. Broader model retry/metadata/budget coverage,
engine-owned replays and restored-density/native evidence remain open.

### 14.27 S7 retry continuation across tenures (branch `m9-s7b`, 2026-12-22)

Correction: §14.29 supersedes this part's cross-execution prompt-feedback and final-pause assertions after direct
comparison with master. The historical test count below describes this part's head, not the corrected behavior.

The shared retry contract now replaces the holder and engine between pauses. A failed validation retains its
exact feedback and attempt number; the replacement retries it, checkpoints the successful model call and pauses
before the write. A third holder replays that completed call and finishes the still-dry run. The two model calls'
usage includes the failed attempt, the write body runs once, and its dry write is recorded without being performed.
A second case pauses after every failed validation, including the final permitted attempt: the next resume
fails with the saved validation words and makes no further call. Resume cannot reset the validation retry limit.

This also closes an audit gap exposed while checking retry boundaries: a code body that succeeds but produces
an unstorable checkpoint now rolls back and retains a failed attempt through the fresh fence. Public wording
now identifies exhausted validation retries, unreadable checkpoints and reordered checkpoints rather than falling
through to an unclassified problem. ADR 0087 records these boundaries.

Uncached local evidence: step twins 38 each; `RunStepsSuite` 8; `EngineSuite` 3; architecture 26 across 13 suites:
all 113 cases passed, with no database skips. The new checkpoint-refusal case checks the owner write rolled back
and the failed attempt retained its reason. The format check, rejecting format canary and import audit of seven
Scala files passed. These scripted execution contracts do not credit a whole frozen
pipeline block or substitute for production client/provider failure coverage, restored-density measurements or
native evidence.

Files for this coherent commit: automation-model `RunSteps`; automation-surface `RunWording`; server
`ServerAnswers`, the new shared `RunRetryContract`, `RunFailureContract` and both step registrations; ADR
0087/index and this ledger. Complete attempt metadata and typed step-error preservation, provider-failure usage,
resumed budget history, pipeline version checks and engine-owned replays still follow.

### 14.28 S7 adopted prompt hashes (branch `m9-s7b`, 2026-12-22)

The attempt owner now retains the adopted prompt_hash column through both stores, its domain record and the
public step record. The production model adapter records SHA-256 over the exact system prompt's UTF-8 bytes,
matching master's Prompt.hash; validation feedback changes the user prompt and leaves this identifier unchanged.
Legacy absence remains absent, and existing stored values are read without recomputation. Shared detail
Markdown shows a recorded hash for comparing the instructions used by attempts and runs.

AttemptRow's one SELECT projection and nested tuple now contain 21 fields in the same order. The additional
optional scalar uses only Magnum's precompiled tuple codecs; the library-infra fromTuple precedent and enabled
separation checking are preserved. Chimney carries the typed field into the wire record. No schema migration,
dependency pin, enforcement edit or new deferral is needed. ADR 0088 records the boundary.

Uncached local evidence: step twins 38 each; production `RunModelsSuite` 1 (both validation attempts retain the
known system hash despite changed feedback); `ToolLoopSystemSuite` 1 (three functional SHA-256/UTF-8 vectors);
`RunCatalogueSuite` 6; CLI `RunCommandSuite` 5; architecture 26 across 13 suites. All 115 cases passed with no
database skips. The full format check, rejecting format canary and import audit of 14 Scala files passed.
The new generated `contract/run-step-schema.json` is 1,497 bytes and covers the complete step response;
regenerating through `recordRunContracts` leaves the existing run-list and quota snapshots byte-for-byte unchanged.
No frozen run answer or native build is used for this evidence.

Files for this coherent commit: automation-model `ToolLoop.System`, `StepAttempt`, `RunSteps` and the new
`ToolLoopSystemSuite`; automation-infra `PostgresStepRepository` and stored `AttemptRow`; automation-wire
`RunInfo`; automation-surface `RunModels`/suite and `RunControllers`; server `StepJournalContract`,
`RunSurfaceContract`, catalogue/schema contract and capture entry point, plus the new schema resource;
REST reference, ADR 0088/index and this ledger. Typed step-error preservation, provider-failure usage,
resumed budget history, pipeline version checks, engine-owned replays and density/native evidence remain open.

### 14.29 S7 master-aligned pause and retry boundaries (branch `m9-s7b`, 2026-12-22)

Direct comparison with master exposed two mistakes in §14.27's new assertions. `RunCtx.attempts` starts a fresh
execution with its saved attempt count but local rejection feedback empty; words are appended by retries within
that execution. `Engine.execute` lets cancel/stall decide settlement, while a cooperative pause stops the next
step rather than replacing a final successful or failed outcome. The implementation and shared tests now follow
those behaviors. Stored attempt errors remain intact, completed model calls replay, and the final failed
validation outranks a simultaneous pause request and cannot be resumed. ADR 0089 partially supersedes ADR 0087.

Local uncached checks: step twins 39 each; `RunStepsSuite` 8; `EngineSuite` 3; `RunModelsSuite` 1; architecture 26
across 13 suites: all 116 cases passed, with no database skips. The additional shared case checks both final code
outcomes against a pause request. The format check, rejecting format canary and import audit of three Scala files
passed. No frozen fixture, lifecycle proof, enforcement rule or native build changes.

Files for this corrective commit: automation-model `Engine.Control.settled` and `RunSteps.modelAt`; server
`RunRetryContract`; ADRs 0087/0089 and index, REST reference and this ledger. Remaining work from §14.28 is unchanged.

### 14.30 S7 complete structured step errors (branch `m9-s7b`, 2026-12-22)

Attempts now retain the complete adopted error-entry document alongside rendered words. Both journals use the
existing Kindlings-derived Failure codec through a pure port, canonicalize the document before publication and
reject malformed entries without changing attempts or observations. Structured entries take precedence over a
plain fallback. Unknown groups, cases and nested data survive, including exact JSONB numeric scale. PostgreSQL
identifies an unreadable error column accurately. Code-fault entries retain their public fault id separately.

The public step record adds optional errorEntries, and shared detail Markdown includes the document. The generated
run-step schema was deliberately re-recorded: structural comparison with the previous snapshot confirms that
the optional nullable string is the only addition. No frozen engine answer was changed. ADR 0090 records the
boundary; these are complete stored-entry comparisons, not engine execution replay credit.

Local uncached checks: step twins 42 each, production RunModelsSuite 1, RunStepsSuite 8, EngineSuite 3,
RunCatalogueSuite 6, RunErrorsSuite 1, quota-publication twins 3 each, real RunRestoreSuite 1, CLI RunCommandSuite 5,
and architecture 26 across 13 suites: all 141 cases passed with no database skips. The full format check,
rejecting format canary and import audit of 20 Scala files passed. No native build or enforcement change occurred.

Files for this coherent commit: automation-model StepAttempt, StepJournal, RunSteps and its two model fixtures;
automation-infra StoredStepFailures, PostgresStepRepository and stored AttemptRow; automation-wire RunInfo;
automation-surface RunWording and RunModelsSuite; server RunErrors, RunStorage, ServerAnswers, StepJournalContract,
RunSurfaceContract, RunFailureContract, the new RunStepErrorsContract and both step registrations; the generated
run-step schema, REST reference, ADR 0090/index and this ledger. Provider-failure metadata, rejected answers,
resumed budget history, pipeline version checks, engine-owned replays and restored-density/native evidence remain
open.

### 14.31 S7 rejected answer retention (branch `m9-s7b`, 2026-12-22)

The production model bracket now retains the original decoded answer on a failed semantic validation, matching
master's RunCtx.attempts. Undecodable responses keep null output and their trace. Completed attempts still store
the validated output and are the only replayable checkpoints. A rejected answer therefore remains available for
comparison without suppressing the next model call. ADR 0091 records the boundary.

The adapter contract now executes a decoding failure, a semantic rejection and a successful answer, checking all
three recorded outputs, feedback, prompt hashes and replay without another client call. The replacement-holder
contract retains a rejected object on both twins, then retries it before replaying the completed attempt.

Local uncached checks: step twins 42 each, RunStepsSuite 8, production RunModelsSuite 1 and architecture 26 across
13 suites: all 119 cases passed, with no database skips. The full format check, rejecting format canary and import
audit of four Scala files passed. The first compile correctly rejected unformatted source; scalafmtAll repaired it
before the successful checks. No schema, snapshot, enforcement rule, frozen answer or native build changed.

Files for this coherent commit: automation-model RunSteps; automation-surface RunModels and its suite; server
RunRetryContract; ADR 0091/index and this ledger. Provider-failure metadata, resumed budget history, pipeline
version checks, engine-owned replays and restored-density/native evidence remain open.

### 14.32 S7 provider failures with observed progress (branch `m9-s7b`, 2026-12-22)

ToolLoop's new observed boundary retains completed calls, usage, tool results and the failed request's history
alongside the original provider problems. Its existing run API returns the same Left as before. The durable
adapter records the failed attempt through the publication fence before pausing with those original problems;
it makes no further validation retry in that execution. Initial or whole-runtime refusals invent no usage.
The structured error boundary supplies the attempt's error entries, and the token bracket revokes on exit.
ADR 0092 relates observed accounting to Q2 and distinguishes it from unknowable remote charges.

Local uncached checks: ToolLoopSuite 9, RunStepsSuite 8, production RunModelsSuite 2, step twins 43 each and
architecture 26 across 13 suites: all 131 cases passed, with no database skips. New cases cover a successful turn
and tool result followed by a provider failure, initial and whole-runtime refusals, token revocation, and a
replacement holder retrying a retained provider failure. The full format check, rejecting format canary and
import audit of seven Scala files passed. An initial compile rejected an illegal alternative pattern binding;
the corrected exhaustive cases and a corrected error-port test double pass. No snapshot or frozen answer changed.

Files for this coherent commit: automation-model ToolLoop/RunSteps and their suites; automation-surface RunModels
and its suite; server RunRetryContract; ADR 0092/index and this ledger. Resumed budget history, pipeline version
checks, engine-owned replays and restored-density/native evidence remain open. No native build or enforcement
change occurred.

### 14.33 S7 stopped runtime settlement (branch `m9-s7b`, 2026-12-22)

A command-line runtime's Failed or BudgetLimit finish now refuses decoding even when it left a schema-shaped
answer. The durable adapter records that failed attempt, including its reported usage and trace, and pauses
without another validation call. This implements the already recorded S5 finish behavior in migration §6;
it closes an implementation gap rather than introducing a new parity decision. A natural or turn-limited answer
still follows the ordinary decoder and validator.

The production failure contract now exercises HTTP failure, runtime failure and runtime budget stop with the same
usage and tool history. Both stopped runtimes deliberately supply a valid answer, and the assertions require a
failed checkpoint with null output, the original forced-finish reason, one call and token revocation.
ToolLoop's runtime test likewise supplies a valid leftover answer and requires a decoding refusal.

Local uncached checks: ToolLoopSuite 9, RunStepsSuite 8, production RunModelsSuite 2 (all three failure variants),
step twins 43 each and architecture 26 across 13 suites: all 131 cases passed, with no database skips. The full
format check, rejecting format canary and import audit of four Scala files passed. The first format invocation
caught a malformed test indentation; the corrected source passes scalafmtAll before compilation. No schema,
snapshot, frozen answer, enforcement rule or native build changed.

Files for this coherent commit: automation-model ToolLoop and ToolLoopSuite; automation-surface RunModels and
RunModelsSuite; this ledger. Resumed budget history, pipeline version checks, engine-owned replays and
restored-density/native evidence remain open.

### 14.34 S7 run-specific spending reads (branch `m9-s7b`, 2026-12-22)

StepJournal now exposes model spending for one run without reading message traces. Both twins include failed and
successful model attempts in the same checkpoint/attempt order, exclude code attempts and preserve configured
model, finish time, all four billed token counts and stored cost. A missing configured model is refused rather
than classified using an unqualified served-model name. PostgreSQL uses SpendRow's single seven-column projection
and precompiled tuple codecs; the startup window-history reader shares that projection unchanged in meaning.

The new shared cases check the complete projection, failed/retried attempts, code exclusion, empty history and
missing-model refusal while retaining the original attempt. Local uncached checks: step twins 45 each,
PostgresSpendHistorySuite 1 and architecture 26 across 13 suites: all 117 cases passed with no database skips.
The full format check, rejecting format canary and import audit of six Scala files passed. An initial history
test selector addressed automation-infra, which owns no such suite; the server's actual database suite was then
explicitly executed. No schema, snapshot, enforcement rule or native build changed.

Files for this coherent commit: automation-model StepJournal; automation-infra PostgresStepRepository,
PostgresSpendHistory and stored SpendRow; automation-surface RunWording; server StepJournalContract; this ledger.
Seeding resumed run budgets from this owner read follows. Pipeline version checks, engine-owned replays and
restored-density/native evidence remain open.

### 14.35 S7 durable run budget recovery (branch `m9-s7b`, 2026-12-22)

Production run clients now recover their per-run admission history from the journal before returning a client.
Recovery includes failed and successful metered attempts, uses the same weighted-cache-read calculation as live
settlement and retains historical stored USD rather than repricing it. A zero-cost metered attempt still counts
tokens. Plan attempts claim neither tokens nor USD, preserving the owner's S6 decision. Unreadable identities,
missing configured models and unpriced history fail closed. Both pinned-generation and ordinary composition
paths supply the journal. ADR 0093 records the boundary and the external-call/checkpoint limitation.

Admissions seeds each newly included cap's history once atomically, retaining open reservations and later
settlements while accepting a changed total cap. Model laws exercise repeated recovery, reservation preservation,
independent caps, weighting, stored cost and plan exclusion. The production-client contract on each storage twin
recovers two attempts into an exhausted cap, refuses before dispatch, does not double count on repeated recovery,
admits under a raised cap and recovers the original refusal with a fresh admission ledger.

Local uncached checks: AdmissionsLawSuite 11, SpendingLawSuite 9, step twins 46 each, production RunModelsSuite 2,
real RunRestoreSuite 1, RunSupervisionReloadSuite 3, quota-publication twins 3 each and architecture 26 across 13
suites: all 150 cases passed, with no database skips. The full format check, rejecting format canary and import
audit of eight Scala files passed. Initial test compilation caught initialization/capture issues in new fixtures;
tests now register after their fields initialize. Constructing the capability-bearing client after the pure
history lookup fixes the production capture error without changing a checker. No snapshot or native build ran.

Files for this coherent commit: automation-model Admissions, ReservingClient, Spending and the two model law
suites; server RunBudgetClients, Composition and StepJournalContract; REST/CLI references, ADR 0093/index and this
ledger. In-process database replacement still needs admission-ledger invalidation and recovery before calls resume.
Pipeline version checks, engine-owned replays and restored-density/native evidence remain open.

### 14.36 S7 admission recovery after database replacement (branch `m9-s7b`, 2026-12-22)

Maintenance invalidates model admission within its quiesced restore boundary and rebuilds global history through
the replacement database's supplied transactor before supervision resumes. Included run-cap markers, old history
and reservations are cleared, and subsequent run execution recovers that database's attempts even when its run id
collides with the old one. Reservation numbers keep advancing, so a stale handle cannot identify a new reservation.
Configuration or history-read failure leaves the ledger closed with NotRecovered. Ordinary configuration and
run-cap recovery cannot reopen it; client issuance, including plan clients, and standings fail closed. ADR 0094
records these Q2/Q3 boundaries.

The real process/backup/restore contract now warms old global and run history, holds a reservation and restores
the colliding-id queue. It verifies replacement history, a fresh reservation unaffected by the old handle and
the existing process-stop, ownership and stale-queue guarantees. A second database case refuses settings/history
failures and reopens only after a successful read. Model laws check closed admission, preserved handle identity
and refusal of both metered and plan clients and standings.

Local uncached checks: AdmissionsLawSuite 12, SpendingLawSuite 10, step twins 46 each, real RunRestoreSuite 2,
production RunModelsSuite 2, RunSupervisionReloadSuite 3, quota-publication twins 3 each and architecture 26 across
13 suites: all 153 cases passed, with no database skips. The full format check, rejecting format canary and import
audit of eight Scala files passed. The first new restore-fixture compile required named daily/monthly budget
arguments; those were corrected before the successful checks. No schema, snapshot, enforcement rule or native
build changed.

Files for this coherent commit: automation-model Admissions, ReservingClients and both model law suites;
automation-surface ModelWording; server ModelSpending, Composition and RunRestoreSuite; REST reference, ADR
0094/index and this ledger. Pipeline version checks, engine-owned replays, trace retention and
restored-density/native evidence remain open.

### 14.37 S7 registered pipeline versions (branch `m9-s7b`, 2026-12-22)

RunProgram declares its version; Engine admission records the registered value in durable specification metadata,
overriding an internal request's supplied value. The retained-generation adapter exposes that version and selects
the program again inside its execution bracket. A stored mismatch fails before starter resolution, client
construction or checkpoints. Legacy absent versions remain compatible, matching master's optional version check.
PipelineChanged and StarterMissing have explicit public wording. ADR 0095 records the boundary; no placeholder
program is registered in production.

The production adapter contract refuses a mismatch without changing attempts or calling the client, while the
legacy run still replays. Both store twins verify persisted admission uses the registered version. Local uncached
checks: step twins 47 each, production RunModelsSuite 2, RunWholeSuite 2, RunSupervisionReloadSuite 3, EngineSuite 3
and architecture 26 across 13 suites: all 130 cases passed, with no database skips. The full format check,
rejecting format canary and import audit of nine Scala files passed. An initial new fixture compile lacked its
optics import; it was added before the successful checks. No schema, snapshot, enforcement rule or native build
changed.

Files for this coherent commit: automation-model RunProgram and Engine; automation-surface RunPrograms,
RunWording and RunModelsSuite; server RunGenerations, Composition, ServerAnswers and RunRetryContract;
REST reference, ADR 0095/index and this ledger. Engine-owned replays, trace retention and
restored-density/native evidence remain open.

### 14.38 S7 fenced trace retention (branch `m9-s7b`, 2026-12-22)

Both journals now prune only messages strictly older than the cutoff under the current lease, preserving attempts,
checkpoints, errors, spending and run metadata. PostgreSQL uses the existing created_at column already written
from the attempt's finish stamp; the memory twin uses the same stamp. No projection, tuple codec or schema changes.
The engine prunes on reconciliation and after runs with an injected clock and an atomic interval claim inside
the lease fence. Reconciliation resets that interval after takeover or restore. Failures reach the existing
worker reporter. ADR 0096 records the behavior.

Production reads the existing agents.trace settings through live supervision policy. Nonpositive retention keeps
all messages, and a nonpositive interval becomes one minute, matching master. Trace settings reload atomically;
an invalid reload retains the installed generation. Shared cases check the exclusive cutoff, repeated pruning,
unchanged checkpoints and spending, stale-holder refusal, startup pruning and interval throttling after runs
with a changed policy. Configuration and graph cases cover keep-all, interval bounds and reload.

Local uncached checks: step twins 50 each, RunStepsSuite 8, EngineSuite 3, production RunModelsSuite 2,
RunSupervisorConfigSuite 3, RunSupervisionReloadSuite 4, real RunRestoreSuite 2, quota-publication twins 3 each,
and architecture 26 across 13 suites: all 154 cases passed with no database skips. The full format check,
rejecting format canary and import audit of 14 Scala files passed. Initial compiles caught a raw SQL row count
being treated as an Either and unnamed CAS arguments; both were corrected without changing any rule.

Files for this coherent commit: automation-model StepJournal, Engine, RunSupervisor, the new RunRetention and
the two model fixtures; automation-infra PostgresStepRepository; automation-config RunSupervisorConfig/suite;
automation-surface RunModelsSuite; server RunStorage, Composition, StepJournalContract and RunSupervisionReloadSuite;
REST/configuration references, ADR 0096/index and this ledger. Constructor argument insertions used §14.24's
checked tool. No snapshot, enforcement change, new deferral or native build occurred. Engine-owned replays and
restored-density/native evidence remain open.

### 14.39 S7 scripted native-entry-point smoke (branch `m9-s7b`, 2026-12-22)

Server --self-check now runs a database-free scripted engine before reporting success. It reads bundled settings,
takes an in-memory lease, checkpoints a model answer, pauses, resumes and replays that completed answer through
the production JSON checkpoint codec. The following code step records a dry write without performing it. Success
requires one model call, two completed checkpoints, unchanged dry mode and zero performed writes. The payload
uses an existing wire type's Kindlings-derived codec. The entry point supplies its clock and the JVM contract
injects one. No provider, database or production placeholder program is introduced. ADR 0097 records the boundary.

The existing CI native-hello command already invokes server --self-check, so its native run now exercises this
script and fails if the run check fails. No workflow, native metadata or build rule was changed. The new
NativeRunCheckSuite passes on the JVM against the actual bundled resources. RunCatalogueSuite 6, RunWholeSuite 2
and architecture 26 across 13 suites also pass: 35 focused JVM cases in total. The format check and rejecting
format canary pass; the import audit passes over three Scala files after correcting import-group ordering.
Initial compiles corrected the bundled-reference type, error aggregation and clock injection rather than
weakening their boundaries.

Files for this coherent commit: server Serving, histmersionServer and the new NativeRunCheckSuite; ADR 0097/index
and this ledger. No local native-image build ran, and this head was not pushed, so the native execution itself is
still unverified CI evidence. Engine-owned frozen projections and restored-density measurements also remain open.

### 14.40 S7 causal frozen engine projections (branch `m9-s7b`, 2026-12-22)

The new RunReplayContract executes engine operations on both storage twins and compares 23 engine-owned job
fields against five unchanged AgentEngineSuite blocks: queued cancellation, person-run interruption after
takeover, unattended recovery followed by cancellation, the second resumable stall and the third terminal stall.
It compares pipeline/version, target/kind/citekey, configured model, budgets, parameters, dry mode, origin,
goal/parent/acquisition/manager context, status, complete errors, progress, warnings, result and presence of
resume/heartbeat stamps. Frozen timestamp masking and minute wording are retained. The typed USD column compares
by decimal value; arbitrary JSON documents retain their separate exact canonical-storage checks.

Requests use master's fixture inputs, and final rows are produced by actual admission, control, reconciliation
and watchdog paths. Expected final rows are never seeded. Watchdog replays run and stop real process trees for
two and three attempts on fake clocks, preserve the complete error data and warnings, and assert no stalled step
was checkpointed. The fixture owns its process watchers within its capture scope.

These are field projections, not whole-block credits: sources, logs and library effects are not exercised here.
The existing manifest assigns all 31 AgentEngineSuite blocks to S9; their notYet states and frozen bytes are
unchanged. No owner or prerequisite was reassigned. AutomationLedgerSuite continues to verify that manifest.

Local uncached checks: step twins 55 each, AutomationLedgerSuite 4, real RunRestoreSuite 2 and architecture 26
across 13 suites: all 142 cases passed, with no database skips. The full format check, rejecting format canary and
import audit of four Scala files passed. Initial fixture compilation corrected typed-entry rendering, preserved
optional sort keys, moved process construction into its owner and avoided a field-initialization hazard. Initial
memory comparisons exposed only the fixed-scale money representation; the explicit numeric comparison now checks
its value on both twins without rewriting the capture.

Files for this coherent commit: the new server RunReplayContract, both step registrations and RunWatchdogFixture;
this ledger. Whole S9-owned pipeline blocks remain uncredited, and the reported-model/list parity correction
identified while reading master follows. Restored-density and native execution evidence remain open.

### 14.41 S7 master-aligned model identities (branch `m9-s7b`, 2026-12-22)

Reading master's AgentRepo.usedModel and runFacets exposed another parity mistake: run filters use jobs.model
and each step's configured model, not actual_model. The summary previously preferred the served name, which lost
configured step references and could invent a provider from an unqualified legacy name. Both summary twins now
collect configured step references. The production adapter retains the reported name verbatim in actualModel
rather than adding the configured provider. Existing stored values remain unchanged. ADR 0098 corrects ADR 0114
and §14.21; the REST, MCP and CLI references state the distinction.

The new shared case uses configured run and step models, an unqualified legacy served name and a qualified
reported name. It checks exact model/provider facets, configured-step filtering and refusal of a served-only
match, while detail retains both reported spellings. Adapter tests check raw names through validation retries,
provider failures and failed/budget-stopped command-line attempts.

Local uncached checks: step twins 56 each, production RunModelsSuite 2, RunCatalogueSuite 6, NativeRunCheckSuite 1,
CLI RunCommandSuite 5 and architecture 26 across 13 suites: all 152 cases passed with no database skips. The full
format check, rejecting format canary and import audit of seven Scala files passed. Public schemas, snapshots,
frozen captures, row codecs and projections' column order are unchanged. No native build or enforcement change.

Files for this corrective commit: automation-model StepSummary; automation-infra stored SummaryRow;
automation-surface RunModels and its suite; server RunReadContract, RunRetryContract and RunSurfaceContract;
the three run reference pages, ADRs 0098/0114 and index, and this ledger. Remaining acceptance evidence is the
cache-off lifecycle proof/final regression, restored-density admission/progress measurements and native execution
on this head. Whole S9-owned pipeline captures remain outside these projection claims.

### 14.42 S7 command-line run diagnostic (branch `m9-s7b`, 2026-12-22)

The initial §14.39 harness supplied its answer directly and did not exercise a command-line runtime. The server
self-check now admits and resumes through RunControllers, calls production RunModels with its scoped token,
and reaches the real Claude-code plugin through discovery, registration, command grants, PluginModelClients,
PluginStepClient and the streamed launcher. A temporary executable consumes the prompt and emits a fixed stream;
the durable attempt must retain its reported model and observed input usage. The completed checkpoint replays
after resume, and the following dry code write remains unapplied. No installed AI runtime, credential, provider
request, database or production placeholder program is used. HTTP is refused; temporary files and homes stay
within their owned scope. The diagnostic reads its bounds and token grace from bundled settings.

The broader CLI runtime regression exposed an obsolete inline-retention assertion at
CliRuntimesSuite's `assert(!place.files.exists(old) && place.files.exists(recent))`. Its contract now checks that
the answer returns while the old transcript still exists and no vacuum ran, then explicitly drives the separate
CodexHome tick and checks deletion and vacuuming. A callback accepts the borrowed home without returning it.
Initial compiles corrected named bounds, configuration rendering and capability ownership at those boundaries;
no checker setting or rule changed. ADR 0097 records the completed diagnostic path.

Local uncached checks: NativeRunCheckSuite 1, CliRuntimesSuite 5, RunCatalogueSuite 6, RunWholeSuite 2 and
architecture 26 across 13 suites: all 40 cases passed. The import audit passes over all 147 Scala files changed
since the codec reduction. The aggregate test compilation and all 198 enforcement canaries also passed before
the final controller addition; aggregate compilation is repeated with the final checks below.

Files for this coherent commit: server RunCheckClients, Serving, NativeRunCheckSuite and CliRuntimesSuite;
ADR 0097 and this ledger. The existing native-hello CI command invokes this entry point. Its JVM regression and
the final aggregate checks are recorded below; native execution on this head still requires CI. No local native
build ran, no push was made, and no workflow or native metadata was edited.

### 14.43 S7 final local verification and evidence boundary (branch `m9-s7b`, 2026-12-22)

The final SQL audit tightened the original library-style scalar INSERT bindings to the brief's tuple groups.
Attempt identity, usage, observed stamps/model and optional metadata bind through precompiled groups of three
or four fields. Trace writes bind the same three groups as TraceRow.Tuple and reuse TraceRow.columns.
PostgreSQL row expansion selects the bound groups into scalar INSERT columns; JSONB fields keep explicit SQL
casts. Stable inferred tuple bindings initially selected Magnum's generic TupleNCodec and failed at
DbCodec.scala:538 with `Found: IArray[DbCodec[?]]^{any}; Required: IArray[DbCodec[?]]`. Explicit tuple expressions
select the precompiled codecs instead. Column order, adopted storage and both twins' observable order are
unchanged. No row codec is derived; ADR 0101 records the read/write shapes and Chimney's flattening limitation.
The final tuple-binding regression reran both run, step, lease and quota twins, restore and the JVM diagnostic,
the codec suites and architecture: 190 cases across 25 suites passed with zero failed or ignored cases. Aggregate
Test/compile, the full format check with its rejecting canary and the 147-file import audit also passed.

All unblocked implementation in this continuation is committed. This is not full S7 acceptance: the restored
live-density measurement and native/required CI evidence described below have not been obtained. Each preceding
part records its files and checks; the commit index below identifies the concrete subjects used for those parts.
No WIP replacement, push, branch change, enforcement edit or additional separation deferral was used.

Final uncached testOnly executions cover 73 distinct suites and 632 cases, with zero failed or ignored cases:

| group | cases | evidence |
|---|---:|---|
| automation model, infrastructure and surface | 78 | lifecycle, replay, tokens, leases, budgets, provider/runtime failures, canonical codecs and background retention |
| automation configuration | 11 | supervision, watchdog, read/document limits, spending and step settings |
| server | 183 | run twins 12 each, step twins 56 each, lease twins 7 each, quota twins 3 each; restore 2, reload 4, catalogue 6, whole adapter 2, errors 1, spend history 1, OpenAPI 3, MCP 2, command-line runtimes 5 and native-entry-point JVM diagnostic 1 |
| CLI | 5 | typed run requests, immediate acknowledgements, follow and deadline behavior |
| settings contract | 9 | complete reference catalogue and the added run settings |
| architecture | 26 | 13 cross-project suites |
| related owner contracts and adapter laws | 122 | jobs twins 18 each, starter 2, stored entries 5; graph 22, wakeup 2, owned work 2; streamed processes 13, launching processes 11, services 7; command grants 6; watchdog 3, progress 2, reservations 6 and verified tally laws 5 |
| enforcement canaries | 198 | compile/type/capture/build, plugin safety, generation and safety markers |

Affected compile tasks and aggregate Test/compile pass. Test databases used the guarded test cluster on port
55473 with scratch names ending `_test`; no database suite skipped. The full format check and deliberately
unparseable rejecting canary pass. ImportConventions checks all 147 changed Scala files with no changes required.
Gitleaks over next-base..HEAD found no leaks. The existing refactoring-fixture formatting commit is also recorded
in .git-blame-ignore-revs. Protected enforcement/compiler/canary/.github paths have no diff since the reduction.

The final related-owner command initially selected util-plugins-infra, which defines no tests; that empty selection
is not counted. The correct util-plugins-host/GrantedAiRunSuite was then run and all six cases passed. Earlier
aggregate syntax `root/Test/compile` failed with `Not a valid command: root`; the actual aggregate Test/compile
was subsequently run successfully. The diagnostic's corrected compile/test failures are recorded in §14.42.

Fresh proof, with the worktree's previous sbt server shut down first:

```text
sbt --server -batch -Dhistmersion.verify.fresh=true 'automation-verified/verify'
```

The environment-preserving server form used GraalVM Community Java 24 and sbt 2.1.2. The task exited zero and
generated a new report: 493 conditions, 460 Valid and 33 Trivial, zero ValidFromCache, invalid, unknown, inconclusive
or timed-out results. Of these, 117 belong to lifecycle sources: 113 Valid and 4 Trivial. All 12 measure-decrease
and two non-negative-measure conditions are Valid; lifecycle contributes one of each. The command sets
vc-cache=false through the existing fresh-proof option. Build-task disk-cache statistics do not count as verifier
cache credit. Startup's optional git-description probe emitted `fatal: No names found, cannot describe anything.`;
the build loaded and the verifier task completed successfully afterwards.

| proof pin | value |
|---|---|
| shipped automation verified source tree | `d06d3a42ec6f6a9a79844a6875e809bb2ceea5a1` |
| lower kernel verified source tree | `738cb2455cf627600ac635b616ed5579ef2dede3` |
| lower util-data verified source tree | `6d2e950b26ae7b0b661a2984bb99501b2bae2e5c` |
| lower util-jobs verified source tree | `8aa803897074aa1e8a3fcd38fd7b0c8cdd6c332f` |
| Stainless / fork compiler | `0.11.2` / `3.10.1-RC1-bin-20260903-e1f9361-NIGHTLY` |
| Stainless library sources SHA-256 | `29ab916e1ad741b259874fa91a86b739a8fa544e3620abc0538454a6afd656ba` |
| solver | `nativez3`, macOS arm64; libz3 SHA-256 `6471770d9ed3d93de278c071655bed392a958b3beb21df29969095161c024378` |
| solver JNI SHA-256 | `3dc731e2522b2100a2353d9fa120c4781d2e614ff0d1094973a466cc55e42a9f` |
| generated report SHA-256 | `b361163d2f6687b40f8e0c988b41fbb3494d35696bf67a6b1eda9ae78606209d` |
| generated configuration SHA-256 | `cfb49926c3882a50d6741cb1044bc0bf36cf6931e494e55d9f7936eae9589330` |

The fresh report is retained as target/s7-fresh-proof-report.json; the generated configuration is under
target/out/jvm/scala-3.10.2-RC2/automation-verified/stainless. Configuration:
timeout 60 seconds, solvers nativez3, check-measures=yes, infer-measures=yes, sat-precond=all; the task supplies a
50-million Z3 resource-unit limit. The ordinary product compiler remains 3.10.2-RC2. No verified source or proof
rule was changed in this continuation. These proofs establish the shipped tables and replay decisions; the
process, database, rollback and concurrency claims come from the contracts above. External billing across an
external-call/checkpoint crash window is not claimed to be exactly once.

Four generated contract files were added: run-operations.txt, run-list-schema.json, quota-guard-schema.json and
run-step-schema.json. Later step-schema changes add the optional promptHash and errorEntries fields. Existing
contract snapshots and all frozen oracle bytes remain unchanged; OpenAPI/MCP and the contract catalogue pass.
The REST, MCP and CLI references were updated with their corresponding implementation commits.

Remaining acceptance evidence is concrete. No populated dump was found in the worktree, and capture.md supplies
no populated twin. A read-only count against the supplied test database found zero sources, articles, jobs,
agent_steps, agent_messages and queue_items. It cannot establish admission/progress latency at the inventory's
live density. A populated backup path or eligible `_test` database on port 55473 was requested; none has been
provided. No tiny-fixture timing is substituted. The command-line diagnostic passes on the JVM and is reached
by the existing native-hello CI command, but native and required CI on this head are unverified: this task forbids
pushes and local native builds, and neither was attempted. Existing whole-pipeline replay blocks assigned to S9
remain notYet; the five causal engine projections in §14.40 do not claim sources/logs/library effects or whole-block
credit. No owner rule decision or new deferral is requested.

Commit index after the reduced blocker; each part above gives its file map:

| ledger part | commit(s) | subject or coherent result |
|---|---|---|
| 14.3 | `f4a1ccb8b9` | Decode durable step rows with Magnum tuple codecs |
| 14.4 | `363951bfe0`, `52c20eba71`, `708b42ba17`, `7311fa5964` | Wire durable storage, retain parallel captures, bracket model tokens and record verification |
| 14.5 | `d4db8700a3` | Persist run starters independently of attribution |
| 14.6 | `54017003ce` | Wire run programs through fenced model execution |
| 14.7 | `af7c46c625` | Prove lease loss stops owned process trees |
| 14.8 | `78d2fa258f` | Pause stopped runs before accepting late results |
| 14.9 | `58469f561b` | Bound durable dispatch by registered programs and pool width |
| 14.10 | `de57abc685` | Read live settings through a retained caller generation |
| 14.11 | `680f54268a`, `a919e06aeb` | Supervise durable runs across restore and settings reload; format tracked sources |
| 14.12 | `ad5dc75c1f` | Retain adopted run metadata and serialize supervision notes |
| 14.13 | `dd862c1912` | Observe run progress through model and process boundaries |
| 14.14 | `64a19c0ad2` | Preserve canonical structured errors in durable run records |
| 14.15 | `a71b196082` | Stop stalled runs through live fenced supervision |
| 14.16 | `17e5a0cf2f` | Retain queued run generations until execution or release |
| 14.17 | `4e9c078a22` | Apply reloaded run capacity on each worker tick |
| 14.18 | `9d19d81f0e` | Publish run state and observations in one lifecycle CAS |
| 14.19 | `7133e313e0` | Fence run controls and retain each admission independently |
| 14.20 | `fe2b856065` | Expose durable run operations through REST MCP and CLI |
| 14.21 | `0899b1ffdd` | Read run usage without loading message traces |
| 14.22 | `4e04cd950d` | Page and facet durable runs across public surfaces |
| 14.23 | `385d888eda` | Fence quota reports through live step authority |
| 14.24 | `da6cb5fafa`, `8161ced1c4` | Add a checked call argument refactoring tool and format its fixtures |
| 14.25 | `8833b94942` | Canonicalize durable run documents before publication |
| 14.26 | `7b4225ac93` | Record code failures after rolling back owner writes |
| 14.27 | `a3f6458e1c` | Retain checkpoint failures and retries across run resume |
| 14.28 | `ed9234d794` | Retain system prompt hashes on durable attempts |
| 14.29 | `5f86eba546` | Align run pause and retry continuation with master |
| 14.30 | `4bf059e5c6` | Preserve complete structured errors on step attempts |
| 14.31 | `cfebbd566d` | Retain rejected model answers on failed attempts |
| 14.32 | `7debe5c0e7` | Record provider failures with observed model progress |
| 14.33 | `bd54527493` | Pause failed and budget-stopped runtime attempts |
| 14.34 | `539f04e5fe` | Read durable run spending without loading message traces |
| 14.35 | `e24f54976a` | Recover run budgets from durable model attempts |
| 14.36 | `9b14a4f460` | Rebuild model admission after database replacement |
| 14.37 | `93e488d49a` | Bind durable runs to their registered program version |
| 14.38 | `0e36ab29e2` | Prune durable run traces through the current lease |
| 14.39 | `a06a99728e` | Run scripted checkpoints in the native server self-check |
| 14.40 | `ac63c666fc` | Replay frozen engine-owned run projections on both stores |
| 14.41 | `9b41ec6ef3` | Retain served names and filter configured run models |
| 14.42 | `f053844b2a` | Exercise scripted CLI checkpoints in the server self-check |

Files for this final tuple-binding and verification commit: automation-infra PostgresStepRepository, ADR 0101,
this ledger and .git-blame-ignore-revs. Its subject is `Bind durable attempts through precompiled tuple codecs`;
no unfinished implementation or proposed code commit is hidden in the working tree.

## 15. S8: atomic approval decisions and owner effects (branch `m9-s8`, 2026-12-21)

Based on S7's first part, `695f970807`. Q7 publishes the final decision together with transactional owner writes;
there is no intermediate approved claim. No schema or enforcement changes, paid calls, frozen-answer re-records,
pushes or pre-push queue submissions were made.

### Implementation and recovery

- `ApprovalService` and its PostgreSQL/in-memory twins open immutable proposals, deduplicate run/step proposals,
  retain evidence and creator, find a decision by step and close open waiting approvals on cancellation. A row lock
  claims an open approval; a final compare-and-set settles it exactly once. Repeating or losing the claim cannot run
  the owner effect. Equal creation instants are ordered by descending id, with stored instants at microsecond precision.
- `Savepoints` extends the existing shared transaction mechanism without a new table or approval state. A declared
  effect failure rolls back owner writes to the savepoint while keeping the approval lock, then publishes `failed`
  with every rendered problem. An exception/crash rolls back the claim and owner writes, leaving the approval open
  for recovery. A later outer refusal rolls back the final decision too. Memory checkpoints and PostgreSQL
  savepoints obey the same contract; tracing preserves that capability.
- Source status/edge effects call the owning source service with the decider's library-write authority and the
  stored proposer's creator. They validate the immutable payload and any recorded current status. An edge proposal
  changes only the edge; a status proposal changes only the status. The article-filter effect calls the owning
  writing service with research-write authority. Article-plan approval validates and records the decision for S11's
  manager. Goal-plan/article-publication approvals are blocking decisions for the run's later continuation.
- `ApprovalPhase` proves terminality, exactly-once settlement and the manual gate; production state/policy code uses
  those decisions. `DecisionPolicy` partitions automatic/person buckets by mode, hold and authority, and derives
  deadlines from proposal creation plus live `auto-wait`. Runtime automatic authority is empty: no unattended
  decision borrows a person's grant or impersonates a system principal.
- List, decide, digest and bounded decide-all share `ApprovalControllers` across REST, MCP and CLI. Lists have stable
  cursors and facets that omit only their own filter; run facts come from a port rather than a second run store.
  Bulk preview writes nothing; applying uses one short transaction per approval. Digest currently groups open rows
  by kind/actor, with ids, oldest instants and subject counts. The new `contract/approvals.tsv` pins paths, commands
  and permissions. Existing frozen MCP/settings fixtures stay unchanged; comparison code names the additions.

[ADR 0099](../../docs/adr/0099-atomic-approval-decisions.md) defines recovery before activation. No nontransactional
effect is registered. Enabling one requires an idempotency/reconciliation protocol covering every crash window;
any required schema change must go to the owner first. Blocking-run recovery must reread the durable decision by
run/step, including a decision made before waiting; an optional wake-up cannot be its only delivery mechanism.

### Mechanical evidence

The focused checks use uncached `testOnly`, a fixed clock, and scratch databases ending `_test` on port 55473.
They exercise the production services and owner repositories, including concurrent claims and owner-state rollback.

| Check | Result |
|---|---|
| `ApprovalServiceContract` on `InMemoryApprovalSuite` and `PostgresApprovalSuite` | 15 per twin: one effect/final decision, failed owner rollback, rejection, crash/recovery, outer rollback, eight competing deciders, immutable run/step deduplication, decide-before-wait, cancellation, ordering, invalid/missing rows, cursors/facets, run-facts adapter, Unicode facet order, bounded bulk preview/apply |
| `ApprovalEffectsContract` on both twins | 7 per twin: real source writes, owner-permission refusal, stale subject, corrupt payload, edge/status isolation; real article-filter publication and article/version/final-decision rollback |
| `ApprovalSurfaceSuite`, `ApprovalCommandsSuite` | 3 and 2: operation snapshot/composition, actual REST/MCP decisions and rendered source key, CLI projection |
| `DecisionPolicySuite`, `ApprovalConfigSuite`, `SettingsContractSuite` | 4, 2 and 9: terminal laws, manual/hold/authority partition, deadline/live-policy/timezone cases, microsecond instants and settings bounds/catalogue |
| `SavepointsSuite`, `PostgresSavepointsSuite` | 5 and 1: recovery, nested/swallowed failure, new cells and retained outer transaction |
| `InMemorySharedTransactionSuite`, `PostgresSharedTransactionSuite`, `LogTablesDbSuite` | 18, 19 and 2: existing shared owner transactions and adopted approval/creator columns |
| `AgentToolboxSuite`, `AgentMcpSuite`, `OpenApiContractSuite`, `McpContractSuite` | 7, 6, 3 and 2: shared registry regressions and exactly the declared MCP additions |
| automation-verified | 522 verification conditions valid, including the approval lifecycle/manual gate |
| Architecture and compilation | `architecture/testOnly *`: 26 checks in 13 suites; root `Test/compile` |

All 127 focused tests and all 26 architecture checks passed; root `Test/compile`, the format check (including its
failure canary), import conventions on all 41 changed Scala files, and gitleaks passed. The fixtures were not
re-recorded. The additional real article-owner rollback tests initially exposed a Scala rechecker crash for an
explicit `Left[Problems, Unit]`; the fixture now uses the existing transaction-refusal pattern and both twins pass.

### Acceptance boundaries and owner decisions

Frozen whole-run answers newly matched: **0/3** of the plan's approval/automatic/decide-before-wait engine blocks.
They remain `notYet` in the ledger above: their execution owner is S9 after S7's engine, with goal/article
continuations in S9/S10. These direct contracts and proofs establish the S8 building blocks without awarding oracle
credit to synthetic final states. No original answer was changed.

- S7 still supplies `ApprovalService.Runs.facts` from its run service, cancellation calls to `closeForRun`, waiting-run
  reconciliation through `forStep`, and actual checkpointed continuations. The runtime adapter currently answers
  `ApprovalService.Refused.RunsUnavailable` for any nonempty run-id set (503, `approval run facts are unavailable`);
  a run-backed list fails explicitly rather
  than dropping goal/manager matches. Runless reads and direct decisions are available. S8 does not build a worker,
  retry service, run token or quota guard.
- Q5's system-principal/least-privilege role integration is absent on this base (`Principal` has Person, Local and
  Anonymous). Unattended activation remains disabled. #148/#72's pure partition/deadline projections are covered;
  their live automatic decisions and timed passes remain S13's integration, so neither issue is marked finished.
- S11 supplies manager hint effects and article-plan consumption; S13 supplies digest ticks/worklog, manager-held
  counts, last-written and goal-plan-wait projections. The current digest does not relabel an approval hold as a
  manager hold or fabricate those facts.
- The restored-density interactive read/decision target of ≤100 ms is **unproved**. The list currently materializes
  the ordered snapshot and awaits the production run-facts adapter; small scratch contracts are not performance
  evidence. Native items are **CI-proved** by the required native job, not by a local run; that CI result is not
  claimed here.

The three new M9 S8 rows in migration §6 name transport shapes/commands, positive limits and `auto-wait`, and
stale/corrupt/failure recovery differences. Each is marked **accepted (owner, 2026-12-20, bulk; veto later)**. Q7's
existing owner decision is retained. There is no new schema or enforcement decision for the owner.

### Commit boundaries

1. **Add recoverable savepoints to shared transactions**: eight files under util/database model/infra and
   util/log infra, including the two new savepoint suites. Shared support required to preserve a failed final
   decision without publishing partial owner writes.
2. **Publish atomic approval decisions on every surface**: automation config/model/infra/verified/wire/surface,
   source and research owner effects, server composition/answers/registry, CLI and server contracts, the new approval
   snapshot, settings defaults and named settings/MCP comparison additions. No frozen fixture is rewritten.
3. **Record S8 approval evidence and integration gaps**: this acceptance section, the three migration rows,
   ADR 0099/index and the REST/MCP/CLI/configuration reference additions.

### 15.1 S8 durable run integration (branch `m9-s8`, 2026-12-22)

The earlier S8 work was brought onto S7b's durable engine with signed cherry-picks: `edfc5bdc33`
(`67d5f9484a`), `71214471b0` (`1dc0493cd7`) and `67c932b5de` (`2aed3ced72`). Conflict resolution retains both
the run and approval registrations, settings and reference pages. The approval decision ADR is numbered 0099;
S7b's existing ADR 0101 remains intact. The implementation starts from S7b head `f2c539d6e5`.

The continuation connects the existing services rather than adding a worker or a second run store:

- `RunSteps.approval` opens an immutable step proposal under its explicit proposer creator, returns `waiting`
  without holding a worker, and checkpoints a terminal decision before its continuation. Dry steps open nothing
  and record their skipped proposal and owner write. The stored decision has its own derived codec and Chimney
  conversion; no JSON codec is derived on the domain record.
- The existing worker rereads waiting approvals on its normal tick. A new holder recovers a decision without an
  in-memory wake-up, including a decision made before the move to waiting. Cancellation closes open step approvals
  in the run's shared transaction. A cancellation between the readiness read and publication prevents requeueing
  without treating the lost race as a worker failure or retaining an admission for a terminal run.
- `ApprovalRunFacts` supplies the durable goal and manager facts. Run-specific approval reads use creation time
  then id, oldest first, in SQL and memory. Bulk decisions now use that same chronological ordering even if the
  injected clock moves backwards. The repository shares one row projection and binds the open-state vocabulary.
- `ApprovalService.propose` opens, applies and records configured automatic proposals in one shared transaction.
  An admitted person's run uses only its recorded starter's current research and owner permissions; manager or
  unknown origins and missing authority do not borrow that person's automatic authority. Manual and held policy
  leave the proposal open. Automatic failures retain their failed state and automatic decision facet. Bulk output
  puts failed effects in `failed`, not in the successful decision ids.
- REST, MCP and CLI keep one controller and settlement implementation. Input schemas expose decision/state
  vocabularies and positive limits; Markdown includes the decision actor and any decide-by instant. The three new
  schema snapshots are generated deliberately by `recordApprovalContracts`. Existing snapshots remain unchanged.

Current master is `f232071fa7072d3f20034f6d10282f415a25abc8`. Its recorded AgentEngineSuite has SHA-256
`27d8c2a8d5c94cc23357435a9495dbb65b0b7a2f21075e1a71f3eb3347fc80d5`; its approval rows omit creator.
The four verbatim approval rows from the three S8 sections are retained in `m9/reference/approval-records.txt`
(SHA-256 `4d7766ba50868f1191639ca5ad380f8b6f7ea5f023830e19e40b60cf31b71373`). An exact extraction comparison
passes. Tests also retain the stronger original S0 comparisons, including every creator field. No frozen answer is
rewritten and no response array is sorted in a normalizer. JSON objects compare members by name. The creator
projection omits absent outer fields, matching `StoredCreator.column` and master; nested agent nulls remain
significant. These representation rules apply to both twins and preserve every non-null creator field.

The two source-effect replays call the actual owner service and compare complete approval-row projections.
The scripted decide-before-wait replay exercises durable recovery and compares the decision output and approval
row. Its `{"zz":1}` payload is not a valid production publication proposal: a separate test uses production
StoredProposals/ApprovalSettlement and checks the accepted Q7 difference, `failed` with the immutable payload
retained and no continuation applied. These are projection checks, not whole workflow/source/log-trigger credit;
the corresponding whole-block ledger entries remain unchanged.

Files for the implementation commit: automation model Engine, RunSteps, RunApprovals and ApprovalService;
infrastructure ApprovalDecision/ApprovalCheckpoint and their suite, PostgresApprovalRepository; the existing
automation-model EngineSuite halt fixture; surface
ApprovalControllers, ApprovalOpening, ApprovalRunFacts, ApprovalSettlement, RunApprovalStore and RunWording;
wire Approval/ApprovalOperations; server Composition/RunErrors, approval contracts/replays/capture/surface suites,
the two run-approval twins and RunReadContract; SettingsContractSuite's merged additions ordering; the current-master
reference extraction and new schema snapshots;
ADR 0099 and the REST/MCP/CLI/configuration references. This ledger continuation belongs to its evidence commit.

The new snapshots are `approval-query-schema.json`, `approval-bulk-schema.json` and
`approval-page-schema.json`. Query and bulk snapshots expose the existing state/decision vocabulary and
`minimum: 1` for limits; page includes creator variants and approval actor/deadline. They add three files;
existing contract snapshots and frozen captures are unchanged.

The §15 historical gaps concerning missing S7 integration are resolved by this continuation. The remaining
boundaries are explicit:

- No restored populated backup or eligible restored test database was supplied. The ≤100 ms live-density
  read/decision target remains unproved. Listing materializes the ordered approval snapshot, and run facts read
  the run-service listing; small scratch contracts establish correctness, not density or latency.
- `Principal` still has Person, Local and Anonymous. Person-started automatic decisions use that starter's
  current permissions. Unattended activation remains disabled pending the already planned Q5 system role.
- S9/S10 own real workflow/goal/article continuations, S11 owns hint effects and article-plan consumers, and
  S13 owns digest ticks/worklog, manager holds and unattended passes. This continuation does not move those
  pre-existing assignments or award whole-block oracle credit.
- No architecture edge, rule change or schema migration was needed. No new owner design decision is requested.
  No push or local native build was performed; required CI and native evidence are not claimed for this head.

During validation, the first focused run reported `values are not the same` for creator/proposal JSON:
object-member order and absent outer creator fields differed from the in-memory encoding. The named projection
above fixes that comparison without changing stored data or recorded answers. The six PostgreSQL authority/origin
cases initially shared one test and reported `java.util.concurrent.TimeoutException: test timed out after 30 seconds`;
each combination is now a separate test, with the original timeout retained. The comparison helper also briefly
failed compilation with `[E007] Found: Vector[(String, Json)]; Required: (String, Json)`; its two `Json.obj` calls
now expand the varargs correctly. `[E209] interpolation uses toString` in the parameterized test name was fixed
by rendering the optional origin explicitly. The resulting long test name first produced
`[E-FORMAT] server (test): a source is not formatted`; standalone scalafmt wrapped it and the full format check,
including its failure canary, passed before the final test run. No enforcement suppression or test skip was introduced.

The wider automation-model test compile found `[E029] Pattern Match Exhaustivity Warning` for `Halt.Wait` in
EngineSuite's old scripted error renderer. Its explicit unexpected-halt branch now includes waiting; production
and server renderers already handle waiting. The completed focused server and infrastructure checks remain valid;
the remaining regression tasks were resumed after formatting that test-only correction.

SettingsContractSuite then reported an additions-order mismatch: the conflict resolution put
`histmersion.agents.watchdog.stall-grace-minutes` before the four approval settings, while the actual bundled
catalogue declares approvals first. The expected additions list now preserves that actual order and both sets of
keys. The original settings snapshot and product catalogue are unchanged.

Final uncached `testOnly` evidence uses the configured test cluster on port 55473 and scratch databases ending
`_test`. The latest successful result for every selected suite is **606 cases in 98 suites, zero failed and zero
ignored**:

| Check | Result |
|---|---|
| ApprovalServiceContract, both twins | 21 per twin, 42 total |
| ApprovalEffectsContract with recorded-answer projections, both twins | 9 per twin, 18 total |
| RunApprovalContract, both twins | 13 per twin, 26 total; restart/rejection, strict corrupt-payload failure, decide-before-wait, proposer attribution, cancellation/rollback/read race, dry writes, six authority/origin combinations and chronological bulk preview |
| ApprovalSurfaceSuite | 4; actual REST/MCP, input refusals, registration and three new schema snapshots |
| automation-infra/testOnly * | 60 in 10 suites, including the two ApprovalDecision codec cases |
| automation-model/testOnly * | 180 in 31 suites |
| automation-surface/testOnly * | 22 in 7 suites |
| automation-config/testOnly * | 27 in 13 suites |
| InMemoryStepSuite, PostgresStepSuite and related server regressions | 57 per step twin; AgentToolbox 7, AgentMcp 6, OpenApiContract 3, McpContract 2, RunErrors 1, RunCatalogue 6, JVM NativeRunCheck 1 and LogTablesDb 2; 142 total |
| ApprovalCommandsSuite, RunCommandSuite | 2 and 5, 7 total |
| SettingsContractSuite | 9 |
| SavepointsSuite, PostgresSavepointsSuite, InMemorySharedTransactionSuite, PostgresSharedTransactionSuite | 5, 1, 18 and 19; 43 total |
| architecture/testOnly * | 26 in 13 suites; its complete test classpath compiles |

All selected production and test compilation passes, including architecture's test classpath. Compilation proof
gates report kernel 150, jobs 213, data 329, automation 522, library 754 and research 1265 valid conditions.
The final import audit inspects all 60 changed Scala files with zero package/import changes required. Scala CLI's
direct compiler mode completes the audit without Bloop's unavailable outside-workspace cache. The full format
check passes, including its negative syntax canary. No original snapshot or frozen answer is re-recorded.

`sbt --server -batch -Dhistmersion.verify.fresh=true 'automation-verified/verify'` succeeds with all **522**
conditions proved. The fresh Stainless report contains 484 `Valid` and 38 `Trivial`, with **zero cached** conditions;
sbt's separate task-artifact cache percentage is not proof-cache evidence. No proof setting was changed.

Implementation commit **`7dbb5570ca` — Connect atomic approvals to durable run recovery** contains the 39 files
mapped above. Its complete staged diff from S7b passes gitleaks (283,221 bytes, no leaks), whitespace checks and
the protected-path diff check. The evidence commit contains only this acceptance ledger, including the updated
S8 summary row. Both commits are signed; the three earlier cherry-picks are signed as recorded above.

### 15.2 S8 rebase for the S9 lane (branch `m9-s9`, 2026-12-22)

Rebased onto `m9-s7b-new` at `cf2f4dbda9`, replaying only the five S8 commits after the old S7 tip
`f2c539d6e5`. The rebased S7 history already belongs to that base and was not replayed. Subjects are unchanged:

| original S8 commit | rebased commit | subject |
|---|---|---|
| `edfc5bdc33` | `81093b3f40` | Add recoverable savepoints to shared transactions |
| `71214471b0` | `3030e4a9c7` | Publish atomic approval decisions on every surface |
| `67c932b5de` | `0ec51c8960` | Record S8 approval evidence and integration gaps |
| `7dbb5570ca` | `e8a9d39bcf` | Connect atomic approvals to durable run recovery |
| `eabdebcc05` | `d2397a5535` | Record S8 durable approval integration evidence |

The sole conflict was Composition's documented endpoint catalogue. Resolution retains the base's
`references` API and includes `ApprovalOperations` in that catalogue alongside the durable run operations.
All five rebased commits contain PGP signatures. Local `git verify-commit` could not open the GPG trust
database (`Operation not permitted`); the elevated verification request was rejected with
`approval request failed`. Signing policy was not changed.

The first uncached regression batch passed **386 cases in 70 suites**, with zero failures, errors or skips:
automation-model 180/31, automation-infra 60/10, automation-surface 22/7, automation-config 27/13,
the seven server approval suites 90/7, and ApprovalCommandsSuite/RunCommandSuite 7/2. Counts are cases/suites,
confirmed from the test XML reports. PostgreSQL suites used the guarded test cluster. The pinned
GraalVM CE 25.6.5.1 reports Java 25.0.5.1. The full format check, including its negative syntax canary,
and the import audit of all 60 changed Scala files passed. The frozen-answer tree is unchanged from the base.

`tools/gen-reference-docs.sh` completed successfully. It adds the four approval operations to the generated
REST/MCP/CLI inventories, their CLI query flags, the four approval settings to the configuration inventory,
and the corresponding OpenAPI definitions. The generated diff is additive: four Markdown pages and
`openapi.json`; no existing contract snapshot or oracle was re-recorded.

ReferencePages now removes trailing layout whitespace from pretty JSON, including the empty schema in the
approval page. Its regression parses the result again and preserves whitespace inside JSON strings. All ten
ReferencePagesSuite cases passed. SavepointsSuite (5) and PostgresSavepointsSuite (1) also passed. Together with
the first batch these are **402 S8/rebase cases in 73 suites**; the three new S9 checkpoint cases are separate.

The shared transaction regressions also passed in util-database-infra: InMemorySharedTransactionSuite 18,
PostgresSharedTransactionSuite 19. The earlier server-project selection matched neither suite; its only
executed suite was ReferencePagesSuite. The corrected invocation contributes 37 additional cases on the actual
twins, bringing S8/rebase evidence to **439 cases in 75 suites**. No database suite was skipped.

## 16. S9: library workflows and goal planning (branch `m9-s9`, 2026-12-22)

The earlier derivation stop in §16.6 is superseded by the owner's instruction to use the admitted area stored package.
This section establishes no whole-block oracle equivalence until the required workflow replays execute.
Current master remains `f232071fa7072d3f20034f6d10282f415a25abc8`; its Scala is read as behavior, not copied.
Frozen answers remain unchanged.

### 16.1 Upstream reads and atomic checkpoint publication

RunSteps.fetched reads through a captured callback before opening checkpoint publication, preserving the
original start time. Existing publication code rechecks the run and lease and commits owner writes with the
checkpoint. Failed publication rolls back owner state while preserving the separately completed read; retry
reads again and replay does not. Lease loss during a read publishes neither owner writes nor a checkpoint.
Dry reads run once and record their skipped writes. [ADR 0100](../../docs/adr/0100-read-workflow-facts-before-checkpoint-publication.md)
records the boundary and the repeatable-read limitation.

`automation-model/compile` and uncached `RunStepsSuite` passed: **11 cases**, including three new cases for these
failure, retry, fencing and dry/replay windows. The initial impure callback was rejected with `[E-PURE] fetch is
an impure function (=>)`. The final signature follows the existing model callback convention,
`(Unit -> Either[Problems, A])^{C}`; the formatter rejects a zero-argument pure arrow, so Unit is explicit.
No enforcement, checker flag, architecture or schema changed. This is mechanism evidence, not the shared
workflow contract or registered production workflows that the S9 row still requires.

### 16.2 Auto-enrichment admission policy

Library-model's AutoEnrich decides from explicit switches, finding count, source notes and prior run facts.
It preserves master's precedence: switches off; existing findings; nonblank notes; the first eligible earlier
run. Dry runs never stand for enrichment. Failed and cancelled runs permit a retry; queued, running, paused,
waiting and completed non-dry runs prevent another automatic enrichment. Summary text is not an admission fact.

`library-model/compile` and uncached AutoEnrichSuite passed: **4 cases**, covering both switches, precedence,
blank notes, every run state and dry mode. Its first test compilation correctly required the two same-typed
switch arguments to be named (`E-ARG`); the fixtures now name them. This is pure policy evidence only: the
ingest hook, run/manager dispatch and all AutoEnrichRunSuite replays remain to be implemented and registered.

### 16.3 Read-only assessments and owner publication

Discovery.checked reads the mirror and scholarly facts without recording an assessment or patching a source.
Assessment.Publication settles those facts through the existing assessment and source owner services, without
retaining the scholarly capability. It rereads the source before choosing a status, refuses a changed DOI before
recording, and uses the current source revision for the patch. Discovery.assess continues to compose both phases
for the human operation. The new conflict is rendered by DiscoveryWording.

AssessmentServiceContract now receives both real owner services and their shared transactor. All **12 cases on
the two twins** passed, including six new cases: no writes during the read and no second upstream call during
publication; current-status/retraction/changed-DOI precedence; and rollback of assessment and status with the
outer publication. The existing **2 DiscoveryReplaySuite cases** also passed, comparing discovery.txt and its
upstream-request trace without updating the answer. These are owner-port prerequisites, not currency-check
workflow replay credit. No schema, architecture edge or enforcement rule changed.

### 16.4 Fenced workflow observations

RunSteps.observations lends warning and final-progress/result operations for the current run. They check run
admission and lease authority, preserve existing warnings and deduplicate the same warning. Called during an
owner checkpoint, their updates join its transaction. The port exposes no grant, lease or external-I/O handle.

The uncached RunStepsSuite passed **13 cases**, including two new observation cases covering checkpoint
rollback, retry/replay, repeated warnings, final result persistence, cancellation and lease takeover. This extends
the mechanism evidence of §16.1; it does not mark a workflow or frozen transcript block complete.

### 16.5 Proposal writing through the existing serialization boundary

ApprovalService.Proposals now supplies source-proposal and goal-plan writers alongside its retained reader.
StoredProposals derives those stored records through Kindlings and maps the records with Chimney. Higher owners
can request a payload through the lower-owned port without importing automation-infra or adding an architecture
edge. SourceProposal has value equality for proposal deduplication.

All **3 ProposalWritingSuite cases** passed: status and directed-edge fields with evidence/quote; nested goal
plans with work metadata, dropped reasons and the proposed done-definition text; and reading/re-writing the
retained source-payload shape. No frozen payload or answer was replaced. This establishes codec interoperability,
not approval execution, goal-plan application or workflow transcript equivalence.

### 16.6 Historical stop: checkpoint derivation in the feature package

The requested currency-check checkpoint adapter encountered a design/policy conflict. Stored JSON types belong
in `domain.<area>.<feature>.stored` ([persistence §4](../design/persistence.md#4-stored-shapes-g91-g68-a3)); features
remain in their feature packages, without layer buckets ([features §1](../design/features.md#1-package-by-feature)).
Architecture.scala's generated infra part admits derivation only under `${area.modelRoot}.stored`. Flags.scala
sets `optInByImport=false`. Neither file was edited.

The final reproduction was `library-infra/compile` with the adapter in the required
`domain.library.workflows.stored` package. It failed with three instances of this exact macro refusal:

```text
Derivation of KindlingsJsonValueCodec[com.histmersion.domain.library.workflows.stored.WorkflowCheckpoints.Currency.Target] is enabled only in the following scopes:
 - com.histmersion.domain.library.stored

Currently you are in the following scope: com.histmersion.domain.library.workflows.stored.WorkflowCheckpoints$.Currency$.Target$.derived$KindlingsJsonValueCodec.
(library-infra / Compile / compileIncremental) Compilation failed
```

The same refusal names `Currency.Assessed` and `Currency.Followed`. The previous report treated this as a
policy prerequisite. The owner corrected that conclusion: these rows belong in the already admitted
`domain.library.stored` package, beside the area's other stored rows. Section 16.8 records the continuation.
No additional derivation scope or enforcement change is required or authorized.

Already completed, signed steps after the five rebased S8 commits:

| commit | subject | files owned by the step |
|---|---|---|
| `4afad9943b` | Regenerate S8 references after rebasing onto current S7 | five `docs/user-guide/reference/` pages; server test `ReferencePages.scala` and `ReferencePagesSuite.scala`; this ledger |
| `777fc2e173` | Read workflow facts before atomic checkpoint publication | automation-model `RunSteps.scala` and `RunStepsSuite.scala`; ADR 0100 and ADR index; this ledger |
| `8904f57992` | Preserve automatic enrichment admission decisions | library-model `workflows/AutoEnrich.scala` and `AutoEnrichSuite.scala`; this ledger |
| `8a180ad093` | Separate assessment reads from owner publication | library-model `acquisition/Assessment.scala` and `Discovery.scala`; library-surface `DiscoveryWording.scala`; library-infra assessment contract and both twin suites; this ledger |
| `ae224fae78` | Publish workflow observations with fenced checkpoints | automation-model `RunSteps.scala` and `RunStepsSuite.scala`; this ledger |
| `8b375b6a6f` | Write workflow proposals through the owned codec port | automation-model `ApprovalService.scala`; automation-infra `StoredProposals.scala` and `ProposalWritingSuite.scala`; this ledger |

The unfinished sources were preserved as four ignored local patches under `target/m9-s9-blocked/`, then removed
from active sources for verification of the committed head. A durable copy is in the shared lane notes directory
`m9-s9-blocked-8b375b6a6f`. All four pass `git apply --check` together against that head. The local README maps each
file and names the untested parts; these drafts are not acceptance evidence:

| proposed subject | draft files | remaining work before a coherent commit |
|---|---|---|
| Add the currency-check workflow contribution | library-model `workflows/CurrencyCheck.scala` and `CurrencyCheckSuite.scala`; library-infra `workflows/stored/WorkflowCheckpoints.scala` | derivation prerequisite; actual owner adapters and registration; retained checkpoint and shared two-twin workflow contracts; replays, options/configuration and reference pages. The model compiled, but the four rule tests have not passed |
| Claim workflow acquisition items by DOI | library-model `acquisition/Worklist.scala` and `WorklistService.scala`; library-infra `PostgresWorklistRepository.scala` and `WorklistServiceContract.scala` | the three new shared cases never ran because infra compilation failed first. Fix the memory lock order, refuse a DOI absent from the acquisition text, and test outer rollback and independent competing Postgres services before committing |

S9 remains incomplete: none of the four production workflows, plan application/effects, run options, registered
auto-enrichment hook or required workflow replays is established by this lane. Manager-dependent replays remain
with the later registration named in the plan; Q5 unattended activation remains disabled as in S8.

### 16.7 Final verification of the committed checkpoint

After the drafts were removed, the final uncached selections passed **443 cases in 70 suites**, with zero
failures, errors or skips, confirmed from their XML reports:

| selection | cases | suites |
|---|---:|---:|
| automation-model/testOnly * | 185 | 31 |
| automation-infra/testOnly * | 63 | 11 |
| InMemoryAssessmentServiceSuite, PostgresAssessmentServiceSuite | 12 | 2 |
| DiscoveryReplaySuite and the ten S8 step/toolbox/MCP/contract/catalogue/error/JVM-self-check/log suites | 144 | 11 |
| util-settings-config SettingsContractSuite | 9 | 1 |
| library-model AutoEnrichSuite | 4 | 1 |
| architecture/testOnly * | 26 | 13 |

Together with §15.2, this completes every original **606-case, 98-suite S8 regression selection** on the rebase.
ReferencePagesSuite adds ten separate cases. The S9 prerequisites add cases to those inherited suites and the
owner/codec/policy suites named above; none supplies whole-workflow replay credit.

The first final server compilation crashed with
`dotty.tools.dotc.core.CyclicReference: Cyclic reference involving trait EndpointSecurityInputsOps`.
Cleaning only server's generated outputs and retrying, without a source or compiler-setting change, passed
all 144 selected server cases. The first settings selection used the nonexistent project `config` and stopped
with `Not a valid command: config`; the corrected `util-settings-config` selection passed all nine cases before
the policy and architecture suites ran. These failed invocations are not counted as successful tests.

The full format check, including the negative syntax canary, passes. ImportConventions checks all **72 changed
Scala files** against `m9-s7b-new` and requires no changes. Gitleaks reports no leaks in the eleven implementation
and rebased commits; the final ledger-only commit is also checked before committing. All eleven commit objects
contain PGP signatures; the local trust-database verification limitation remains the one recorded in §15.2.

The pinned JDK was used, PostgreSQL suites used the guarded test cluster, and no local native build ran; the
native self-check suite above ran on the JVM. The frozen-answer tree, SQL migrations and protected enforcement
paths are unchanged from `m9-s7b-new`. This ledger is the sole tracked change in the final evidence commit.

### 16.8 Continue in the admitted area stored package

The owner's continuation places workflow checkpoint rows in `domain.library.stored`, private to the library.
`WorkflowStorage` exposes their typed codecs to composition. Kindlings derives the retained target, assessed
and followup shapes there, with no change to `project/enforcement`, compiler flags, scopes or canaries. Root
`null` and corrupt checkpoint documents are refused rather than silently becoming an empty target list.

| commit | subject | files owned by the step | focused evidence |
|---|---|---|---|
| `c8c92afe89` | Claim workflow acquisition items by DOI | library-model `Worklist`, `WorklistService`; library-infra PostgreSQL repository, shared contract and twin suites | 8 cases on each twin, 16 passed |
| `2ad1fb1613` | Preserve checked model results across validation retries | automation-model `RunProgram`, `RunSteps` and suite; automation-surface `RunModels` | RunStepsSuite 15 passed; automation-surface compile passed |
| `5f78daff6a` | Verify enrichment quotes against sampled source windows | library-model `workflows/Enrichment` and suite | 3 passed |
| `2efb77faef` | Check goal plans before upstream verification and approval | automation-model `goals/PlanGoal` and suite | 4 passed |
| `81d2bb6300` | Add the checkpointed currency-check workflow contribution | library-model contribution and suite; library-infra stored rows, factory and suite; library-config limits and suite | CurrencyCheckSuite 5, WorkflowCheckpointsSuite 2 and CurrencyConfigSuite 2 passed |
| `1373c75484` | Recover workflow answer creators from accepted checkpoints | automation-model `RunSteps`, `StepAttempt` and suite | RunStepsSuite 16 and PlanGoalSuite 4 passed |

The DOI claim joins an outer transaction, reuses the lowest matching open or completed acquisition item, and
excludes notes. Its input must actually name the claimed DOI. PostgreSQL serializes independent services'
claims with a DOI advisory lock; the memory twin uses the shared transaction lock consistently for reads and
writes. The contract proves competing claims, mismatched input and outer rollback on both twins.

Checked model steps distinguish raw and accepted checkpoint types. Validation receives the persisted retry
round, including the final round after resume, and reuses the previous feedback. Replaying a successful
checkpoint performs neither a model call nor validation. The quotation rules normalize typography and OCR
noise, require short quotations verbatim and bound fuzzy matches to an anchored passage. Goal-plan checks
drop taken aliases and linked queries, retry fixable invalid entries and salvage valid capped entries on the
last round. These mechanisms alone do not establish enrich-source or plan-goal workflow replay credit.

The complete format check and its negative syntax canary passed during this continuation. ImportConventions
inspected the 17 then-uncommitted Scala files and found no changes needed. Further integration validation and
original replay credit are recorded only after execution; S9 remains `notYet` while that work continues.

### 16.9 Currency owner integration and approved goal-plan writes

CurrencyServices implements source selection, approval proposals, DOI-claimed queue entries, goal links and
the UTC worklog through their actual owners. CurrencyUpstream holds the scholarly capability separately;
its reads finish before transactional publication. Source and proposal failures become persisted warnings
under savepoints, manual proposals remain open, and every corpus write goes through the dry gate. The
creator is `library` / `currency-check` / code / internal, as in the frozen transcript.

Serving loads the existing currency limits as live settings and registers the definition and program in
AgentRegistry. The currency target is the run's target goal, independent of its contextual goal. The
discovery surface exposes its existing report conversion within the library, and Discovery lends its
writer-only publication port without retaining the scholarly client in the owner adapter. The exhaustive
worklist problem renderer includes the new DOI/text refusal.

GoalPlanService applies an approved plan in the shared transaction. It preserves existing goals and aliases,
inherits the parent's period and regions for new children, adds distinct query links, rereads current corpus
DOI holdings before linking a source, and claims acquisition entries through WorklistService otherwise.
It rereads the parent before saving the approved plan, preserving links just written. A rejection writes
nothing, and any refused work or later outer failure rolls the entire application back. GoalPlanWorks is the
library implementation of that automation-owned port. The proposing workflow is a separate integration
step; this service does not itself open an approval or call a model.

`server/compile` passes. The uncached InMemoryCurrencyWorkflowSuite and PostgresCurrencyWorkflowSuite pass
**5 cases each**: actual retraction/proposal/acquisition/goal/log rows and four-checkpoint replay with no
repeated upstream or model call; dry owner-state equality and recorded skipped writes; approved plan DOI
rechecks and alias preservation; rejection and nested rollback; parent inheritance and repeated application.
AgentToolboxSuite passes **7 cases**, retaining the existing future-workflow registration checks. The complete
selection passes **17 cases**, zero failures or skips. This establishes shared owner contracts, not comparison
of the original SchedulerRunSuite or GoalAgentsRunSuite transcript blocks.

### 16.10 Goal-planning execution, manual decisions and run options

Commits `db28863a0a` and `716369ed17` add an explicit manual approval mode and strict parsing of the
sixteen retained run parameters. The engine refuses malformed options before creating a run or admission.
Model overrides use the first matching role override, then the run's global model, then saved/default chains;
the picker retains the existing paid-fallthrough consent rule. The JSON parameter surface is covered here;
individual CLI convenience flags and dynamic model-limit fallthrough are not established by this evidence.

GoalPlanning contributes plan-goal v1. Its owner reads the real goal and vocabulary, validates the model's
answer before upstream DOI verification, opens a manual goal-plan approval, and applies the accepted plan
through GoalPlanService. Successful proposal checkpoints restore before model selection and validation.
The selected model creator survives the approval pause and is used by subsequent owner writes. This fixes
master's lost model attribution on continuation; the original transcript difference still needs comparison.
Dry runs retain approval/application would-write payloads and leave goals, acquisition rows and approvals
unchanged. Checkpoint rows live privately in automation's admitted domain.automation.stored package.

Production Serving loads the existing plan/step/provider settings and canonical goal-planner definition;
Composition registers the workflow and goal-plan effect. Interactive model operations and workflows share
one picker and PlanRefresh instance. No enforcement, migration, frozen oracle or native-build changes were
made for this integration.

The uncached twin workflow selection passes 7 cases per twin, including two new real-engine goal-planning
cases: raw model answer refusal/retry, manual approval and restart without another model selection or call,
actual goal/acquisition/log owners and persistent creator, and dry owner-state equality. AgentToolboxSuite
passes 8; GoalCheckpointsSuite passes 3; PlanGoalSuite passes 5; RunStepsSuite passes 16;
GoalPlanningConfigSuite and RunWatchdogConfigSuite pass 2 each. Server compilation passes after cleaning
generated server outputs following the compiler's EndpointSecurityInputsOps CyclicReference crash.
These are shared workflow contracts, not whole-block GoalAgentsRunSuite replay credit. S9 stays notYet:
enrich-source and acquisition-sweep execution, the ingest hook, full option use and original replays remain.

The goal-planner answer schema derives from its wire record and compares against master's frozen answer:
names, titles, descriptions, properties and nested definitions match. Collections without defaults are
required (the root's subGoals/queries/works and SubGoalAnswer.tags), the same wire-record constraint already
documented for tool inputs. ToolInput.named preserves schema titles for structured answers while leaving
the existing tool renderer unchanged. No frozen contract was re-recorded.

The generation admission wrapper delegates option validation before taking a queued generation receipt;
its shared contract refuses an unknown option and proves no run was created. RunRetryContract now requires
the retained rejection feedback on replacement-holder retry instead of expecting its loss. This is the
intended checked-step correction described in 16.8, with the dry-run and exact attempt history assertions
retained. The complete architecture selection passes 26 cases in 13 suites; the format and syntax canary
checks pass. ImportConventions reports no outstanding changes.

After the feedback correction, InMemoryStepSuite and PostgresStepSuite each pass all 58 cases, uncached,
including the new generation admission refusal. The combined durable-step regression is 116 passed,
zero failures or skips. The focused workflow/schema selection passes 22 cases separately.

### 16.11 Post-store enrichment boundary

Ingest.Enrichment is a separate post-store capability, called after conversion publication and pictures.
Worker preserves the original caller grant and creator, reports the hook's note in the successful job, and
keeps a hook refusal from changing a successful conversion into a failed ingest. The existing no-hook
behavior remains the default until production supplies the enrichment workflow dispatcher.

AutoEnrichment checks the live switches and actual source/findings/run owners, then serializes preflight
and dispatch for competing imports. Existing notes/findings or a non-dry run that is not failed/cancelled
suppress another enqueue; a refused preflight yields a progress note and creates no run. The dispatch port
preserves the ingest principal and creator. Its current run read uses RunService.listed; a targeted query
and the production dispatcher remain integration work, not density or original-transcript evidence.

IngestSuite passes all 22 cases, including four added cases across its twins for a completed stored body,
caller/creator preservation and a refused hook leaving the job done. The AutoEnrichmentReplay case also
passes on both currency/goal workflow twins: two concurrent imports create one run with the actual person
principal and REST creator, off is silent, existing notes prevent a run, and failed preflight writes no run.
This establishes the boundary and policy adapter; the production ingest hook and manager dispatch are not
credited until registered and replayed.

Final verification repeats the 8-case memory workflow suite successfully. The first PostgreSQL attempt
fails while opening its first scratch database with PoolInitializationException / an I/O error sending to
the backend; its other 7 cases pass. The test cluster subsequently accepts connections on port 55473,
and the unchanged PostgreSQL suite passes all 8 on retry. IngestSuite also repeats all 22 cases successfully.
ImportConventions inspects the 7 Scala files in this step with no outstanding changes.

### 16.12 Calibrated BP conversion for enrichment

Year.CalibratedBP parses calibrated years before 1950 through the existing verified astronomical-year
kernel and then the historical Year constraint. The complete conversion is proved, including supported
bounds, no arithmetic overflow and the direct transition from 1 CE to 1 BCE. Invalid inputs return the
same rejected scalar boundary used by Int8Range, then become a Year refusal; no Stainless types escape
into model code and no scientific epoch becomes a configurable setting.

The initial model-only conversion was refused by E-CONST at 1950, and a direct Stainless pattern match
was refused by E-VERIFIED. The final implementation places the actual conversion and specification in
kernel-verified and follows the existing scalar boundary pattern. No enforcement was changed. The fresh
kernel proof passes all 167 verification conditions, domain-kernel compiles, and YearLawSuite passes all
7 cases, including calibrated-BP epoch/bounds and both Long extremes.

### 16.13 Enrichment answer checks and ingest preflight

EnrichmentCheck validates classification, historical periods, per-window finding quotations, confidence,
named-place coverage, century-as-year mistakes, pointer phrases and notes links. Hard finding refusals
retry and are dropped on the last round; soft guards retry and become retained warnings on the last round.
Blank summaries, unknown statuses and invalid notes remain refusals. Accepted findings deduplicate existing
normalized claims and repeated quotations. The BP conversion uses the proved kernel boundary from 16.12.

The uncached EnrichmentCheckSuite passes all 8 cases; EnrichmentSuite and AutoEnrichSuite pass 3 and 4
respectively. ModelPickerSuite passes all 7 cases, including the new RunSelection.forRole preflight: live
saved chains override defaults, a free local fallback needs no consent, paid fallback does, and an empty
role is refused. Commit `84ef5c1055` contains that preflight. This is validation and admission evidence,
not enrich-source execution or original workflow replay credit.

The first validator test compile failed because two assertions compared Either values with different
error types. The assertions now compare successful periods. A later compile failed while emitting class
files with `java.nio.file.FileSystemException: No space left on device`. Free space subsequently recovered;
the unchanged selection compiled and ran successfully. No other lane's files or caches were removed.

### 16.14 Enrichment workflow checkpoints and settings

EnrichSource defines the v2 contribution's load, metadata, classification, per-window findings, geocode,
notes, patch, references, assessment, status and close sequence. Successful model outputs restore before
model selection and validation. Upstream reads use the fetched bracket outside owner transactions.
Owner writes retain master's generic library/enrich-source RunModels creator; model step records retain
the selected model separately. Concrete owner services and registration are not established by this step.

Private rows in domain.library.stored implement the checkpoint codecs. The loaded booleans, flat accepted
classification, signed finding start/end values, coordinates and upstream booleans read the retained JSON
shapes. An optional warnings field retains final-round validation warnings over a restart. Unknown enums,
reversed periods, partial coordinates and root null refuse replay. EnrichmentCheckpointsSuite passes all
3 cases, uncached. The first compile's four E-ARG failures were corrected with named count arguments;
derivation itself is admitted in this package, and no enforcement change was made.

EnrichmentConfig reads the existing enrich and verify keys and receives the step limits and provider
duration from composition. EnrichmentConfigSuite passes both cases, covering all policy fields and
malformed ratio/gap refusals. The new sequence compiles; original AgentEngineSuite and other run-block
credit still requires actual registered owner execution.

Enrichment.Patch builds the single owner patch: it fills missing summary, notes and period, merges topics
and regions, adds new tags and verified findings, and carries the loaded updatedAt precondition. Only an
unassessed source can be filled directly as current/foundational; other substantive status changes remain
proposals. EnrichmentPatchSuite passes both pure cases. The initial result record name failed E-PREFIX;
the record and factory now live in Enrichment's companion. The combined focused model selection passes
13 cases. Stale-write retry and actual patch/close execution remain owner integration evidence.

### 16.15 Enrichment write projections

The enrichment surface renders its canonical patch through existing wire records, retaining explicit clear,
merge and replacement operations. Discovery's existing reference renderer is shared with the workflow;
the acquisition fulfilment projection names the item and resulting citekey. DocumentsSuite passes both
round-trip cases through WritingControllers, including dated and located findings, references and clears.
Library wire and surface compilation pass. These are projection checks, not workflow execution credit.

### 16.16 Acquisition discovery and ranking rules

AcquisitionSweep retains discovery order, deduplicates DOIs, bounds the offered metadata and counts works
excluded for a missing DOI, retraction, corpus ownership, an existing acquisition item or the sweep limit.
Its ranking check refuses unlisted DOIs, ignores repeated picks and salvages listed picks on the last
round. Acquisition text retains the resolver URL, goal, bibliographic heading and trimmed rationale.
AcquisitionSweepSuite passes all 3 cases, uncached. This is pure-rule evidence; registration, candidate
publication, legal ingestion and original workflow replay credit remain outstanding.

### 16.17 Checkpoint boundary for deterministic candidate discovery

Sweeping.prepared performs the existing goal/watch reads and network search without changing candidate
rows or watermarks. Sweeping.publish performs the existing candidate and watch writes and refreshes the
unseen count. The interactive sweep delegates to both operations, retaining dry-run and rediscovery
behavior. This gives acquisition-sweep a publication boundary for its discover checkpoint.

SweepingSuite passes all 3 cases, uncached: preparation versus publication, a dry pass with no owner
writes, and candidate/watch rollback with the caller transaction. The first test compile required an
explicit Sweeping field type for its shared search capability; the corrected test compiles and passes.

### 16.18 Enrichment model boundary and answer schemas

The enrichment planner derives strict classification, finding and notes answers from wire records, uses
the extractor's selected chain, and validates raw answers before accepting checkpoint values. Canonical
bare prompts retain the source data fences and master's operator-note placement in the findings prompt.
Only classification offers facets/search; findings and notes offer no tools. The wire-to-model mapping
uses explicit transformers for generic text fields whose destination newtype names differ.

AgentToolboxSuite passes all 9 cases, uncached. Classification, findings and notes schemas compare with
the frozen master shapes apart from required collection fields, as for the existing goal-planning wire
boundary. No frozen answer or contract was re-recorded. Concrete owner execution is recorded separately.

### 16.19 Registered enrichment and production ingest dispatch

Serving registers enrich-source v2 with the actual source, finding, citation, gazetteer, assessment,
approval, acquisition and log owners. Metadata comparisons warn without replacing source metadata.
Geocoding retains the selected gazetteer identity and uses a point only for a site; unresolved names
remain named and warn after retry. The single enrichment patch carries updatedAt, rereads on a stale
write, preserves another writer's prose and excludes findings that writer already added. References and
assessments fetch outside the publication transaction. Upstream retraction outranks a model proposal.
Substantive status proposals use actual approval policy and origin authority. Close preserves the
acquisition reason while recording the fulfilling run and appends the UTC log. Owner writes retain the
generic enrichment creator; model attempts retain the selected model separately.

The post-store hook now uses the production dispatcher, the current extractor preflight and configured
run budgets. A queued run retains the ingest principal, creator and origin. A second import covered by
that run, or by existing enrichment, creates no run. The two existing auto-enrich switches and gazetteer
placeholder setting are read through live settings; no new setting key was added.

The uncached server selection passes 47 cases: AgentToolboxSuite 9, InMemoryCurrencyWorkflowSuite 19 and
PostgresCurrencyWorkflowSuite 19. Each workflow twin includes 11 new actual-engine enrichment cases:
accepted-answer restart without another model selection/call, dry owner-state equality, stale patch,
retraction, manual/automatic/origin-limited status decisions, unknown places, no stored text, upstream
failure and production dispatch. Both twins execute real owner services and inspect their resulting
rows; no final state is injected. The model fixture uses the real budget wrapper and bounded tool loop,
including a classification tool turn, invalid-quote retry, usage and turn counts. The existing ingest
boundary's 22 conversion tests remain the separate post-store call-order evidence from 16.11.

AutoEnrichConfigSuite passes 2 cases and EnrichmentConfigSuite 3. The server compiles after cleaning its
outputs following the compiler's EndpointSecurityInputsOps CyclicReference crash. Fixture compilation
also required typed literal branches, named arguments, non-eager helper values and accurate capture
types; the corrected selection passes. The full format check and its syntax canary pass, and the 20
integration Scala files pass ImportConventions.

The uncached architecture selection also passes all 26 cases in 13 suites.

This establishes shared enrichment workflow execution, not whole-block credit for the original engine,
auto-enrich, scheduler, chain, quota, refresh or plugin transcript families. S9 remains notYet pending
acquisition-sweep execution, complete option/chain behavior and those original replays. Manager-dependent
dispatch still belongs to the later registration named in the plan. AutoEnrichment's run read remains
unbounded RunService.listed, and workflow prompts currently use bundled CanonicalFiles; targeted reads
and the configured prompt overrides remain integration gaps. No enforcement, migration, frozen oracle
or local native-build change was made.

### 16.20 Accepted warnings share the model checkpoint transaction

RunSteps.Codec may supply accepted-answer warnings separately from its JSON representation. The model
publication commits those warnings and its successful checkpoint together. This preserves retained
checkpoint shapes such as acquisition ranking's array, including an empty accepted pick list, while
keeping dropped-answer warnings durable. Replay neither calls the model nor recomputes these warnings.
Codecs without warnings retain their existing behavior.

RunStepsSuite passes all 18 cases, uncached. The two new cases prove unchanged checkpoint JSON and
warning deduplication/replay, and prove that a refused journal write rolls back its accepted warnings.
The first compile's unused default parameter was made an explicit discard; no compiler flag changed.

### 16.21 Private continuation storage for fetched workflows

RunJobs.Observed can retain a typed continuation frame for a partial fetched workflow: checkpoint
sequence/name, state JSON, projected write documents and a nonnegative input offset. The PostgreSQL
adapter stores it in the existing agent-job detail JSON beside the optional starter identity. No column,
table or public RunInfo field was added. Clearing the frame preserves the starter; a run without a
starter remains explicitly without one. A malformed frame refuses the entire detail instead of falling
back to an identity. State and projected writes are normalized and checked together against run document
limits. Offset advancement refuses overflow and an offset beyond its inputs refuses traversal.

StoredStarterSuite passes all 7 cases, uncached. InMemoryRunSuite and PostgresRunSuite each pass all 15
cases, including frame round trips with and without a starter, lease replacement/reconciliation and
malformed-document refusal without changing the saved run. The first twin run's two failures per twin
were test expectations comparing input JSON with normalized JSON; the corrected tests assert canonical
state and preserve the saved frame over reconciliation. Iron's GreaterEqual alias produced an inferred
union warning; the equivalent integer constraint Greater[-1] retains the nonnegative bound and compiles
with the unchanged warning policy. The affected model/infra projects and the fresh server compile pass.

This establishes storage for the bounded fetched fold. The fold and acquisition ingestion are still
unimplemented, so it adds no acquisition workflow replay credit.

### 16.22 Bounded fetched folds with one public checkpoint

RunSteps.folded reads each input outside the publication transaction, then commits the owner mutation
and its continuation together. It consumes a fixed input list and respects the fold's stop decision,
so a full allowance prevents another read and a callback that leaves its aggregate unchanged still
terminates. A replacement holder restores the saved offset/state before reading the next input. Dry
write projections persist across the cursor and become one flat would-write array on the final code
checkpoint. Clearing the cursor and recording that checkpoint share a transaction; a refused checkpoint
leaves the completed cursor available without repeating reads. Incompatible state, step identity or
offset refuses before fetching. The protocol admits one active fetched continuation per run.

RunStepsSuite passes all 25 cases, uncached. Its seven new cases cover applied/dry replacement-holder
resume, replay, stop-before-read, bounded traversal, owner rollback, malformed cursor and lost lease.
InMemoryStepSuite and PostgresStepSuite each pass all 62 cases, including four added actual-store cases
for applied/dry resume, publication rollback and final-checkpoint refusal. The combined step regression
is 124 passed, with no failures or skips. Automation model/surface and the fresh server compile pass.
The first compile's capture mismatch came from carrying an unused vector through validation; validation
now keeps only its bound check. No capture checking or enforcement was weakened.

This establishes the loop needed by acquisition-sweep, not legal-ingest owner execution or original
acquisition workflow replay credit.

### 16.23 Publish recoverable ingest jobs before conversion

Ingest.Queue separates original preparation, job publication and activation. Preparation stores bytes
without creating a job; publication creates the job without registering runnable work. Its existing
detail JSON retains the original key, force, OCR quality and explicit caller identity. Activation restores
pending work and the worker deduplicates submission. A fresh worker recovers queued resumable ingests,
then borrows the current library-write permission for the saved principal. Legacy and interrupted
running jobs retain their failed-on-restart behavior. StoredPrincipal is shared by the private run-starter
and ingest detail adapters; no migration or creator-to-principal fallback was added.

RunSteps.folded accepts an optional delivery callback outside publication. It runs after a committed
cursor and again on cursor restore, before another fetch or the final checkpoint. Delivery must be
idempotent. A paused delivery retains committed owner effects and its cursor without recording a final
checkpoint, so resumption retries delivery without repeating those effects. A completed checkpoint
replays without another callback.

The commit groups the Ingest model/queue, Worker, StoredIngest and ingest wording; the shared stored
principal and StoredStarter adapter; RunSteps and its direct/twin delivery replays; and server
IngestAuthority, worker wiring and the PostgreSQL ingest replay. No workflow registration is added here.

RunStepsSuite passes 26 cases, IngestSuite 24, library StoredIngestSuite 3 and StoredStarterSuite 7,
all uncached. InMemoryStepSuite and PostgresStepSuite each pass 63 cases. Server StoredIngestSuite
passes both cases, including actual job rollback and fresh-worker conversion with a person identity
distinct from creator metadata. The first rollback test used the SQL bracket around service calls;
the corrected test uses the shared transaction bracket that workflow publication actually uses.
The fresh server compile and all 26 architecture cases in 13 suites pass. The full format check and
its failure canary pass; all 15 changed Scala files pass ImportConventions.

Compiler checks required pure captured callback types, explicit stored fields and separate public
worker overloads for recovery authority; no checking was disabled. Acquisition execution, legal-copy
publication and its original workflow replays remain the next integration work. No enforcement,
migration, frozen answer or native-build change was made.

### 16.24 Acquisition checkpoint shapes in the existing library scope

AcquisitionSweep now states its workflow sequence and lower-owned discovery, ranking, ingestion and
publication ports. Its stored codecs live privately in domain.library.stored, using the existing
derivation admission. Discovery retains the flat candidate list, skipped-count map and DOI-to-candidate
map; ranking retains a pick array and publishes accepted warnings separately through RunSteps.Codec.
Ingest retains its array, or the backlog-aware ingested/failed record with structured IssueRow entries.
The exact retained dry source placeholder maps to an explicit projected source in the canonical model;
it is never admitted as a Citekey or written as a source. The raw ranking wire record derives its codecs
and schema without a hand-written schema or new derivation scope.

AcquisitionCheckpointsSuite passes all 5 cases, covering retained discovery/ranking shapes, independent
accepted warnings, applied/projected source references, structured failures and malformed replay refusal.
AcquisitionSweepSuite passes its 3 pure discovery/ranking/item cases. Library model/infra and both JVM
and JavaScript wire compilation pass. The first infra compile needed explicit Kindlings vector codec
summons, as the existing currency vector codec does; no custom codec or enforcement change was added.
The six Scala files pass ImportConventions.

The protocol is not registered or credited as workflow execution yet. Its surface ranker, owner adapters,
legal ingestion and actual engine replays remain integration work. The separate post-publication and
ingest-owner boundary from 16.23 is green. No migration, frozen answer or native-build change was made.

### 16.25 Transaction-only publication ports for acquisition

Sweeping exposes a pure Publication that owns candidate/watch writes. Ingest.Queue exposes a pure
Publication through publisher, owning job creation and its checked caller context. Their existing
publication methods delegate to those owners; shared search/file/worker capabilities are absent from
the publication interfaces. Acquisition can therefore publish prepared candidates or child ingest jobs
inside its checkpoint transaction while keeping external reads and worker activation outside it.

The ingest publisher naming edit uses the separately committed NameIngestPublisher AST tool. Its
fixtures preserve the worker's conversion publication parameter, candidate publication and unrelated
namespaces, and check idempotence. The applied rule changes the Ingest/Worker getter and ingest test
call sites; the publication extraction itself is a design edit in Ingest and Sweeping.

SweepingSuite passes 3 cases, IngestSuite 24 and library StoredIngestSuite 3. Server StoredIngestSuite
passes both actual-store cases, now publishing through the pure port, including shared-transaction
rollback and fresh-worker identity recovery. The affected model/infra projects and fresh server compile
pass. The six Scala files pass ImportConventions. This adds no acquisition engine replay credit and
makes no enforcement, migration, frozen answer or native-build change.

### 16.26 Register acquisition sweeps with recoverable legal ingestion

AcquisitionWiring registers acquisition-sweep v1 in the production composition. Config reads the existing
discovery and step limits; the ranker uses the generated tool-free answer schema, checked retries and the
selected answer creator. Deterministic discovery publishes through the candidate owner, with live search
fallback; accepted ranks mark picks queued and the remainder seen. Queue publication claims by DOI and
links the actual item to the goal, retaining an existing person's reason, status and creator.

The legal-ingest fold prepares metadata, legal-only bytes, references and assessment outside publication.
It publishes source metadata, original-backed ingest jobs, goal links and its private continuation together.
A missing legal copy creates no source and consumes no success allowance; the remaining picks go to the
acquisition list. Activation follows the commit, and a replacement worker delivers a committed child without
another rank call, metadata lookup or file fetch. Dry runs publish only projections, including the retained
source placeholder, and never fetch bytes or create jobs. The optional manager backlog port remains a
registration dependency of S11 as the plan states; this commit does not claim its original transcript blocks.

Files in this step are the acquisition protocol/private cursor codec and tests; AcquisitionWorkflowConfig
and its tests; AcquisitionWrites; library surface acquire AcquisitionPlanner, AcquisitionUpstream, Documents, AcquisitionServices, Legal and
Ingester; server AcquisitionWiring, Composition, Serving and ServerAnswers; the answer-schema test; and
AcquisitionWorkflowReplay with the actual-owner CurrencyWorkflowContract twins and their store setup.

InMemoryCurrencyWorkflowSuite and PostgresCurrencyWorkflowSuite each pass all 26 cases, including seven
new acquisition scenarios: queueing, dry projection, no candidates, open/done DOI claims, legal-success caps
after a missing file, and resume after publication with a fresh worker. These use actual candidate, source,
goal, acquisition and job owners and original-byte storage; conversion is scripted without a native process.
AcquisitionCheckpointsSuite passes 6, AcquisitionWorkflowConfigSuite 2, and AgentToolboxSuite 10. Both wire
targets and a fresh server compile pass. These causal contracts do not replace the required frozen whole-block
comparisons, which remain uncredited. No enforcement, migration, frozen answer or native-build change occurred.

The first architecture run refused duplicate surface concepts: Planner, Services and Upstream already
belonged to enrichment. The separate NameAcquisitionSurfaces AST refactor and fixtures give acquisition
its own names while preserving AgentRole.Planner, AcquisitionSweep's ports and enrichment types.
The rerun passes all 26 architecture cases in 13 suites. The full format check and its failure canary
pass, and all 21 Scala files in this step pass ImportConventions.

### 16.27 Bound automatic enrichment's prior-run lookup

RunService.previous asks the jobs owner for one newest applied run of the pipeline and target, excluding
only failed and cancelled states. An unreadable retained status is refused rather than silently omitted.
PostgreSQL filters and limits before decoding; InMemory
retains one candidate while traversing its owner state. Both use creation time descending and id descending
for ties. AutoEnrichment consumes that optional fact instead of materializing the entire run history.
Completed enrichment continues to suppress another automatic run; dry, failed, cancelled and unrelated
runs do not hide an eligible predecessor. This is bounded-result evidence, not a restored-density latency claim.

This step groups RunJobs, PostgresRunJobRepository, RunService, AutoEnrichment and two new cases in
RunServiceContract, plus RunPredecessorContract and its InMemory/Postgres suites. The affected model, infra
and surface projects compile. Both run-service suites pass 17 cases each; both predecessor suites pass
their unreadable-status case: 36 passed, uncached. Both workflow suites also pass 26 cases each, including
concurrent auto-enrich dispatch. The first combined run hit a formatting race; the currency fixture then
needed named arguments, and the predecessor fixture needed a Clock-compatible IdSource. All were corrected
without changing checks. No restored-density latency, new transcript credit or native-build result is claimed.

The final format check and its failure canary pass. All eight Scala files in the staged lookup change pass
ImportConventions.

### 16.28 Refuse failed currency target reads

CurrencyServices no longer converts every source read failure into an absent source. Its private target
loader skips only Source.Problem.Missing, preserves every other problem and stops before another read.
A missing-source problem combined with a backend failure is refused too. This prevents a currency run
from reporting an incomplete successful scan after an owner failure.

This step groups CurrencyServices, CurrencyServicesSuite and this ledger. The focused surface suite passes
all 3 cases, and the 26 workflow cases per store pass with the corrected loader. The full format check and
its failure canary pass; both Scala files pass ImportConventions. No oracle, enforcement, migration or
native-build change was made.

### 16.29 Read current configured prompts through the runtime owner

Canonical.Source is the shared read port; Canonical.Directory and PromptConfig read the existing
agents.prompts-dir setting. CanonicalFiles overlays bundled definitions, fragments and skills file by
file. Absent local files use the bundle, while malformed present files refuse. Reads observe replacement
bytes and current directory settings. Runtime generation uses the same source and retains its previous
tree when a malformed edit refuses generation.

The registered goal, enrichment and acquisition planners read the source for each fresh step, select
the header's model role, honor its turn bound and intersect its tools with the compiled agent footprint.
Composition owns the reader. Startup carries live directory data, and workflow Inputs carry settings;
prompt capabilities are absent from those records and startup tuples. Probe prompts and generated
runtime trees use that reader too. The UseCanonicalSource refactor and its separate input-field removal
fixtures implement the mechanical constructor/fixture changes; planner reads and composition are design edits.

PromptConfigSuite passes 2 cases. CanonicalSourceSuite passes 4, AgentGeneratorSuite 15, PromptTrimSuite
6 and AgentRosterSuite 3: 30 uncached cases. The new physical-storage tests check partial overrides,
replacement bytes, missing-directory fallback, live directory changes, malformed refusal and retention
of an existing generated tree. The first compile required a ConfigFactory fixture correction and explicit
ownership of fresh/optional capabilities; no capture checking was weakened. A fresh server compile passes.

The enrichment engine fixture now changes prompt bodies per read, narrows classify to facets and sets
a two-turn header. Its replay assertions check per-step reads, unchanged headers across validation retries,
and no source reads on accepted resume. Acquisition fixtures use temporary physical original storage and
reopen it when constructing replacement workers. Both actual-store workflow suites pass 26 cases each,
AgentToolboxSuite passes 10, and architecture passes all 26 cases in 13 suites. The full format check and
its failure canary pass; all 19 Scala files pass ImportConventions. No whole frozen transcript credit,
enforcement, migration, oracle re-record or native-build result is claimed here.

### 16.30 Stop model inspection after a usable pick

Chain exposes a pure demand for the next missing standing, using the same ordered walk as choose.
ModelPicker fetches one demanded standing at a time for a pick and stops at its choice; the view still
reads every standing without refreshing quota. A later plan is neither logged into nor refreshed after
an earlier usable model. Paid models bypassed by plan-fallthrough consent are not demanded either.

This step groups Chain, ModelPicker, ChainLawSuite and ModelPickerSuite. Both suites pass all 8 cases
each, uncached. Generated incremental traversals equal the existing whole-fact decision and never ask
beyond the selected model; the explicit consent case skips an unknown paid standing. The picker spy
refuses any later client, plan login or refresh and passes. Automation-model compiles. This establishes
selection order, not a whole-run model-limit continuation or frozen transcript comparison.
The full format check and its failure canary pass; all four Scala files pass ImportConventions.

### 16.31 Preserve ordered model override chains

RunOptions retains a Chain for each role override. The strict wire reader parses every ordered model,
refusing an empty or repeated chain; RunSelection likewise parses a run-wide model specification as a
chain. Role overrides still precede the run-wide override, then the live saved/default role chain. Retained
parameter arrays keep their existing first-role precedence; public start validation is a separate boundary.

This step groups RunOptions, RunSelection, RunOptionsParser and its suite, plus ModelPickerSuite.
Automation model/surface compile. ModelPickerSuite passes 9 cases and RunOptionsParserSuite 4, uncached,
including a blocked plan followed by a free model, role-over-global precedence and full-chain preservation.
No stored JSON shape, migration, oracle or enforcement change was made. Mid-call model-limit continuation
and original whole-run transcript comparisons remain separate integration work.

### 16.32 Project repeated CLI assignments into typed request lists

Projection declares an assignment option, its list path and its two record field names. Invocation accepts
repeated occurrences, Fields splits the first equals sign and replaces the baseline list in argument order,
and help prints the declared key/value syntax. Empty keys, values and missing separators refuse locally.
The CLI reference records this descriptor behavior.

This step groups Projection, Invocation, Fields, Shell, AssignmentProjectionSuite and the CLI reference.
Wire-kernel and cli-kernel compile; AssignmentProjectionSuite passes all three cases uncached, including
baseline replacement and retained equals signs. No workflow replay credit or enforcement change is claimed.

### 16.33 Admit public workflow options through the shared run start

RunStart declares fix, rounds, title, kind, query, topics, tags and ordered role-model chains. The shared
controller overlays supplied options on a strict typed parameter record, retaining internal parameters,
normalizing public text and lists, and refusing duplicate normalized roles or malformed chains. Original
and merged documents both pass the configured number and byte limits before admission. Starts without
public options preserve opaque parameter documents for other registered programs. CLI projections declare
the corresponding flags, including repeated model-for assignments; REST and MCP use the same request type.

The scoped ExplicitRunStartOptions tool and fixtures are committed separately from their two caller edits
in Serving and RunSurfaceContract. This step groups those callers with RunInfo, RunOperations, RunControllers,
RunOptionsParser and its seven-case suite, the duplicate-role refusal/wording, the CLI admission contract,
and the three surface reference pages. The strict documentation build passes after correcting an existing
ADR link that pointed outside the published guide. Automation wire/surface and the fresh server compile
pass; RunOptionsParserSuite passes all seven cases uncached. InMemoryStepSuite and PostgresStepSuite pass
64 cases each and RunCatalogueSuite passes six, all uncached. Architecture passes 26 cases in 13 suites.
The full format check and its failure canary pass; all nine changed Scala files pass ImportConventions.
No original transcript credit, enforcement change or native build is claimed.

### 16.34 Separate model handoffs from judged answer retries

RunSteps accepts either a judged answer or a limited model attempt. A limited attempt retains its usage,
cost, trace and error entries, then continues with the same feedback and answer round. The attempt number
still advances. Each execution is bounded by the original answer allowance plus eight model handoffs,
matching RunCtx's call guard. Resume counts its earlier attempts as master does and permits a last answer
after a pause even with zero retries; terminal run state remains the engine's responsibility. Accepted
checkpoints still bypass selection and calls entirely.

This step groups RunSteps, StepState, RunWording and RunStepsSuite. Automation model and surface compile;
RunStepsSuite passes 31 cases and RunModelsSuite passes two, uncached. Five new cases cover handoffs on both
sides of a validation rejection, retained usage/nonzero cost/trace/feedback, zero retries, accepted replay,
bounded calls, paused resume and repeated/wrapped ordinals. The call bound uses the verified StepPhase range
predicate. InMemoryStepSuite and PostgresStepSuite pass 64 cases each; both workflow suites pass 26 each.
Architecture passes all 26 cases after the final range tightening. The full
format check and failure canary pass, and the four Scala files pass ImportConventions. The production model
boundary still needs to request handoffs and repick the live chain; no complete frozen model-chain or
workflow replay credit is claimed.

### 16.35 Retain model-chain reset deadlines through paused runs

Halt.Pause carries an optional reset instant without changing stored rows or wire records. RunSelection
retains the exhausted chain's earliest reset; Engine adopts it when publishing the paused run. Existing
control state takes precedence, including a person's pause with no automatic resume. That request also
prevents the automatic-interruption fallback from scheduling the run again. A new engine can resume the
stored run when its reset arrives. The REST reference describes the deadline and explicit-pause behavior.

The separately committed RetainPauseDeadline tool updates owned extractor patterns in four files; its fixtures
cover foreign pauses, constructor calls, already extended patterns and idempotence. Semantic changes are
in RunSteps, Engine and RunSelection, with ModelPickerSuite and two shared RunControlContract cases. The
other mechanical results are EngineSuite and RunErrors. Automation model/surface compile, and EngineSuite
(4), RunStepsSuite (31), RunWatchdogSuite (3), ModelPickerSuite (9) and RunModelsSuite (2) pass uncached.
The selector asserts the actual pool reset. Shared server tests cover replacement-engine deadline reads,
the due boundary and in-flight person pauses against both quota and interruption returns. InMemoryStepSuite
and PostgresStepSuite pass 66 cases each, both workflow suites pass 26 each, and RunErrorsSuite passes one.
Architecture passes 26 cases in 13 suites. The strict documentation build, full format check and failure canary
pass; all seven Scala files pass ImportConventions. A fresh server compile passes after the known Scala
incremental EndpointSecurityInputsOps CyclicReference; no source workaround was used.
No original transcript credit, enforcement change or native build is claimed.

### 16.36 Classify runtime limits and forecast enough allowance for a call

ModelPicker accepts only exhausted standings from earlier attempts when picking another model. A matching
personal-plan limit records the pool refusal and retains its reset, held-pool and plan-blocked facts; paid
fallthrough still follows the role's consent. A refused allowance of the selected model can also produce
an exhausted standing. Provider failures, mixed failures, another model's limit, metered-provider limits
and shared daily/monthly/run budget refusals do not request handoff.

Admissions forecasts the first window release sufficient for the refused reservation bound, including
when positive headroom remains. Its existing API still forecasts one unit of available capacity. The
forecast uses one traversal after ordering the live history and includes outstanding reservations.

This step groups ModelPicker, Admissions, ModelPickerSuite and AdmissionsLawSuite. Model compilation and
the 12 picker, 13 admission and seven plan-refresh cases pass uncached. New tests cover persistent plan
cooldown, consent, positive-headroom refusal, impossible bounds, refusal before and admission at the due
boundary, and failures that must not hand off. All 218 model cases in 32 suites and all 26 architecture
cases in 13 suites pass uncached, with none skipped. Format
and its failure canary pass; all four Scala files pass ImportConventions. Production RunModels wiring and
full original replay credit remain outstanding; no enforcement, stored shape or native-build change is made.

### 16.37 Repick the effective workflow role after runtime limits

RunModels uses the owned attempt-selection port before each call, including validation retries. It retains
only exhausted model facts within the active checkpoint. A classified runtime allowance or personal-plan
limit returns a limited attempt to RunSteps; other failures keep their pause behavior. A refusal while
recording a pool limit is combined with the original failure and still journals the observed usage/trace.
Production uses RunSelection; explicitly scripted single-model checks use the single-model adapter, and
unconfigured production selection refuses. RunPrograms and composition supply that port.

Checked calls can name the loaded definition's role, preserving prompt-role overrides while keeping the
compiled tool footprint. The three planner call edits use the separately committed UsePromptRole tool;
its fixtures cover all three owners, foreign calls and idempotence. The pause-after-notes test adapter also
preserves the effective role. WorkflowModelReplay accepts pure chain/spending/history settings for actual
engine tests; new enrichment scenarios cover plan limits, provider failure, prompt roles and reset/resume.

This step groups RunProgram, RunSelection, RunModels, RunPrograms, the three planners, Composition, Serving,
the existing model/replay fixture callers, RuntimeWorkflowReplay, CurrencyWorkflowContract and the REST
reference. Server and automation-surface compile. RunModelsSuite passes two cases; InMemoryCurrencyWorkflowSuite
and PostgresCurrencyWorkflowSuite pass 30 each, InMemoryStepSuite and PostgresStepSuite pass 66 each, and
RunErrorsSuite passes one, all uncached with none ignored. The new requests declare explicit budgets, and the
reset fixture allows its earlier limited attempt to count when computing resumed validation retries, as master
does. Architecture passes 26 cases in 13 suites. The strict documentation build, full format check and failure
canary pass; all 14 Scala files pass ImportConventions. Full frozen replay comparisons and exact skipped-model
warnings remain outstanding; no oracle or enforcement change, stored shape or native-build result is claimed.

### 16.38 Record model-chain skips with their allowance facts

RunModels publishes the effective role, passed model, reason and selected model before a checked call. It
remembers the complete passed-model facts for that execution, while run observations also deduplicate the
stored warning text. Accepted checkpoints still bypass selection and warnings. ModelPicker retains the
admission standing and the original allowance limit/reserve for exhausted caps. Wording distinguishes
settled usage from outstanding reservations and reports the configured reserve rather than its reduced cap.
Shared budget diagnostics retain their existing cap identity.

This step groups ModelPicker, RunModels, RunWording, ModelWording, ModelPickerSuite, ModelWordingSuite,
RuntimeWorkflowReplay and the REST reference. The new selector case checks a 20% reserve with 700 settled and 100 outstanding tokens.
The registered enrichment case starts with 1500 tokens spent against a 1k-token hourly allowance and checks
the exact single warning through validation retries, later model steps and accepted-checkpoint resume.
Four wording cases cover compact token scales, USD rounding/units and outstanding reservations. Model,
surface and server compile. ModelPickerSuite passes 13 cases, ModelWordingSuite four, RunModelsSuite two,
and both workflow twins 31 each, all uncached with none ignored. Architecture passes 26 cases in 13 suites.
The strict documentation build, full format check and failure canary pass; all seven Scala files pass
ImportConventions. Complete frozen replay comparisons and exact personal-plan skip wording remain
outstanding; no original transcript credit, oracle or enforcement edit, stored shape or native build is claimed.

### 16.39 Derive queued run context from the registered workflow target

Engine asks its workflow owner for the specification before stamping the version, validating and publishing
the queued run. RunPrograms uses the contributed target definition; programs without a contributed definition
retain their supplied context. A source target supplies its kind and citekey while retaining a linked goal.
A goal target supplies its own goal and clears any source citekey; article and manager targets also clear a
source citekey while retaining their linked goal. Spending and model settings are preserved.

The pure mapping belongs to WorkflowDefinition.Target. Four model cases cover source, goal, article/manager,
stale supplied context and an unlinked source. Existing registered enrichment, acquisition and goal-planning
replays assert their queued context before execution on both stores. Their isolated compositions register
the real owner definitions alongside the programs supplied manually to the engine. This step groups
WorkflowDefinition, Engine, RunPrograms, WorkflowDefinitionSuite, the three replay fixtures,
WorkflowModelReplay and the REST reference. Model and surface compile; WorkflowDefinitionSuite and
EngineSuite pass four cases each. Both workflow twins pass 31 each, both StepSuite twins 66 each, and
RunErrorsSuite one, all uncached with none ignored. Architecture passes 26 cases in 13 suites. The
strict documentation build, full format check and failure canary pass; all eight Scala files pass
ImportConventions. Full original frozen replay comparisons remain outstanding; no oracle or enforcement
change, stored shape or native build is claimed.

### 16.40 Retain the original automation row format in replay comparisons

AutomationTranscript applies the original mask to complete rows, including nested JSON strings, without
adding ignored fields or patterns. It retains write-log sequence numbers, models, usage, prompt hashes,
substantive failures and the distinction between null and empty trace content. Its step/message projection
uses the persisted error document and SQL's six-decimal cost representation.

This step groups AutomationTranscript and AutomationTranscriptSuite. Server test compilation passes, and
the three uncached formatter cases pass: every frozen run row round-trips unchanged, substantive fields
remain present, and null differs from empty. The first captured enrichment execution under development
finishes with its five metered turns, actual facets call, quote retry, source patch and geocoding, but its
comparison still fails on prompt boundaries, validation details, trace timings and added warning fields.
That unfinished replay is not part of this formatter step. No original full-block credit or snapshot
re-record is claimed; original inputs and references remain unchanged.

### 16.41 Measure model execution without erasing whole-step clients

Client progress has a measured-call hook that distinguishes an individual turn from a whole runtime step.
Both observing adapters retain their original client kind, features, result and heartbeat behavior. RunSteps
uses its owned clock to record elapsed spans, including refused calls and unexpected throws. RunModels
attaches per-turn spans to assistant messages and a whole-step span to the final assistant message. Empty
assistant text is stored as null. Millisecond conversion clamps negative and oversized durations safely.

This step groups ModelClient, StepClient, RunSteps, StepAttempt, RunModels, ModelClientProgressSuite,
RunStepsSuite, RunModelsSuite and the REST reference. The focused cases cover observer forwarding, whole-step
type preservation, owned-clock elapsed time for successful/refused/thrown work and bounded conversion.
All 227 automation-model cases in 34 suites pass. Both StepSuite twins pass 66 cases each and RunErrorsSuite
passes one; architecture passes 26 cases in 13 suites. The two RunModelsSuite cases pass again after adding
null-content and measured-latency assertions for plain and whole-step clients. All runs are uncached with none
ignored. The strict documentation build, full format check and failure canary pass; all eight Scala files pass
ImportConventions. The separate first original enrichment comparison is still under development; no full
frozen-block credit, reference edit, enforcement change or native build is claimed.

### 16.42 Trim the enrichment scan before splitting or taking its head

The enrichment owner trims the stored scan before checking for text, taking the classifier's head and
building finding windows. This retains the original load boundary, including a stored trailing newline,
without changing the stored source. Body.Text owns the pure trim operation. BodySuite covers surrounding
whitespace, retained interior blank lines, slicing after trimming and an all-whitespace scan.

This step groups Body, BodySuite and enrich.Services. Library model and surface compile; BodySuite passes
11 uncached cases with none ignored. All three Scala files pass ImportConventions, and the strict documentation
build, full format check and failure canary pass. An initial workflow selector invocation ignored both suites
and establishes no workflow result. The subsequent in-memory replay passes 31 cases; the separate original
case still fails on its retry prompt, structured validation details and two added warning fields. Its head
prompt and assistant trace now match. No full frozen-block credit, reference edit, enforcement change or
native build is claimed.

### 16.43 Return bounded rejected answers with validation corrections

RunModels retains the rejected decoded answer, or the undecoded assistant text, between judged attempts of
one execution. The retry fences that answer, escapes a closing fence inside it and asks for only the listed
corrections without repeating lookups. A resumed execution begins without an earlier answer; model-limit
handoffs preserve the current retry context. Oversized answers are omitted whole rather than truncated.
The live step settings bound previous-answer characters and listed points, with the original defaults of
60000 and 20 and environment overrides. Generation-pinned execution retains the corresponding step settings.

The AST helper StepPreviousAnswer and its positional/named/unrelated/idempotence fixtures are committed
separately. Its result updates existing test step limits. This behavior step groups ModelStep, RunSteps,
RunModels, RunPrograms, StepConfig, Composition, Serving, RunFeedbackSuite, StepConfigSuite, RunModelsSuite,
the provider controller fixture, the two library configuration fixtures and the acquisition/enrichment/goal/
runtime model replay fixtures. Six pure feedback cases cover the first attempt, listed points, fencing,
size boundaries and changed or negative bounds. The model bracket checks both undecoded and decoded rejected
answers in actual later requests. All 233 automation-model cases in 35 suites pass, as do the step configuration
case, two RunModelsSuite cases and five library configuration cases. Both StepSuite twins pass 66 cases each,
RunErrorsSuite one and architecture 26 in 13 suites. These runs are uncached with none ignored. The clean server
compile and complete test compilation pass after the known incremental EndpointSecurityInputsOps cycle;
a fixture's HOCON-text/config mismatch was corrected before the successful run. All 18 Scala files pass
ImportConventions. The generated configuration reference adds only the two settings rows; the strict
documentation build passes. The initial format check missed the then-untracked RunFeedbackSuite; the
post-staging E-FORMAT failure and its repair are recorded in §16.45. The separate first original enrichment
comparison remains under development; no full frozen block, frozen reference replacement, enforcement change
or native build is claimed.

### 16.44 Refresh the generated run-option references

The reference generator publishes the already registered run options from §16.32 and §16.33 in the CLI
usage and OpenAPI document. The CLI line adds the supported fix, rounds, title, kind, query, topics, tags and
role/model assignment forms. OpenAPI adds Assignment and RunModelOverride, Projection.assignments and the
eight RunStart properties; a recursive comparison confirms every existing value remains identical.

This step groups only the generated cli.md and openapi.json references with this ledger entry. They were
produced by generateReferencePages from the compiled registry, and the strict documentation check passes.
No frozen transcript or contract was re-recorded, and this documentation step adds no workflow replay credit.

### 16.45 Start a resumed model execution with fresh retry feedback

RunSteps starts a resumed model execution with empty validation feedback, matching the original RunCtx loop.
It retains the recorded attempt count and therefore the remaining judged rounds. A rejection during the
resumed execution still becomes the next attempt's feedback. The existing pause/resume contract now checks
both boundaries explicitly. RunFeedbackSuite is formatted after the post-staging E-FORMAT check caught the
new file missed by the earlier tracked-only formatting run.

This step groups RunSteps, RunStepsSuite and the RunFeedbackSuite format repair. RunStepsSuite passes 33
cases, EngineSuite four, RunFeedbackSuite six and RunModelsSuite two, all uncached with none ignored.
The three Scala files pass ImportConventions. The full format check and failure canary now pass, as does
the strict documentation check.
No frozen transcript or contract is re-recorded, and no full workflow replay or native build is claimed.

### 16.46 Preserve omitted collections in enrichment answer schemas

The captured answer schema retains its JSON Schema dialect and permits omitted collection properties.
ToolInput.document renders the complete derived document; existing tool-fragment rendering is unchanged.
EnrichmentAnswer represents the optional collections with Option, using Kindlings schema annotations to
retain omittable, array-valued properties and their descriptions. The shared strict JSON configuration stays
in use; no constructor defaults or local codec/config instances are added. Planner normalizes absence at
the wire-to-model boundary with Chimney and retains every supplied proposal.

This step groups ToolInput, ToolInputSuite, EnrichmentAnswer, EnrichmentAnswerSuite, enrich.Planner and
PlannerAnswersSuite. The document case, four wire cases and two planner cases pass uncached with none ignored.
They cover dialect/fragment equality, missing/null/empty/populated collections, strict unknown keys, array
schema optionality, tag descriptions and domain normalization. The existing tool suite and all 26 architecture
cases pass. All six Scala files pass ImportConventions; the full format check and failure canary pass. The
selected original execution confirms the complete classifier answer schema now matches, then fails on the
offered tools' ordering, missing dialect/titles and nullable search collections. That request fixture remains
separate and under development; no full frozen-block credit,
frozen reference replacement, enforcement change or native build is claimed.

### 16.47 Resolve the run-step class explicitly in model fixtures

The surface test compiler reports E050 at three RunSteps constructions: the companion object does not take
parameters. A clean automation-model compile retains the diagnostic, while javap confirms the public class
constructor. RunModelsSuite spells those three calls as new RunSteps with the same arguments and defaults.
Both uncached model-bracket cases then pass with none ignored. The Scala file passes ImportConventions,
and the full format check and failure canary pass. No compiler flag, rule or production behavior changes.

### 16.48 Retain model tool schemas and the declared tool order

Tool contributions distinguish their MCP input fragment from their model schema, with the former retained
as the default for contributions without a separate model document. Library read tools derive both from the
same wire records. Model documents retain the captured dialect and names; MCP fragments retain their existing
title/dialect policy. The private library schema annotation is shared by answer and read-tool records.

RunModels offers the definition's distinct, ordered names only when the tool is both lent and implemented,
and supplies that actual order to whole-step clients. Rendering metadata never calls a tool. WireConfig.OmitNone
lives in the existing boundary-json home and omits absent read-input fields while preserving unknown-field
tolerance; the existing default and strict configurations remain unchanged. Search collections remain
explicit Option values and derive omittable, array-valued properties with their original descriptions.

This step groups AgentTool, RunModels, RunModelsMetadataSuite, WireConfig, LibraryAgentTools, EnrichmentAnswer,
LibraryToolInput, Schemas and LibraryToolInputSuite. The three metadata cases, two existing model-bracket cases,
four read-input cases and four enrichment-answer cases pass uncached with none ignored. All 233 model cases and
20 boundary JSON cases pass. The nine Scala files pass ImportConventions, and the full format check and failure
canary pass. All 26 architecture cases pass after a clean server compile resolves the known EndpointSecurityInputsOps
cycle. The selected original execution matches both the classifier and first findings request, including their
schemas and ordered tool descriptors. It then differs only in the retry's validation bullet: the generic quote
text still lacks the finding location and match score. Its retained previous answer matches byte for byte.
The strict documentation check passes. No full frozen-block credit, reference replacement,
enforcement change or native build is claimed.

### 16.49 Retain structured quote rejections through model retries

The enrichment validator retains the rejected finding's ordinal, claim and measured match ratio. Complete
quote-only rejection sets supply typed problems alongside newline-separated retry feedback; mixed validation
failures retain all their existing feedback. RunProgram.Models.diagnosedFor carries that information through
RunModels and RunSteps without changing existing feedback-only callers. Provider/control halts retain priority.
Exhausted validation returns the typed problems; each refused attempt journals the same structured error.
ServerAnswers and RunErrors preserve the original Content.Proposal inside Run.AtStep.Declined.

This step groups RunProgram, RunSteps, RunModels, RunWording, Enrichment, EnrichmentCheck, the enrichment Planner,
ServerAnswers, RunErrors and their RunStepsSuite, EnrichmentCheckSuite, RunErrorsSuite and workflow-fixture
updates. All five affected production projects and server test sources compile. The 34 RunSteps, nine enrichment
validation, two model-bracket, two error-document and 26 architecture cases pass uncached with none ignored.
The error-document case compares the complete frozen quote error, including its typed data and text.
The first test compile used an unavailable boundary-text import in library-model tests, then dynamic newtype
literal constructors; the corrected tests compare domain values through a private test newtype companion.

The selected original enrichment execution now matches all four model requests, all offered tools/schemas,
the previous rejected answer and the complete failed quote attempt. Its remaining step/message diff is exactly
the two added null warnings fields on accepted classification/findings output. The draft comparison stays
uncredited and uncommitted pending that correction and complete owner-row/file evidence. No frozen answer,
enforcement code or native build changed.

### 16.50 Publish enrichment warnings beside the original answer shape

EnrichmentCheckpoints now uses the existing RunSteps.Codec.warnings channel for accepted classification and
finding warnings. RunSteps publishes these warnings and the accepted checkpoint in one owner transaction;
its existing rollback/replay cases exercise that boundary. The stored JSON contains only the original answer
fields. Restoring an accepted answer returns no fresh warnings because its run warnings are already durable.
This replaces 16.16's optional warning fields and closes the crash window before EnrichSource's subsequent
warning call. Acquisition ranking already uses this same channel. No JSON field is removed by a hand-written
serializer or by comparison normalization.

This step groups EnrichmentCheckpoints and its three-case suite with OriginalEnrichmentReplay and the shared
CurrencyWorkflowContract test registration. The captured first AgentEngine scenario executes the real registered
enrichment contribution, five metered model turns, facets, rejected-quote correction and geocoding. It compares
all four captured first-call requests, complete schemas, ordered tools, budgets, every original step/message
field, and the final source/finding facts. The comparison uses the unchanged frozen answer and existing masks.
All 32 cases pass on each storage twin, including this scenario; RunErrorsSuite's two cases, the 34 RunSteps
cases and three checkpoint cases also pass uncached with none ignored. All 26 architecture cases pass.
The four changed Scala files pass ImportConventions.

This is original model-execution evidence, not complete frozen-block credit: PostgreSQL owner rows, trigger
logs, initial-state/identity and file evidence remain outstanding. S9 remains notYet. No frozen answer,
enforcement code, dependency pin or native build changed.

### 16.51 Wire the catalogue owner into workflow fixtures with an AST

The committed EnrichmentPlacements refactoring tool adds the placement owner only to EnrichmentWiring calls
whose first argument is world.sources, and refuses non-test paths. Its fixture covers matching, already-wired
and unrelated constructors, plus idempotence. The self-test passes. Its separate result updates the three
original/runtime/shared enrichment fixture constructors; production owner construction and rollback cases
require judgement and are wired explicitly in the following step.

### 16.52 Materialize finding-place links with the enrichment publication

The complete PostgreSQL row comparison exposed a real missing owner write: enrichment supplied coordinates
but did not materialize finding_places. FindingPlacements is a catalogue-owned service. Its PostgreSQL adapter
uses the existing materialiseSources repository operation, including spatial tolerance and all matching places.
Its in-memory adapter replaces only that source's finding facts and assignments through the existing geometry
policy. Unrelated facts/assignments remain unchanged, an empty replacement removes the source's assignments,
and repeated replacement is idempotent. The source write's existing library grant gates this derived write.
Enrichment publishes the source patch, findings, derived links and checkpoint through the same shared owner
transaction, including a patch rebuilt after a stale revision. Production uses the configured point tolerance.

This step groups FindingPlacements, FindingPlaces, PostgresGazetteerRepository, FindingPlacesSuite, enrichment
Services/EnrichmentWiring and production Composition/Serving wiring. CurrencyWorkflowContract and both store
factories supply the same owner, and add a real source/finding/placement rollback case. The AST result changes
EnrichWorkflowReplay, RuntimeWorkflowReplay and OriginalEnrichmentReplay. TestComposition supplies its in-memory
owner. The original captured scenario additionally checks its place's finding count on both stores.

All 33 workflow cases pass on each store, seven placement cases pass, both error-document cases pass, and all
26 architecture cases pass: 101 uncached cases, none ignored. The standalone rollback selection also passes
once on each store. All affected production projects and server test sources compile. Initial edits were
corrected for E-FOLD, named period arguments, coordinate field names, missing test imports and a mistakenly
capability-bearing service protocol; the final protocol follows the existing catalogue owner-service pattern.
A clean server compile resolved the previously observed EndpointSecurityInputsOps compiler cycle. All 16 Scala
files inspected before separating the row-audit draft pass ImportConventions; the full format canary/check and
strict documentation check pass. No enforcement code, dependency pin or native build changed.

### 16.53 Full-row replay differences remain explicit and uncredited

The separate draft whole-row check reads every PostgreSQL table under master's original exclusion list and
xmin boundary, with the original masks and no new field or audit-sequence normalization. Its latest execution
fails with `munit.ComparisonFailException: values are not the same`. The model requests, complete step/message
rows, sources, findings, finding_places and queue_items match. Remaining differences are agent_leases (the
fenced tenure already accepted under migration §6 Q3), jobs.detail containing the saved principal and empty
continuation, and physical write/audit rows and counts. Removing saved authorization or adding redundant SQL
writes solely to reproduce that audit sequence is not treated as a parity fix.

**Accepted (owner, 2026-12-22, the functional parity bar):** these whole-row differences — `jobs.detail` carrying
the saved principal and continuation, the fenced `agent_leases` row, and the physical write/audit rows and counts —
are accepted deltas, not parity failures. Identical rows are not required; the workflows are proved by their
functional two-twin contracts and resume tests instead of a whole-row master comparison.

The owner was asked directly whether to record explicit deltas for saved execution context and changed SQL
audit patterns, retaining the immutable master reference and strict expectations for the specific differences.
The answer above settles it. The failing experiment is separate from the green committed model/owner
contracts, and no whole original block is credited. S9 remains notYet; the executable ledger's original rows
are unchanged. The remaining original engine/chain/quota/refresh/plugin, goal-plan, auto-enrich and scheduler
families still need complete causal owner-row/file, identity and cross-reading evidence. Upfront owner target
and model admission, and the exact personal-plan cooling warning, also remain outstanding. No snapshot
replacement, relaxed comparison or enforcement change has been made.

### 16.54 Start refusals before any run row

A start is admitted by automation-model `RunAdmission` before `Engine.start` writes a row: the workflow's target
must exist (`WorkflowDefinition.presence`; compile-article alone may name a new article), a source target follows a
rename to its current citekey and a goal target its current slug, a named goal (`--goal`) must exist, and every role
the workflow uses — and every `modelFor` override role — must have a chain with a usable model now. A chain whose
every usable model is spent still queues (the run pauses on it); an unconfigured role is refused, as master's
`chainFor` refuses it. `RunProgram.admitted` and `Engine.Workflows.validate` return the admitted request, so the
canonical target is the one stored. The server's `ServerRunTargets` reads the library, research, goal and manager
owners; `RunSelection.usable` views the chain without reserving. The personal-plan cooling warning's wording is not
required (owner, 2026-12-22).

Proof: `RunStartContract` on both twins (3 + 3: renamed and missing sources; missing article, compile-article's
new article, missing goal and named goal; a role and an override role with no model; no run row on any refusal),
`ModelPickerSuite` (no chain, an unpriced chain, a `--model` that cannot run, an override, a spent day cap that is
admitted), `EngineSuite`.

### 16.55 Audit: each S9 workflow's two-twin contract and resume over master-shaped checkpoints

| workflow | functional two-twin contract | resume over master-shaped checkpoints |
|---|---|---|
| currency-check | `CurrencyWorkflowContract` (owner rows once, four-checkpoint replay, dry) on both stores | end to end: a run master paused after `load` and `assess` continues at `followups` without assessing again (both stores); codec: `WorkflowCheckpointsSuite` |
| enrich-source | `EnrichWorkflowReplay` scenarios in `CurrencyWorkflowContract` (proposal, automatic, unknown place, no text, upstream down, auto-ingest) and `RuntimeWorkflowReplay` on both stores | codec: `EnrichmentCheckpointsSuite` reads master's flat classification, findings, loaded, geocoded and upstream rows; end to end: a run master paused after `load` and `metadata` resumes, loads nothing again (one upstream work lookup, not two) and writes its findings, notes, references and status once (both stores) |
| acquisition-sweep | `AcquisitionWorkflowReplay` scenarios (queued, dry, empty, claims, legal, resume) on both stores | codec: `AcquisitionCheckpointsSuite`, now with master's empty discovery that omits the stored DOI map; end to end: a run master paused after `discover` (master's flat candidates and stored DOI map) resumes with an empty upstream, ranks and queues the five picks as a fresh run does (both stores) |
| goal planning | `CurrencyWorkflowContract` (validates, waits for approval, resumes owner effects; dry; approved plans; rejection; sub-goals) on both stores | codec: `GoalCheckpointsSuite` reads master's load, propose, verify, approve, apply and close rows (shapes from master's `GoalAgentsRunSuite`); end to end: a run master paused after `propose` resumes without a model call, verifies, waits for the approval and applies it (both stores) |

Each seeded run is paused as master left it (queued → running, master's checkpoint rows, paused), then resumed by
`Engine.control(Resume)` and executed to its end (`CurrencyWorkflowContract.pausedByMaster`).
## 17. S10: research workflows, first part (branch `m9-s10`, 2026-12-22)

Owner decision relayed by the coordinator on 2026-12-22: the cut-over bar is functional parity, not identical
answers. S10 proves behaviour with functional and law tests and two-twin contracts; block-for-block replay of master's
recorded runs is not required. Required instead: existing review ledgers, checkpoints and in-progress reviews in live
data load and continue on next. Frozen answers are unchanged.

### 17.1 Subject proposals are written through the owned codec port (shared interface)

`ApprovalService.Proposals.subject` writes an `article-filter`, `article-plan`, `article-publish` or `hint-effect`
payload through the retained `AdditionalProposal` shapes (Chimney into the stored records; an issue's agents actor is
kept as master's `plan-quota` cause). Its own commit, named for the interface, so S9 rebases over it.
`ProposalWritingSuite` passes 5 (a new case: filter and plan round-trip byte for byte, the plan's dropped reasons keep
their actor).

### 17.2 infer-filter v1

Research-model `domain.research.workflows`: `FilterInference` (the pure checks: an answer must select by query, topics
or tags and give a rationale; the filter's total lies within the configured least/most and it returns the configured
share of the article's cited sources; a failing answer goes back with every reason on every round but the last, where
nothing is proposed; limits bounded as master's) and `InferFilter` (the program: load · propose · record · close, or
load · close when the article records a filter already). Research-surface `FilterInferrer` (the checked model step over
the canonical `filter-inferrer` definition; the corpus is measured inside validation through the owner's reach port)
and `UnfilteredArticles` (the owner: the article and the sources it cites outside its Not used section through
`CritiqueService.cited`, corpus vocabulary, reach through `Coverage.selecting`/`SearchService`, the `article-filter`
proposal through `ApprovalService.propose` with the configured decision policy and the approval settlement, the UTC
worklog line through `QueueService`). The record step runs under the answering model's creator. Research-infra
`stored.WorkflowCheckpoints` holds its checkpoint rows; research-wire `FilterAnswer` its answer schema; research-config
`InferFilterConfig` its settings (`agents.infer-filter.*`; two new keys replace master's constants, migration §6).
`FilterEffect` now refuses (`FilterEffect.Refused.Recorded`, conflict) an approval whose article meanwhile records a
filter, as master's `applyProposal` did; the approval fails and the person's filter stays. Serving loads the settings
and Composition registers the definition and program in `AgentRegistry`.

| suite | cases |
|---|---:|
| research-model `FilterInferenceSuite` | 5 |
| research-config `InferFilterConfigSuite` | 2 |
| research-infra `WorkflowCheckpointsSuite` | 2 |
| server `InMemoryResearchWorkflowSuite` / `PostgresResearchWorkflowSuite` (real engine, both twins) | 5 + 5 |
| server `InMemoryApprovalEffectsSuite` / `PostgresApprovalEffectsSuite` (regression) | 9 + 9 |

The workflow contract covers: a refused answer retried with the measured reasons and the checked filter proposed as an
open approval the run does not wait for, approving it records the filter; automatic `article-filter` for a person's
run records the filter at once; a dry run writes no approval, filter or log line and keeps the would-write payload; an
article with a filter is closed with no model call; the last round proposes nothing; approving after a person set a
filter fails without overwriting it.

Also uncached on this head: research-model `testOnly *` (16 suites), research-config `testOnly *` (7 cases),
`SettingsContractSuite` 9, `AgentToolboxSuite` 8, `AutomationRegistrySuite` 2, `architecture/testOnly *` 26 cases in
13 suites (the first run caught `WorkflowStorage` named twice among infra parts; research's facade is now
`ResearchStorage`). `format-check.sh` with its canary passes; ImportConventions inspected the 27 changed Scala files
and requires no changes. Pinned JDK 25.6.5.1, guarded cluster on 55473, no native build, no MCP/REST/CLI operation added.

### 17.3 What S10 still lacks

review-article v6 (panels, fixer through `DraftService.checked` and the verified critique pairing, ledger writes,
rounds, role overrides, compare), compile-article v2, propose-articles v1, `ArticleObjectives` and the `objectives · 1`
registry row, and the owner's required resume of a master-shaped in-progress review from its checkpoints. Master-shaped
review ledgers already load (M5 `LedgerStoredSuite`, four cases including master's populated ledger); in-progress
review checkpoints cannot resume until review-article's checkpoint codecs exist. No manager registration (S11).

### 17.4 review-article v6, parts 1 and 2: checkpoint rows and ledger rules (branch `m9-s10`, 2026-12-22)

Parts 1 and 2 of the three-part split 17.3 proposed; part 3 (the panels, the fixer, the re-checks, the program and its
wiring) is not started.

| part | built | proof |
|---|---|---|
| model values | research-model `workflows.ReviewArticle`: `Step` (master's checkpoint names and numbering: `ledger`, `snapshot-r`, `mechanical-r`, `rules-r`/`cold-reader-r`/`skeptic-r`, `ledger-r`, `merge-r`, `proposals-r`, `fixer-r`, `patch-r`, `<reviewer>-check-r`, `record`), `Verdict`, `Snapshot` (with the recorded filter's coverage as `Snapshot.Filtered`, cited sources, the critique checklist as `Critique`), `Report`, `SpotCheck`, `Aside`, `Merged` (and `Merged.of`, master's merge of the open findings: code's first, then each reviewer's by number; a MAJOR the run's final pass deferred counts minor), `Fix` (and its `Ledger.Answer`), `Patched`, `Line`, `Edited` (master's edited passages: a paragraph LCS, widened by the margin, under their heading, plus the removed paragraphs) and the `Codecs` port | `ReviewArticleSuite` (4: the fifteen step names, merge order and deferral, the unchanged-body law, passages with neighbours, headings and removals) |
| ledger rules | research-model `articles.review.Ledger`: `absorbed` (master's `absorb`: a finding the ledger holds keeps its id; fixed → reopened and counted, rejected → reopened and escalated, a declined or set-aside one reopens only as MAJOR; new ones numbered per reviewer), `checked`, `mechanicalRechecked`, `termCountRechecked`, `learnt` (trimmed, held once, the newest 15), `rechecked`, `fullPass` and `targetedPass` (the ledger half of master's `absorbFull`/`absorbTargeted`; the panel's merge, one-per-pair and held pair checks stay part 3's), `fixed` (master's `applyFix`), `deferredFinal` (the final pass verifies), `notes`, `stubborn`, `backlog` (the one backlog item's text, its cut, `Backlog.collapsed`/`legacy`); `Ledger.Check`, `Recheck`, `Rejection`, `Declined`, `SetAside`, `Answer` | `LedgerRulesSuite` (18, including the laws: absorbing the same findings twice changes no id and adds no entry; a final pass over an unchanged ledger defers nothing) |
| stored rows | research-infra `stored.ReviewCheckpoints` (`ResearchStorage.reviewArticle`): one row per master checkpoint shape — snapshot (coverage with filter, cited, not used, statuses, edges, searches, reasons, drift, event leads, critiques; cited sources; checklist), mechanical findings, panel report (checks, spot-checks, proposals, not-material rulings), merged, proposals, fix (edits with their skip, rejections, set-asides, repairs, not fixed, pairs aside, reasons), patch, re-check, record; the ledger through the M5 `LedgerStored` (whose finding writer is now shared). Fields later master versions added are optional, so earlier checkpoints read; vocabularies keep master's wire spellings | `ReviewCheckpointsSuite` (6: every step's master document read and written back equal — with, without and before the coverage fields; a run paused at `skeptic-check-2` read step by step through the codec its name names; null, cut, unknown reviewer or severity refused) |

The documents are master's shapes with synthetic text: the recorded `ReviewArticleRunSuite` answers and the two paused
live runs (`skeptic-1`, `skeptic-check-2`), whose keys, nested keys and vocabularies (verdicts, severities, reviewers,
source statuses, edge kinds, edit ops, pair keys, lead sizes) were read with read-only `query` statements; no personal
text was copied. A master edit's skip reason (`problem`, a structured problem, null in every live fixer checkpoint
since 2026-09-23) is kept as its compact JSON text.

Uncached on this head: research-model `testOnly *` (19 suites), research-infra `testOnly *` (on `histmersion_test`,
55473), `architecture/testOnly *`, `format-check.sh`. Pinned JDK 25.6.5.1, no native build, no operation added.

What part 3 builds on: the step names and codecs above (`steps.code`/`steps.restored` with `ReviewArticle.Step.*` and
`ResearchStorage.reviewArticle`), `Ledger.fullPass`/`targetedPass`/`fixed`/`deferredFinal`, `Merged.of`, `Edited.of`
and `Ledger.backlog`. Still to build there: the mechanical checks, the reviewers' answers and their validation (spot
rule, critique rule, held pair checks, one finding per pair), the fixer through `DraftService.checked` with the guards
(regression guard, pairing repair), the patch and ledger writes, the critique reasons, proposals through
`ApprovalService`, rounds, the confirming panel, role overrides, compare, the record line and the backlog item's write.

### 17.5 review-article v6, parts 3 to 5: panel, fixer, program and resume (branch `m9-s10`, 2026-12-22)

| part | built | proof |
|---|---|---|
| engine | automation `RunProgram.Models.branch`: a checked model step as a `RunSteps.Branch`, so the three reviewers run as parallel branches with the same retries and validation as `checked` (`RunSteps.modelBranchWithRound`; `RunModels.answering` shared by both) | `RunStepsSuite`, `RunModelsSuite` |
| panel (3) | research-wire `workflows.ReviewAnswer` (the five answer schemas in master's field names); research-model `workflows.ReviewPanel`: the mechanical checks (uncited paragraphs, formatting, the regression of a revision), the answers' validation (spot rule: a spot-check's quote must be found in its source's record, master's quote matcher and ratio; critique rule; held pair checks; one finding per pair; scope), the targeted re-check and the merge; research-surface `ReviewPanelist` (the three reviewers and the re-checkers as model steps, their prompts and ledger text), `ReviewRecords` (a run's source records) | `ReviewPanelSuite` (11) |
| fixer (4) | research-model `workflows.ReviewFix` (the fixer's answer checked: rejections, declined, set-asides, coverage reasons, the regression guard, the last round's edits dropped); research-surface `ReviewFixer` (through `DraftService.checked` with `CritiqueService` pairing and its verified repair), `ReviewWrites` (the ledger put, critique reasons, proposals through `ApprovalService`, the patch on the read `updatedAt`, a stale write a conflict that keeps the stored body); `LedgerService.put` on both twins | `ReviewFixSuite` (6), `ReviewServiceContract` (ledger put replaces, both twins) |
| program (5) | research-model `ReviewArticle` as a `RunProgram` (pipeline `review-article`, version 6): the ledger, the full pass (snapshot, mechanical, panel, ledger, merge, proposals), rounds of fixer, patch and targeted or full re-check, the confirming panel per `final-panel`, the record step (the log line, the one backlog item written, rewritten or closed, legacy items closed, the ledger's task); research-surface `ReviewedArticles` (its owner); research-config `ReviewArticleConfig` (`agents.review`, new key `backlog-chars`); registered in `AgentRegistry` through `ResearchWorkflowsWiring` with its settings graph node `agents.review-article` | `ReviewArticleConfigSuite` (2), `SettingsContractSuite`, `ReviewWorkflowContract` on both twins (below) |

`ReviewWorkflowContract` (server; `InMemoryResearchWorkflowSuite` and `PostgresResearchWorkflowSuite`, scripted
provider answering by the requested answer shape), five cases on each twin: a review asks the three reviewers at once,
writes the ledger and the log line (steps 1 to 10 in master's numbering); a fix run writes the revision, re-checks it and
closes the fixed finding; a dry fix run writes nothing and still re-checks; **resume after `merge-1`**: a master-shaped
ledger and a master run journalled through `merge-1` (seqs 1 to 8, master's JSON documents) continue at `proposals-1`
with no model call; **resume at `skeptic-check-2`**: a master fix run journalled through `rules-check-2` and
`cold-reader-check-2` asks only the skeptic's re-check (one model call), then writes `ledger-2`, `merge-2` and `record`
(seqs 14 to 18) and both findings end fixed.

Not built here: `ReviewComparison` (`agent compare` of review runs); the spot-check's "read by a tool call in the step"
(only the quote against the source's record is checked); validator warnings are not surfaced on the run; a dry
multi-round fixer checks its edits against the stored body; role overrides go through `RunSelection` and have no case of
their own. No MCP/REST/CLI operation was added (no contract snapshot changes). The new setting
`agents.review.backlog-chars` (master's `TaskTextLimit(1500)`) is listed in `rewrite/migration.md` as proposed.

Uncached on this head: research-model `testOnly *` (21 suites), `InMemoryResearchWorkflowSuite` 10 and
`PostgresResearchWorkflowSuite` 10 (55473, `histmersion_test`), `InMemoryReviewServiceSuite` 8,
`PostgresReviewServiceSuite` 9, research-surface `testOnly *`, `ReviewArticleConfigSuite` 2, `SettingsContractSuite` 9,
`InMemoryCurrencyWorkflowSuite` 7 and `PostgresCurrencyWorkflowSuite` 7, `RunStepsSuite`, `RunModelsSuite` 2,
`architecture/testOnly *` (13 suites), `format-check.sh` with its canary. Pinned JDK 25.6.5.1, no native build.

### 17.6 Compare, the article objective, warnings and role overrides (branch `m9-s10`, 2026-12-22)

| item | built | proof |
|---|---|---|
| compare (shared interface, own commits) | automation-model `agents.OutputComparison` (a workflow's comparison for its pipeline; each run's attempts and short label in, a generic table of rows and titled sections out); `RunControllers.compare` hands it the runs and `RunInfo.StatusReply.outputs` carries it; `RunInfo.compared` renders master's Outputs table | `RunSurfaceContract` case on both step twins (`InMemoryStepSuite`/`PostgresStepSuite` 58 + 58) |
| review compare | research-model `workflows.ReviewComparison` (master's #992: last verdict, rounds, round 1 per reviewer and by kind, each run's round-1 majors in master's line, the majors two runs share — same quote, or same place and a problem at least half alike, one to one; `Ledger.sameMajor`, `Ledger.Finding.Line`), decoding the merge, panel and mechanical checkpoints through the stored codecs, so master-written runs compare; registered with the run controllers | `ReviewComparisonSuite` (4: master's two-run expectations, overlap, symmetry law, the table); `ReviewWorkflowContract` compare case on both twins |
| objective (shared interface, own commit) | automation-model `ObjectiveProgress.linked` and `finished(subjects)` (master's two questions, in goal slugs and subjects) | `WorkflowsSuite` |
| article objective | research-model `workflows.ArticleObjectives`: a goal's article links; finished = master's `passedReview` (a ledger with no open MAJOR and no review-manager item — article-review, infer-filter, article-extend — pending, held or active); registered in `AgentRegistry` | `ArticleObjectivesSuite` (2), `ArticleObjectivesContract` on both goal twins (`InMemory`/`PostgresCurrencyWorkflowSuite` 8 + 8), `AutomationRegistrySuite` (engine.txt `objectives 1`) |
| #1840 warning | `ReviewPanel.unverified`: a kept rules report with fewer verified spot-checks than required writes `rules: unverified — spot-checks: N of the M required …` on the run | `ReviewPanelSuite` case; `ReviewWorkflowContract` case on both twins |
| role overrides | the review rig selects through the production `RunSelection` (saved settings, chains, picker, plan refresh) | `ReviewWorkflowContract` `--model-for` case on both twins (per-role model over defaults and over a run-wide model) |

Uncached on this head: research-model `testOnly *` (22 suites), research-surface `testOnly *`, `WorkflowsSuite` 11,
`InMemoryResearchWorkflowSuite` 13 and `PostgresResearchWorkflowSuite` 13, the step and currency twins above,
`AutomationRegistrySuite` 3, `McpContractSuite` 2, `AgentMcpSuite` 6, `OpenApiContractSuite` 3,
`OpenApiComparisonSuite` 2, `AutomationOperationsReplaySuite` 1, `architecture/testOnly *` (13 suites),
`format-check.sh` with its canary. `McpSuite` fails one case on this head for a reason outside S10: its expected
tools/list lacks the four approval tools (`list_approvals`, `decide_approval`, `approval_digest`, `decide_approvals`)
the operations catalogue offers; S10 adds no tool.

Still lacking: compile-article v2 and propose-articles v1 (both not started; the `article-plan` payload writer exists,
approving a plan is the seeding manager's, S11). The spot-check's "read by a tool call in the step" is still not
checked. Two warnings stay for later: a resumed run repeats the spot-check warning when the panel step is replayed, and
master's per-dropped-spot-check `rules: dropped —` lines are not written. Composition's incremental compile crashed
twice in the capture checker (`CyclicReference … EndpointSecurityInputsOps`); `server/clean` then compile passes.

### 17.7 compile-article v2 and the approval tools in McpSuite (branch `m9-s10`, 2026-12-22)

`McpSuite`'s expected tools/list now holds S8's four approval tools (`list_approvals`, `decide_approval`,
`approval_digest`, `decide_approvals`) after `run_status`, the operations catalogue's order; checked against the live
listing (9 cases pass). S10 adds no tool, endpoint or CLI command.

| part | built | proof |
|---|---|---|
| model | research-model `workflows.CompileArticle` as a `RunProgram` (pipeline `compile-article`, version 2; master's steps `snapshot`, `filter`, `extract-n`, `evidence`, `draft`, `approve`, `write`, `review`, `close`), `CompileEvidence` (the claim check: every quote found in the source's record by the review's quote matcher and ratio, confidence words, the claim cap, a reason for an unused source; on the last round unverifiable claims are dropped and kept as warnings; the evidence model: due weight, the disagreement links among the filter's sources, the disputed, Not used with retracted sources), `CompileDraft` (the self-check on M5's `DraftService.checked` and the review's mechanical findings — links, escaped brackets, Sources cited, hand-written Not used and Method, uncited paragraphs, filler, the kind's sections — plus master's own: citations outside the claim table, the first citation of a non-current source states its status, the new article's title and summary, the reasons' checks, every tabled source cited or reasoned; fatal flaws go back on every round, the rest are kept on the last and listed in the approval) | `CompileEvidenceSuite` (6), `CompileDraftSuite` (5) |
| stored rows | research-infra `stored.CompileCheckpoints` (`ResearchStorage.compileArticle`): master's document for every step (snapshot with its filter or its query/topics/tags, filter, extraction, evidence with its claims object, draft, write with its boolean, review run id or null, close line); the approval through automation's `ApprovalCheckpoint` codec. Vocabularies keep master's spellings (read from the live checkpoints with read-only `query` statements, no text copied) | `CompileCheckpointsSuite` (4) |
| surface | research-surface `ArticleCompiler` (the extractor and writer as checked model steps over the canonical definitions; the draft is checked against the corpus inside validation), `CompiledArticles` (the owner: snapshot and the run's filter, the filter's sources capped at `max-sources` with a warning, the evidence's links through `CitationService.disagreeing`, the blocking `article-publish` approval written through `ApprovalService.Proposals.subject`, the write — a new article only while its slug is free, an extension with the snapshot's update token checked first, a task item and warning when either fails, the filter and reasons recorded —, the chained review-article run with fix and the review roles' `--model-for`, the goal link, the UTC worklog line); research-wire `CompileAnswer`; research-config `CompileArticleConfig` (`agents.compile`, `agents.verify.quote-min-ratio`, `limits.coverage-reason-chars`; no new key) | `CompileArticleConfigSuite` (2) |
| server | `ResearchWorkflowsWiring.compileArticle`, settings graph node `agents.compile-article`, `AgentRegistry` registration, the `Children` port (engine start under the held agents lease with the run-budget defaults) | `CompileWorkflowContract` on both twins (below), `AutomationRegistrySuite` 3, `SettingsContractSuite` 9 |

`CompileWorkflowContract` (server; `InMemoryResearchWorkflowSuite` and `PostgresResearchWorkflowSuite`, 20 + 20 with
the filter and review contracts), seven cases on each twin: a create run extracts each source, drafts, waits on the
open `article-publish` approval, and once approved writes the article with its filter, chains a review-article run
(origin `run`, parent, goal, `fix`), links the goal and logs; the self-check sends a draft with an uncited paragraph
back with that reason; a dry run opens no approval, writes nothing, starts no review and keeps the would-write payload;
a rejected draft is not written; an extension reads only the source the article does not cite, and a write while it
waits leaves the person's text, a warning and a task; approved in time it appends under the named heading and records
the run's filter; **resume**: a master-shaped run journalled through `extract-1` (master's documents) continues with one
extraction and the draft, no model call repeated, seqs 1 to 6.

Not built: propose-articles v1; the autopilot's `checked` decision of `article-publish` (S11); the writer's
`check_edits` tool is offered by the definition but the step passes no tool, as review-article's fixer does; master's
up-front refusal of a new article without a title or filter is now the snapshot step's failure.

Uncached on this head: research-model `testOnly *` (24 suites), research-surface, research-infra and research-config
`testOnly *`, `InMemoryResearchWorkflowSuite` 20 and `PostgresResearchWorkflowSuite` 20 (55473, `histmersion_test`),
`McpSuite` 9, `McpContractSuite` 2, `AgentMcpSuite` 6, `OpenApiContractSuite` 3, `AgentToolboxSuite` 8,
`AutomationRegistrySuite` 3, `ResearchContributionSuite` 23, `SettingsContractSuite` 9, `architecture/testOnly *`
(13 suites), `format-check.sh` with its canary. Pinned JDK 25.6.5.1, no native build.

### 17.8 propose-articles v1, start refusals, the stale-patch trap, offered tools (branch `m9-s10`, 2026-12-23)

| item | built | proof |
|---|---|---|
| refusal at start (shared interface, own commit) | automation `RunProgram.admitted` (default: admit), asked by `RunPrograms.validate` and the server's generation programs after the run options parse; compile-article refuses a new article without a title (`Untitled`) or a filter (`Unfiltered`) before a run row exists, as master's `start_run` did | `CompileWorkflowContract` case on both twins (no row created; an existing article needs neither) |
| stale patch inside a step | a `Stale` from `WritingService.patch` inside the step's publication aborts the step even when matched: review-article failed when a person edited the article while the fixer worked. `ReviewWrites` now compares the stored update time with the snapshot's first and takes the conflict path (warning, full re-review), as `CompiledArticles` does | `ReviewWorkflowContract` case on both twins (edits during the fixer's turn; failed on the in-memory twin before the fix) |
| `check_edits` | `RunModels` replaces a step's tool list with the contributions its definition allows, so compile-writer and article-fixer were already offered `check_edits` (the extractor nothing); no code change | assertions in the compile and review contracts on both twins |
| propose-articles v1 | research-model `ProposeArticles` (pipeline `propose-articles`, version 1; master's steps `load`, `propose`, `record`, `close`) and `ArticlePlanning` (the pure checks: a valid free slug, a title, a known kind, a filter; the least sources; less than the most overlap with the area's articles and the ones proposed before it in the plan; too many articles; a plan nothing survives goes back with its reasons until the last round); research-surface `AreaPlanner` (the checked model step, the corpus reach and slug checks) and `PlannedAreas` (the goal, its parents and sub-goals, their linked articles with filters and citations, queries, vocabulary; the `article-plan` approval opened through `ApprovalService.Proposals.subject`, not waited for; the UTC log line); research-wire `ArticlesAnswer`; research-config `ProposeArticlesConfig`; research-infra `stored.ProposeCheckpoints` (master's documents, dropped reasons as objects or plain text, the `plan-quota` actor kept); registered in `AgentRegistry` with the settings node `agents.propose-articles` | `ArticlePlanningSuite` (5, with the law that an article overlapping one proposed earlier in the plan is dropped), `ProposeCheckpointsSuite` (3), `ProposeArticlesConfigSuite` (2), `SettingsContractSuite` 9; `ProposeWorkflowContract` on both twins (4): the new article kept and the taken, thin and overlapping ones dropped with an open plan approval and the log line; a plan nothing survives goes back, and on the last round no approval is opened; a dry run keeps what it would write; **resume**: a master run journalled through `propose` opens its plan with no model call |

master's `VocabularySize` (40) and `OverlapCap` (1000) constants are now `agents.seed.vocabulary` and
`agents.seed.overlap-sources`, listed as proposed in `rewrite/migration.md` §6. The articles a seeding manager has
planned enter the area through `ProposeArticles.Planned`, which S11 implements (none until then); the autopilot's
checked decision of `article-plan` is S11's too.

Uncached on this head: `InMemoryResearchWorkflowSuite` 26 and `PostgresResearchWorkflowSuite` 26 (55473,
`histmersion_test`), research-model `testOnly *` (25 suites), research-surface and research-config `testOnly *`,
`ProposeCheckpointsSuite` 3, `AutomationRegistrySuite` 3, `McpSuite` 9, `AgentMcpSuite` 6, `AgentToolboxSuite` 8,
`ResearchContributionSuite` 23, `WorkflowsSuite` 11, `SettingsContractSuite` 9, `architecture/testOnly *` (13 suites;
the first run caught `PlanAnswer` named twice among wire parts, now `ArticlesAnswer`), `format-check.sh` with its canary.

## 18. S11–S13: managers, the scheduler and focus, the autopilot (branch `m9-s11`, 2026-12-23)

### 18.1 Pending with the kinds

- **The kinds' own state marks on the wire item are pending with T3/T4.** Master's item answer showed marks that each
  kind reads out of its item state (a review item's runs and stop, a compile item's spec title, a watcher sweep's
  last run). On `m9-s11` the wire item (`api.automation.managers.ManagerInfo`) carries the stored state's generic
  fields only, because no kind is registered yet (`managerKinds` is empty until S9's and S10's workflows are on the
  stack). The library's and research's kinds (plan §8 T3, T4) add their marks when they register. This is a slice
  still being built, not a capability difference, so it has no §6 row.
- **`CompileSpecs` reads master's stored `article-compile` specs.** The live corpus (1,613 rows, read-only, 2026-12-23)
  has one shape: `{"spec": {"why", "kind", "title", "filter"}, "history": [], "reopened": 0}`, with every filter
  field present, `from` and `to` written as explicit `null`, and `query` `null` in 16 rows. `PlannedCompilesSuite`
  reads that shape (made-up values), with a query and with a `null` one.

### 18.2 The scheduler service, its surfaces and its contracts (T20–T22)

| item | built | proof |
|---|---|---|
| T20 `SchedulerService` | automation-model `scheduler.Snapshot` (one pass's batched facts: candidates from every active manager's due items whose item kind declares a job type, the runs that occupy a place — queued or running, a person's too, never one waiting for a person —, each manager's busy and most runs, recent job types, the drain, the unfinished goals' stall facts), `SchedulerService` (trait, `Implementation` over `agent_autopilot.scheduler_*`, `InMemory`; `pass(excluded)`, `dry`, `status`, `why` by id or open target, `stalls`, `choose` with by/at; the last pass held by the service), the pure `decided` (snapshot → `Ranking` → `Pass`) and `explained`, `Stalls` (closed codes and unblocking actions, one deterministic reason per goal); automation-infra `PostgresSchedulerRepository`; server `SchedulerSnapshots`. The supervisor's round-robin placeholder (`managers.Admission`) is gone: the tick asks the scheduler, starts what it admits, and re-asks without an item whose kind only pre-checks or settles, so a sweep waiting on its search job never holds a place. Job types are the registered item kinds'; `type-weights`/`type-priorities` naming another are refused at start | `StallsLawSuite` 3, `SchedulerConfigSuite` 2, `SupervisorContract` (both twins) |
| T21 surfaces | automation-config `SchedulerConfig`, `FocusConfig`; automation-wire `api.automation.scheduler` (`SchedulerOperations`, `SchedulerInfo`); automation-surface `SchedulerControllers`, `SchedulerHandlers`, `SchedulerAnswers`; server `FocusFacts`. REST, MCP and CLI: `scheduler` (GET /api/agents/scheduler), `scheduler_strategy` (POST), `scheduler_why` (GET /api/agents/scheduler/why/{item}), `stalls` (GET /api/agents/stalls), `focus` (GET /api/agents/autopilot/focus), `focus_set` (POST). The focus holds nothing (`inForce` false, as master after the focus release); its pins and priorities rank the scheduler's goals | `SchedulerOperationsSuite` 3; reference pages regenerated; `McpContractSuite`, `OpenApiContractSuite`, `ReferencePagesSuite` |
| T22 contracts | `SchedulerServiceContract`, mixed into `SupervisorContract`, so it runs on `InMemorySupervisorSuite` and `PostgresSupervisorSuite` (55473 `histmersion_test`): a person's run takes a place and a run waiting for a person frees it; manager-full and another writer on the target (busy); #130 the dry pass starts, writes and spends nothing and reports the free places; the drain admits nothing; a strategy kept with by/at, read by a fresh service, default back to config; why by id and by target, not found otherwise. `NonBlockingTick` (#130): with a search job blocked on a latch the tick, status, why and the item list answer, the next item takes the place. #121/#128: `StallsLawSuite` projects every `Pass.Why` and stall code onto its goal with one unblocking action and one deterministic reason | as listed |

Open in S12, with reasons: the pass reads no plan pool and has no budget, daily-cap, starved, waits-for,
articles-in-progress or unfinished-goals block yet — these need the kinds (T3/T4) to say which role and model an
item uses and S6's pool readings per role, so a candidate's pool is its job type and has no cap; the legacy focus
holds are released by the supervisor's hold release (S11 T1.6), not by a one-time pass; #125 waits for the seed
kind; interactive budgets at restored density are not measured (T30).

### 18.3 Housework and the checked decisions (T25, part of T26)

| item | built | proof |
|---|---|---|
| T25 `Housework` | automation-model `workflows.Housework` (name, cadence each tick or stamped in an `agent_autopilot` column, pure `due`, `run` returning `Done.Enqueued` or `Done.Written`), `Contributions.housework` with the `HouseworkTwice` refusal, `autopilot.Housekeeper` (stamp before run, busy waits unstamped, one failure never stops the next) run by `Supervisor.tick(lease, chores)` between upkeep and dispatch under the lease; server `Housekeeping` (backup and lint chores on one worker under `System(housekeeping)`, the outcome a worklog line), automation-config `AutopilotConfig` (backup-hours, lint-hours) | `HouseworkLawSuite` 4, `HouseworkContract` on both twins (5 + 5), `HousekeepingSuite` 7, `SupervisorContract` housework round, `WorkflowsSuite` |
| T26 checked decisions | goal-plan decided by code (proposes nothing or too deep: rejected), the sweep ordered by goal standing (priority plus pin boost), then age, then id (`CheckedDecisions.Goals`, automation-model `AutopilotGoals`); research's `AutopilotFacts` (a plan's free slugs and filter reach, a draft's compile checkpoints, self-check problems, cited sources) | `CheckedDecisionsContract` on both twins (12 + 12), including article-publish over a real run row |

The housekeeping role's default grants gain two narrow permissions, `data.backup` (running a backup) and `lint.fix`
(running the safe lint fixes), and nothing broader (owner, 2026-12-23, replacing the earlier `settings.write` and
`catalogue.write` grants). A backup (`POST /api/backup`, the `backup` tool and command, the backup job) requires
`data.backup` instead of `settings.write`; the safe fixes (`POST /api/lint/fix`, the `lint` tool's `fix: true`, the
lint chore) require `lint.fix` alone (owner, 2026-12-23; until §18.6 they also needed `library.write` and
`research.write`, which the housekeeping role was therefore granted), in place of `settings.write` and
`catalogue.write`. The owner role holds every permission, so no person loses a capability (`ServerPolicySuite`,
`HousekeepingSuite`, `SystemRolesConfigSuite`).

Open in S13, with reasons: the automatic decisions are not yet run by a server worker under `System(autopilot)` (they
need `AutoApprovalsConfig`, the modes and caps of `agents.approvals.auto`, which is not written yet); the digest tick,
the decision's manager event and worklog line, and the T28 surfaces are not built; the goal-plan gates on focus
(`max-unfinished-goals`, `max-open-sub-goals`) and an article's goal reached through goal links are not read;
`AutopilotFacts` has no suite of its own yet.

### 18.4 The library's manager kinds and the scheduler's spend blocks (T3, part of T7)

| item | built | proof |
|---|---|---|
| `enrich` | library-model `managers.EnrichKind` (item `source-enrich`, job type `enrich` as master's, pipeline `enrich-source`): an asked source resolves to its current citekey; an article or goal expands to the sources it cites or links that are not enriched (the others skipped with why); a source already enriched settles Done without a run unless a person asked; a source gone is cancelled. With the managers on, an ingest's auto-enrich adds an item to the enrich manager (created paused if missing) instead of starting a run (`server/ManagedEnrichment`); off, it starts the run as before | `LibraryKindsContract` on both twins (`InMemorySupervisorSuite`, `PostgresSupervisorSuite`) |
| `watch:<goal>` | library-model `managers.WatchKind` (items `acquisition-sweep` job `sweep`, `currency-check` job `currency`, runless `oa-ingest`; cron from `agents.managers.watch.cron`, maxRuns default from `watch.max-runs`): a firing re-adds the goal's sweeps (config `sweeps`) and leaves an open one to finish; a sweep starts with the legal auto-ingest allowance (`autoIngest`, `autoIngestPerDay` else `watch.auto-ingest-per-day`) and the backlog routing; a gone goal cancels; a settled sweep writes its `swept` event; the item's mark is its last outcome; `oa-ingest` items wait for the backlog (S13) and are never scheduler candidates | `LibraryKindsContract` on both twins |
| until-source hold | the supervisor releases a hold whose source now exists (`Supervisor.Sources`, server `HeldSources` over `SourceService.current`) | `SupervisorContract` source-hold case on both twins |
| spend blocks | automation-model `Snapshot.Standing`: a reached daily or monthly budget (spend plus open reservations, S6 `Admissions`), a manager's metered spend today over its `dailyUsd` (else `agents.managers.daily-usd`, 0 = none), and a role of the item kind with no usable model now hold model work only (`budget`, `starved`); a pool the standing assigns caps its runs (`Pass` already enforces pool caps × overcommit); server `SchedulerStanding` reads the budgets and the managers' spend | `SnapshotStandingLawSuite` 4, `ManagersConfigSuite` |

Open, with reasons: the server does not fill the standing's `starved` set. Reading it needs `RunSelection.usable`
(a `SharedCapability`) inside `SchedulerService.Snapshots`, which is pure; capture checking refuses the flow
(`Capability choice.selection cannot flow into capture set {}`). It needs either a capability-carrying `Snapshots` or a
pure model-standing reading from S6. The per-item plan pool reading (which plan pool a role chain draws on and the runs drawing on it)
is not assigned yet — the standing's `pools`/`poolCaps` are empty in the server, so a candidate's pool is its job type
with no cap, as before; it needs the picked model per role from S6's picker without reserving. Watcher sweeps start
a run even when the candidate search would find nothing new (master settled them without a run after an inline
search; next keeps the tick free of searches, #130) — a shape difference, not a capability loss. The shared daily
ingest cap across watchers and the backlog drain are S13's (T10).
### 18.4 The research manager kinds (T4, branch `m9-research-kinds`, 2026-12-23)

| item | built | proof |
|---|---|---|
| protocol (own commit 05c6c88879, shared with the library lane) | `target`/`expand` receive the item kind; `Dispatch.Start` carries the run's parameters and budget (the Supervisor writes them on the queued run); `RunOptions.Writer` (`RunOptionsParser.written`, the reader's inverse), `Chain.Spec.written`, `Manager.Config.Usd.budget`; `marks(item)` on every kind, carried on the wire `ManagerItem` and its Markdown line; a held item released Done on an approved approval runs the kind's `afterDone` | `RunOptionsParserSuite` (round-trip law), `SupervisorContract` (params, budget, afterDone on release) and `SteeringContract` (marks) on both twins |
| review kind | research-model `ReviewManagerKind` (`review`, library-wide; items `article-review`, `infer-filter`, `article-extend`; job types `review`, `filter`, `extend`, the scheduler's `type-weights`/`type-priorities` names): the person's target must be an article; an unfiltered article's review chains an `infer-filter` item and waits for it; review starts `review-article` with fix and the rounds, recording the open MAJORs and the critique pairs it starts from; infer-filter settles Done when the article records a filter already, else starts `infer-filter` and waits on its `article-filter` approval; extend starts `compile-article` with its review not chained, and an extension written chains a review item; the selection (refill and cron) over the manager's include-tags and include-goal: open MAJORs, never reviewed, stale (converged long ago or its filter gained sources, scanned at most every `stale-scan-minutes`), the extensions due (`extend-min-new`, `extend-cooldown-days`); marks: runs, last open MAJORs, at start, filter hits | `ResearchKindsContract` on both twins (`InMemory`/`PostgresResearchWorkflowSuite`) |
| review stop rules | research-model `ReviewManagerPolicy` (master's `evaluateReview`: converged, omission churn over the open pairs, escalated, reopen limit, max runs per article, no progress; one mark per run; the cooldown), the selection and staleness | `ReviewManagerPolicySuite` (6 laws) |
| seed kind | research-model `SeedManagerKind` (`seed:<goal>`; items `propose-articles`, `article-compile`, `plan-goal`; job types `propose`, `compile`, `goal-plan`): targets the manager's own goal only, a compile item comes only from a plan; the cron re-opens propose-articles; propose waits on its `article-plan` approval and, approved, adds one compile item per planned article with its spec (in `afterDone`, also on the release path); compile starts `compile-article` with the spec's title, kind, query, topics and tags (review not chained), is cancelled when the slug was taken meanwhile, is redone when the autopilot's checks rejected the draft, and once its article exists chains an `article-review` item into `review`; plan-goal starts `plan-goal` with no sub-goals at `max-goal-depth`; marks: the compile spec's title | `ResearchKindsContract` on both twins |
| stored shapes | research-infra `ReviewStates` (history, before, reopened, pairsBefore, filterHits; churn as master's boolean; writing keeps every other key) and `CompileSpecs` (master's spec with its kind; a plan's article written as master's spec) | `ResearchKindStatesSuite` (4), `StoredManagerShapesSuite` (filterHits claimed by the review kind, which writes it on master) |
| continuation | a master-shaped review state keeps its history and the next run appends one mark; a master-shaped compile spec (`{"spec": {why, kind, title, filter}, "history": [], "reopened": 0}`, explicit nulls) starts its compile | `ResearchKindsContract` continuation cases on both twins |
| facts | `ArticleFacets` (an article's tags, filter topics and linked goals) is the hint book's `HintEffect.Facets`; `ArticleObjectives` fills `compileOpen` from the goal's seed manager (`PlannedCompiles.open`) | `ArticleObjectivesSuite`, `ArticleObjectivesContract` |
| config and registration | research-config `ReviewManagerConfig` (`agents.managers.review`), `SeedManagerConfig` (`agents.managers.seed`, `agents.seed`, `agents.approvals.auto.max-goal-depth`), `ResearchManagersConfig`; `ResearchWorkflowsWiring.managerKinds`; `Composition.managerKinds` and `AgentRegistry`'s contributions list them | `ResearchManagersConfigSuite` (2), `AutomationRegistrySuite` |

Open, with reasons: research-verified `ReviewStop` (a Stainless proof of the stop rules) is not written; the rules are a
pure model function with law tests. Not carried from master's review kind: rewriting the article's existing review
task in place on a stop (a new task is raised through the Supervisor instead); the standing prioritise hints'
boost during the selection; `agents.review.rounds-cap`; the manager's `models` overrides on the runs it starts (the
library lane adds the shared helper); the autopilot's `judge` of plans and drafts (m9-autopilot, `AutopilotFacts`).

Uncached on this head: `ReviewManagerPolicySuite` 6, `ArticleObjectivesSuite` 2, `ResearchKindStatesSuite` 4,
`PlannedCompilesSuite` 3, `ResearchManagersConfigSuite` 2, `StoredManagerShapesSuite` 8; server main compiles with the
registration. Server suites not run locally (server/Test exceeds the machine's 4 GB sbt heap, as does
`architecture/testOnly`, which compiles it): `ResearchKindsContract` on both twins and the touched server suites
(`ArticleObjectivesContract`, `AutomationRegistrySuite`) are verified by the pre-push queue.
### 18.4 The decision worker, the digest, the gates and the surfaces (rest of T26, T28; branch `m9-autopilot`, 2026-12-23)

| item | built | proof |
|---|---|---|
| `AutoApprovalsConfig` | automation-config: the modes of `agents.approvals.article-plan`, `goal-plan` and `article-publish` (`auto` or `checked` decide by code, anything else is a person's), the `auto.*` caps, the backlog shares as per mille (0.34 → 340), the ceilings, `publish-min-sources`, `max-goal-depth`, the new `auto.per-tick` (master's constant 50, a proposed §6 row), `seed.min-sources`, `autopilot.max-unfinished-goals`, `max-open-sub-goals` and `digest-hour` | `AutoApprovalsConfigSuite` 3, `SettingsContractSuite` 9 |
| decision worker | server `AutoApprovals`: a stamp-free Housework entry (each tick, not while draining) that lends `research.write` to `System(autopilot)` and runs `CheckedDecisions` over research's `AutopilotFacts`, automation's `AutopilotGoals`, the transactional approval effects and the clock; per decision one worklog line (`autopilot: <kind> #<id> (<subject>) approved/rejected by the autopilot's checks: …`) and one `approval` event on the manager whose run opened it; an approval left for a person is noted on its manager once (no repeat of the same latest note). automation-model `ApprovalOwners`: an approval's owner is its run's manager, whose `autoApprove` wins over the kind's mode both ways. Wired in `server/AutopilotWiring`, one block in `Composition` | `AutopilotWorkContract` on both twins (5 + 5), `CheckedDecisionsContract` on both twins (15 + 15) |
| digest tick | server `ApprovalDigestTick`: stamped in `Cadence.Digest`, due once a UTC day after `digest-hour` (−1 never; independent of the switch and the drain, as master), the line from `Approval.line` over the approvals' digest | `AutopilotGatesLawSuite` (2 digest laws), `ApprovalDigestTickSuite` 2 |
| goal-plan gates | goal plans are left out of the sweep (no decision, no note) while more goals with an approved plan than `max-unfinished-goals` are unfinished; a plan whose sub-goals would pass `max-open-sub-goals` (every unfinished descendant counted once) is left for a person; an approval about an article reaches its goal through the goal's `article` links for the sweep's order | `AutopilotGatesLawSuite` (4 laws), `CheckedDecisionsContract` (3 new cases) |
| `AutopilotFacts` suite | `AutopilotFactsContract` mixed into both research-workflow twins: a proposed plan read from a real propose-articles run (slug free, filter reach), an unreadable proposal refused, a draft read from a real compile-article run's checkpoints and its slug taken once written | 3 + 3 |
| T28 | automation-wire `api.automation.autopilot` (`AutopilotOperations`, `AutopilotInfo`), automation-surface `AutopilotControllers`, `AutopilotHandlers`, `AutopilotAnswers`: `autopilot` (GET /api/agents/autopilot: mode, who and when, the drain, the managers it paused, its cadences, each checked kind's mode, today's cap and decisions, whether goal plans wait, the digest hour) and `autopilot_mode` (POST /api/agents/autopilot/mode: working, finish, pause; pause pauses exactly the active seed and watch managers and records them, working resumes exactly those a person has not moved since); REST, MCP and CLI (`agent autopilot`, `agent autopilot mode`). server `DrainSettling` records `drained_at` once nothing is queued or running | `AutopilotControllersSuite` 3; snapshots and reference pages regenerated |

Open in S13 when this lane ended (closed by §18.5 except where it says otherwise): ensure, advance, the next article
and extend (T27) needed the seed and watch kinds from the kind lanes; the status's per-goal stage, pace and ETA follow
them. `agent digest`/`decide-all` were already on the
stack (S8). A digest line built from real open approvals is not covered by a server test (the test composition opens
no approval without a run); `Approval.line` is exercised there only with none open. `McpContractSuite` (after its two
new entries) and `architecture/testOnly *` were not run locally: both compile `server/Test`, which exceeds the
machine's 4 GB cap; the pre-push queue runs them.

### 18.5 The merge of the three lanes, the carry-overs, the starved block and the rebase (branch `m9-stack`, 2026-12-23)

The library kinds (`m9-stack`), the research kinds (`m9-research-kinds`) and the autopilot (`m9-autopilot`) are one
stack: `Composition.managerKinds` is the library kinds followed by `researchManagerKinds`, one list the
`AgentRegistry`, the hint book, the scheduler and the supervisor read; each lane keeps its own constructor parameter
(`watchSettings`, `researchManagers`, `autoApprovalSettings`) and Serving line; both research-workflow twins mix in
`ResearchKindsContract` and `AutopilotFactsContract`. The stack was then moved onto `next` (d0eaa323a7), reusing
`m9-base2`'s resolutions of the base part (82cfa84b97, the upload's metadata carried through `Ingest.Resume`).

| item | built | proof |
|---|---|---|
| model overrides | every run the review and seed kinds start (review, infer-filter, extend, compile, propose, plan-goal) carries the manager's per-role models, `Supervisor.modelled` over the library lane's `Supervisor.overrides`, as master's `ManagerSupervisor.start` | `OverridesLawSuite` (modelled keeps every other option, idempotent) |
| `agents.review.rounds-cap` | a review manager's rounds are clamped to 1..rounds-cap (master: `min(rounds, roundsCap)` at dispatch); `ReviewManagerConfig` reads the cap from `agents.review` | `ReviewManagerPolicySuite` (the clamp), `ResearchManagersConfigSuite` (the key read, its absence refused) |
| prioritise boost | the review kind's selected items take the greatest priority of the manager's standing prioritise hints that match them by target or by the article's facets (master's `ReviewManagerKind.boosted`); `ManagerKindDefinition.Site.standing` lists the manager's live hints | `HintEffectLawSuite` (2: greatest of own and hinted, order-free, facet match) |
| judge of plans and drafts | already the checked decisions (`ArticlePlanCheck`, `ArticlePublishCheck`, `GoalPlanCheck`) of §18.3–18.4; nothing further | — |
| `max-unfinished-goals` in the seed kind | a plan-goal item waits (no run) while more goals with an approved plan are unfinished than `agents.autopilot.max-unfinished-goals` (master's scheduler held plan-goal items on `goalPlansWait`) | `AutopilotGatesLawSuite` (the rule), `ResearchManagersConfigSuite` (the key) |
| digest: items held for a person | the digest's worklog line counts the manager items held for a person — held not by the focus, or active with their run waiting, of managers not stopped (master's `ManagerRepo.forPerson`): `Manager.Item.waiting`, server `ApprovalDigestTick.ManagerHolds` | `PersonHoldLawSuite` 2, `ApprovalDigestLineSuite` 2, `ApprovalDigestTickSuite` (+1) |
| T27 ensure, advance, next article, extend | automation-model `AutopilotUpkeep`, a Housework entry stamped in `Cadence.Ensure`, due every `ensure-minutes` while the autopilot works (never off or draining): `AutopilotPolicy.ensure` applied through the `ManagerService` (a seeding manager per unfinished goal with its plan-goal item when it has no approved plan, a legal auto-ingest watcher, staggered crons, review and enrich resumed, only the managers the autopilot paused resumed, the review manager's `extend-min-new`); goal statuses advanced from the objectives' facts through `GoalRecordService`, never back; a goal's next propose-articles item once its articles are compiled and reviewed and `next-article-hours` have passed since the last proposal settled. Extend runs in the review kind's selection over the `extend-min-new` the ensure sets. `AutopilotConfig.upkeep` reads the keys | `AutopilotUpkeepSuite` 5 (ensure once and idempotent, advance and never back, next proposal once, only the autopilot's pauses resumed, the cadence), `AutopilotConfigSuite` 2 |
| starved block and plan pools | `SchedulerService.Snapshots` stays pure. automation-model `scheduler.ModelStanding`, a pure reading per (role, the manager's override chain): usable on a plan pool, usable metered, or starved; `ModelStanding.applied` folds it into the standing (a work with a starved role is starved, a work whose roles all pick plan-billed models draws on that pool, its active items fill the pool, the pool's cap is its `max-calls-in-flight`). The reading is taken outside the snapshot where the capability is: `RunSelection.viewed` (a pick without reserving), server `ModelStandingCell` refreshed by the managers' tick before each pass; `SchedulerConfig.poolCaps` reads `agents.quota.*.max-calls-in-flight` | `SnapshotStandingLawSuite` (+3), `SchedulerConfigSuite` (+1), `ModelStandingCellSuite` 2 |
| §6 rows | the S9 retry constants (`agents.step.previous-answer-chars`, `agents.step.retry-points`) and `agents.approvals.auto.per-tick` accepted by default (owner, 2026-12-23: "accept all; veto later") | `rewrite/migration.md` §6 |

Not carried, with reasons: a manager's `rounds` outside 2..rounds-cap is clamped at dispatch, not refused when the
manager is configured as master did (a shape difference, the run gets the same rounds); the autopilot's per-goal
stage, pace and ETA in the status are not built; the ensure is proved on the in-memory twins (the Postgres twins of
`ManagerService`, `GoalService` and `AutopilotService` are held to them by their own contracts), not by an end-to-end
server contract.

Uncached on the rebased head: module suites of automation, library and research (config, infra, model, surface, wire)
and util-settings-config, 302 suites and 1832 tests; server main compiles. Server suites (`ApprovalDigestTickSuite`,
`ResearchKindsContract`, `LibraryKindsContract`, `ModelStandingCellSuite`, the research-workflow twins, McpContract,
the snapshots) and `architecture/testOnly *` compile `server/Test`, over the machine's 4 GB cap: the pre-push queue
runs them; the reference pages are regenerated there if a snapshot moved.

### 18.6 Fixes from the stack review (branch `m9-fix`, 2026-12-23)

The review of the stack at 86f680f2b2 (`.claude/notes/review-m9-stack.md`) found two high, seven medium and four low
findings. Each fix and what proves it:

| finding | fixed | proof |
|---|---|---|
| H1 manager runs bypassed `Engine.start` | `Engine.start` is now `admit` (registered pipeline, `validate`, `specification`, the program version) then `started(lease, admitted)(follow)`, which inserts, admits (`queued`) and runs `follow` in one lease-fenced transaction; `Engine.Admitted` can be made only by `admit`, so there is one start path. The supervisor holds the `Engine` and starts every item through it, its item move, hint use and `Started` event as the `follow`; a refused admission backs the item off under the retry policy (`Evaluated`, or `Stopped` at max-failures) and the round goes on. A manager run gets the per-run budgets of `agents.budgets` (`Supervisor.Caps`), the kind's `budget-usd` winning for USD | `SupervisorStartSuite` (version, target kind, token and USD budgets; a refusal backs off and the rest start; a failing `follow` rolls back the run and releases its admission); `SupervisorContract` and `ManagerContinuationSuite` build the supervisor over a real `Engine` |
| H2 the worker went idle while holding the lease | `Lease.Keeper.Owned.holding`: a keeper whose owned work reports `Idle` under a renewed lease re-adopts it (stop, reconcile, resume; `Change.Recovered`); a keeper whose work cannot be stopped releases the lease instead of renewing it. The worker no longer stops on a failed watch or resume check: it reports and tries again on the next tick. `resumeDue`/`reconcile` read through `Engine.resumed`/`reconciled`, which refuse an unreadable row with its problem (`RunJobs.Refused.Unreadable` with the column) and handle the rest | `LeaseKeeperSuite` (+2), `DurableWorkerSuite` (a failed resume check keeps the lease and still executes the queue), `EngineResumeSuite` (an unreadable row refused, the readable due run re-queued; reconciliation reports it and pauses the rest) |
| M1 a second pause forgot the paused managers; the switch was not atomic | `Record.switched(Pause)` keeps the managers already recorded (union, in order); `Finish` and `Working` forget them once resumed. `AutopilotControllers.chosen` moves the managers and writes the switch in one `SharedTransactor.atomically`, each move under a savepoint so a manager moved elsewhere does not roll the rest back | `AutopilotSwitchLawSuite` (3), `AutopilotControllersSuite` (+1, both modes) |
| M2 the drain could be declared while due runs waited, and `resumeDue` re-queued during a drain | `Engine.Drain` (`AutopilotDrain` over the autopilot record): while a drain is recorded, drained included, `resumed` re-queues nothing, so no paused-automatic or waiting run can be admitted until the drain is lifted; `DrainSettling` records `drained_at` once nothing is queued or running. On lift the next tick resumes them | `EngineResumeSuite` (frozen while draining, resumed once lifted), `AutopilotSwitchLawSuite` (the standing from draining through drained to lifted) |
| M3 housekeeping held `library.write` and `research.write` | the safe lint fix needs `lint.fix` alone: `Checks.fix`, `LintService.fix`, `LintControllers` and `CheckHandlers` take or lend only `Granted.LintFix`; the owner writes a fix makes accept `Granted.LibraryRepair`/`ResearchRepair` (`library.write` or `lint.fix`; `research.write` or `lint.fix`): `SourceService.resolve` and `reindexed(citekey)`, `CheckService`, `AuditService`, `AuditControllers.fix`, `ArticleService.rewritten`. The housekeeping role's default is `instance.read`, `data.backup`, `lint.fix` | `SystemRolesConfigSuite`, `ServerPolicySuite` (exactly those three), `HousekeepingSuite` (the chore runs on `lint.fix` alone), `LintServiceSuite`, `LintControllersSuite`, the check and audit twins |
| M4 supervisor writes outside the fence | the cron schedule and fire (kind's items, `scheduled`, the `Fired` event), each release, the refill, the evaluation with its kind's writes, a settled dispatch, the event pruning and `Supervisor.ensured` each run in `leases.fenced`, so a step commits whole or not at all and nothing is written after the lease is lost | `SupervisorStartSuite` (lease lost: no fire, no schedule move, no event; a fire that fails part way leaves the schedule and fires again; a due cron fires once) |
| M5 a restore dropped the reservations in flight | `Admissions.invalidated`/`replaced` keep the open reservations and their held amounts; a call settling while the ledger recovers keeps its spend through the replacement | `ReservingClientSuite` (+2), `AdmissionsLawSuite` (the replacement law now keeps the stale handle's reservation), `RunRestoreSuite` |
| M6 a failed call charged its whole bound | the rule is that spending never exceeds the allowance: unknown use still settles the bound; a failure carrying `ModelClient.Charged(usage)` settles that usage. Stated in migration §6 (M9 S6 row) and the budget guide (`how-to/ai-providers.md` §4) | `ReservingClientSuite` (+1) |
| M7 every tick decoded the whole run history | `RunJobs.due` (waiting, or paused with `resume_at` passed, by pipeline), `every(status)` and `counted(statuses)`, status predicates the existing `jobs_kind_status_page` index serves (no schema change); `RunService.due`/`counted`/`reconciled`; `resumeDue`, reconciliation and `DrainSettling` use them | `RunJobQueriesContract` on both twins (55473 `histmersion_test`), `EngineResumeSuite` (2) |
| L1 auto-approval bookkeeping short-circuited | every decision's worklog line and event is attempted; the failures are returned together. The line and event still commit apart from the decision | — (server code; no in-module test) |
| L2 the housekeeping worklog failure was ignored | `Housekeeping.Failures` reports a line that was not written (logged by the composition) | `HousekeepingSuite` builds the jobs with it |
| L3 manager order differed between the twins | `Manager.Id.collated` orders by code point, as `COLLATE "C"` orders UTF-8 bytes; the in-memory list uses it | `ManagerIdOrderLawSuite` (1000 cases with supplementary and private-use characters; the list) |
| L4 publishing did not re-check the token's authority | `RunTokens.publishing` refuses a token whose authority no longer admits it before any work | `RunTokensSuite` (+1) |

Not done, with reasons: L1's "same transaction as the decision" needs `CheckedDecisions.sweep` to take the bookkeeping
as part of each decision's settle (its transaction is the approval service's); only the short-circuit is fixed. No
provider adapter yet reports usage on a failed call (`ModelClient.Charged`), so failures still settle their bound in
practice. `RunService.listed` stays strict: the operator's listing fails on an unreadable row rather than hiding it;
the worker, reconciliation and the drain no longer read it. Server suites (`SupervisorContract`,
`ManagerContinuationSuite`, `AutopilotControllersSuite`, `HousekeepingSuite`, `ServerPolicySuite`, `RunRestoreSuite`)
were edited for the new constructors and rules but not compiled here (`server/Test` is over the 4 GB cap); the
pre-push queue runs them.

### 18.7 Fixes from the second stack review (branch `m9-fix2`, 2026-12-23)

The second review (`.claude/notes/review-m9-stack-2.md`, at 6aa025515b) found three high, four medium and five low
findings; the live-data audit (`rewrite/m12/live-data-audit.md`, N1) one more. Each fix and what proves it:

| finding | fixed | proof |
|---|---|---|
| H1 every manager run acted as `System(managers)` | `ManagerKindDefinition.actsAs`: enrich and watch → `library-housework`, review and seed → `research-kinds`; the supervisor starts each run as its kind's role. The roles list what the workflows lend: `library-housework` = `library.read`, `library.write`, `research.write` (the approvals enrich and currency open), `catalogue.read` (enrich's places); `research-kinds` = `research.read`, `research.write`, `library.read`, `library.write` (plan-goal applying its approved plan to the acquisition list). Agent tools need `library.read` (+ `research.read` for research's tools), held by both. `managers` keeps only the supervisor's own writes | `SupervisorStartSuite` (the run's starter is the kind's role), `ServerPolicySuite` (the shipped roles exactly), `CurrencyWorkflowContract` (+2: a watch run as `library-housework` under `ShippedPolicy`, the bundled `reference.conf`, writes its owner rows; the same run as `managers` is refused at its first write). Every workflow contract's permissive policy can be replaced by `ShippedPolicy.authorizer`; done for currency only |
| H2 runs master left paused or waiting had no starter | `RunStarters` (automation surface, replacing the server's): a row with no stored starter acts as `Principal.Local` when it names no manager, and as the role of the manager kind whose items start its workflow when it does (refused when no kind or kinds of two roles start it); `RunPrograms.run` hands the resolved starter to the program and its models, so every lend in the workflow sees it. Recorded in `migration.md` §6 | `RunStartersSuite` 4, `MasterRunRowSuite` 2 (master's raw `jobs` rows, `detail` NULL and creator `{"kind":"unknown"}`, read back with no starter, their manager and pipeline version, and are due) on `histmersion_test`, `RunWholeSuite` (edited) |
| H3 a watcher with auto-ingest failed every sweep; the cap was per run | the backlog is not turned on while nothing parks it: `WatchKind` no longer sets `oaBacklog`, and a sweep routes to the backlog only when its owner has one (`AcquisitionSweep.Owner.parking`). A manager's ingest writes one `ingested` manager event (`AcquisitionSweep.Ingests`, server `ManagerIngests`) instead of failing on the absent backlog. `autoIngest` is the day's allowance: the cap less the manager's `ingested` events since the UTC day began, within the autopilot's shared `ingest-per-day` while it is on (`WatchKind.ingesting` over `IngestBacklog.sweepAllowance`; server `LibraryKindPorts.today`/`sharedLeft`). Recorded in `migration.md` §6 | `WatchAllowanceSuite` 4 (the day's remainder, own cap and shared cap, no backlog, the law that a day's sweeps never exceed the cap), `LibraryKindsContract` (edited: the sweep starts with the day's remainder, no backlog) |
| M4 prepared ingest outside the run transaction | the job itself is created only by `publish`, inside the fold's savepoint, so a failed publish leaves no job; `prepare` stores only the content-addressed original, which the same pick's re-preparation on resume reuses (same SHA-256, same key). With H3 the publish no longer fails on the missing backlog. No original is removed on failure: another ingest of the same bytes may hold it | — (reasoned; no test added) |
| M1 the token lock was held across database work | `RunTokens.publishing` resolves the token without a lock, runs the work, then checks the token is still held and live; a token revoked meanwhile answers `Unauthenticated`, which rolls the caller's transaction back | `RunTokensSuite` (+2: another run's token is revoked from a forked task during the work, which would block under the old lock; a token revoked during its own publication refuses the answer) |
| M2 live settings steered a resumed review | the first `ledger` checkpoint keeps the loop's shape (`ReviewArticle.Loop`: rounds, final panel, min ratio; codec `started`, `StartedRow`), and the run reads rounds, the final panel and the regression ratio from it; master's ledger checkpoint has no shape, and then the live settings decide as before | `ReviewCheckpointsSuite` (+1: master's ledger reads with no shape, a shaped one round-trips, the ledger codec still reads it) |
| M3 the gateway lent the definition's tools; `during` was a no-op | a run token carries the step's offered tools (`RunToken.Tools.Offered`, from `RunModels`' narrowed list); the gateway lends only those. The no-op `during` check and `RunToken.Refused.OtherStep` are gone: a token is issued per step and revoked when the step ends. The review panel's steps narrow their tools by the canonical agent file, as enrich does (`ReviewPanelist.Asking.allowed`) | `AgentGatewaySuite` (+1: a narrowed token lists and answers only its tools, the rest `NotOffered`) |
| L3 duplicate sub-goal check compared the raw slug | compares the normalised slug | `PlanGoalSuite` (+1) |
| L4 a run's `parent` was unchecked | `RunControllers.start` reads the parent run first; an unknown one is refused | — (server suites) |
| N1 85 `article-plan` approvals with string `dropped` entries | `V118__automation_plan_dropped_issues.sql` (automation infra; V117 is library's index migration): each string becomes `{"group":"Content","case":"Text","text":s,"data":null}`, the words next's propose-articles codec gives a master string; objects and other kinds untouched, order kept, idempotent | `PlanDroppedMigrationSuite` (util-database-infra, `histmersion_test`: master's row shape before, next's after, a goal plan untouched, a second application changes nothing), `PlanDroppedShapeSuite` 2 (the strict reader refuses the string and reads the rewritten entry), `MigrationStampSuite` (the last data change is 118) |

Not done, with reasons: L1 (focus writes unlocked and unattributed) and L2 (stderr as heartbeat) are unchanged; L5
stays: discovery's `Sweeping.prepared` stores candidates and needs `library.write`. The ingest backlog itself (parking,
the drain of `oa-ingest` items carried from master, the shared cap on drains) is still S13. `DataCheck.Owned` does
not exist on next (only the master-app branch `data-safety` has it); registering `approvals` there belongs to M12
S1's data-check adapter. The H1 contract runs one kind's workflow (currency) under the shipped policy; the enrich,
review and seed workflows' contracts still use the permissive test policy.

Server suites edited and not compiled here (`server/Test` is over the 4 GB cap): `ServerPolicySuite`,
`RunWholeSuite`, `CurrencyWorkflowContract`, `LibraryKindsContract`, `SupervisorContract`, `HintBookContract`,
`SteeringContract`, `AcquisitionWorkflowReplay`, `DurableWorkerContract`, `QuotaPublicationContract`,
`RunWatchdogFixture`, and the new `ShippedPolicy`.

### 18.8 M9 leftovers (branch `m9-leftovers`, 2026-12-25)

| item | done | proof |
|---|---|---|
| S13 ingest backlog | parking past the day's allowance (`WatchBacklog`, state `oa` in master's shape via `OaWorkDocument`), the sweep's allowance leaving the backlog its share (`WatchKind.ingesting` over `IngestBacklog.sweepAllowance`, `oaBacklog` on when wired), the drain within each watcher's day and the shared allowance (`IngestBacklog.drain`, `drain-per-tick` now read), legal chain only (`BacklogLegal`, `Fetching.Path.LegalOnly`), run off the tick as `library-housework` (`BacklogDrains`). Differences in `migration.md` | `WatchBacklogSuite` 4, `OaWorkDocumentSuite` 3, `WatchAllowanceSuite` (+1) |
| shipped-policy workflow contracts | enrich (library-housework), plan-goal, review, propose (research-kinds) run under `ShippedPolicy.authorizer` past their first write; no role widened | `CurrencyWorkflowContract` (+2 cases), `ReviewWorkflowContract` (+1), `ProposeWorkflowContract` (+1); not compiled here |
| L16 candidate-watch errors | — (reader was right) | `PostgresCandidateServiceSuite` (+1, `histmersion_test`) |
| L10 pending items with a finished run | live census 2026-12-25: all have `evaluated_run = run_id`; they are queued work, never settled from the old run | `SupervisorStartSuite` (+1) |
| L20 seven pipelines | production registers all when their settings read | `PipelineRegistrationSuite` (new); not compiled here |
| per-goal stage, pace, ETA | `ManagerService.pace` (one grouped query, both twins), `AutopilotProgress`, `AutopilotInfo.goals` | `AutopilotProgressSuite` 2, `ManagerServiceContract` (+1, not compiled here) |
| L1 focus writes | row claimed and locked, unknown goal refused, one attributed worklog line per change | `InMemoryFocusSuite` (automation model) 4, `FocusServiceContract` (+2, not compiled here; its concurrent writes run on `util.runtime` forks, as E-THREAD requires on next) |
| L2 stderr heartbeat | only stdout beats | `StreamedSuite` (14) |
| backlog repair-acquire | `repair_acquire` on REST, MCP and the CLI (`BacklogOperations`, `BacklogRoutes`, `BacklogControllers` over `BacklogRepair`): a watcher's sweep item found by its creating run, master's decision (`IngestBacklog.Repair.action`), dry run changes nothing, idempotent. A held or failed backlog entry is listed, released, reopened or skipped through the managers' item operations, as on master | `BacklogRepairRulesSuite` 6, `WatchBacklogSuite` (+2 repair cases) |
| drain attempts | a work the drain sends to the acquisition list records one `watcher-backlog` attempt (no copy with the chain's answers, or failed once the retries are spent) | `WatchBacklogSuite` (no-copy case extended, +1 gave-up case) |
| drain of a held work | a work the library already holds is settled, goal-linked and never fetched | `WatchBacklogSuite` (+1, a source seeded in the in-memory library) |
| snapshots | `AutopilotStatus.goals` and `repair_acquire` written into `docs/user-guide/reference/openapi.json`, `rest-api.md`, `mcp-tools.md`, `cli.md`, and `McpSuite`/`McpContractSuite` by hand in the generator's format; not re-recorded (server tests not compiled here) | `ReferencePagesSuite`, `McpSuite`, `McpContractSuite` to run |

## 19. Audit of every slice against `next` (branch `m9-audit`, 2026-12-26)

Read on `next` at `f37925be4d`, after the M9 stack landed (its last commits through `V118` and the second review's
fixes). Each slice's plan row (plan §2) and its evidence above were compared with the code and tests on `next`. The
measure is the owner's of 2026-12-22: parity is functional (every capability, no data loss, research in flight
continues); frozen answers are scaffolding, so §2's per-block `notYet` rows are not credited one by one and stay as
history. Server suites are run by the pre-push queue (`server/Test` does not compile within the machine's 4 GB).

| slice | verdict | proof on `next` | remaining (size) | deferred by the owner |
|---|---|---|---|---|
| S0 | closed by decision | — | — | the capture (owner 2026-12-22; #626) |
| S1 | met | §8–8.1 | restored M7 S8 note-import rerun (S15) | — |
| S2 | met but two reads | §9–9.5; `GoalServiceContract`, `QueueServiceContract`, `AgentStateServiceContract` | the run list and activity context (`GET /api/jobs`; M) and the counters' agents facts (S); latency (S15) | #124 (2026-12-23) |
| S3–S6 | met | §10–13.4; landed | `ModelClient.Charged` from a provider adapter (S) | #116 (2026-12-23) |
| S7 | met | §14–14.43, §18.6 H1/H2, §18.7 H2 (`RunStartersSuite`, `MasterRunRowSuite`) | restored-density measurement (S15) | — |
| S8 | met | §15–15.2, §18.4 (`AutoApprovals`, `CheckedDecisionsContract`) | L1: worklog and event in the decision's transaction (S) | #148, #72 (2026-12-23) |
| S9 | met but one resume | §16.55 | a plan-goal run waiting on a master-opened goal-plan approval resumes, picks the decision up, applies, no model call (S–M, server suite) | — |
| S10 | met but one resume | §17.2–17.8 | a compile-article run waiting on a master-opened article-publish approval resumes and writes (S–M, server suite); spot-check tool read, dropped-spot-check lines, warning repeated on resume (S) | — |
| S11 | met | §18.1–18.7, `ManagerContinuationSuite`, `CronLawSuite`, `StoredManagerShapesSuite`; V119 (§19.1); both twins refuse a manager for an unknown goal (`ManagerService.Goals` over `GoalService.known`, `Refused.MissingGoal`; `ManagerServiceContract`, `GoalServiceContract`, 2026-12-27) | — | #11, #127 (2026-12-23) |
| S12 | met | §18.2, §18.5, `NonBlockingTick`, `StallsLawSuite`, `GoalFocusLawSuite`; the snapshot reads only unsettled items and the store's `SettledItems` summary, the same snapshot as every item gives (`SettledSnapshotLawSuite`, `ManagerServiceContract` on both twins, 2026-12-27) | ≤100 ms at restored density (S15) | #121, #125, #128, #129 (2026-12-23) |
| S13 | met | §18.3–18.8, §19.2, `AutopilotUpkeepSuite`, `AutopilotWorkContract`, `ApprovalDigestTickSuite`, `Rechecking` under drain; the ingest backlog (park, drain, repair-acquire, drained works' attempts) and per-goal pace/ETA landed with `m9-leftovers` (§18.8); seeding sourceless goals before their plan (`GoalSeedingContract` on both twins, 2026-12-27) | restored-density measurement (S15) | #131 (2026-12-23) |
| S14 | met as a spike | §15, [report](s14-tacit-report.md) | — | adoption (D18, after cut-over) |
| S15 | notYet | — | the cut-over rehearsal on a restored copy under a drain (M12, L) | — |

Owner decisions applied: the five system roles (s11-s13-plan §9.1, migration §6), the cut-over under a drain (§9.2),
the CHECK migration with the cut-over (§9.3, now V119), the Q6 issues but #130 after cut-over (§9.4, migration §6's
Q6 row), #124's history table after cut-over, plan models exempt from the token caps and
`call-overhead-tokens` 1024 (migration §6, 2026-12-20).

### 19.1 The managers' vocabularies are constrained (V119)

| item | built | proof |
|---|---|---|
| CHECK migration (owner, 2026-12-22) | automation infra `V119__automation_manager_vocabularies.sql`: a guard that raises, naming every unknown `table.column 'word'`, when `agent_managers.state`, `manager_items.status`, `manager_items.origin` or `manager_events.kind` holds a word next's vocabularies do not write; then the four CHECKs, each dropped first so the migration applies again. Flyway rolls back on the refusal and the server exits 3. The live census (2026-12-23, `rewrite/m12/live-data-audit.md`) found only known words. migration §6 records the row | automation-infra `ManagerVocabularyMigrationSuite` 3 (the CHECK and guard lists equal `Manager.State`, `Item.Status`, `Item.Origin`, `Event.Kind`); util-database-infra `ManagerVocabularyMigrationSuite` 2 on `histmersion_test` (every word accepted, one outside each refused; the refusal over stored unknown words names them and adds nothing; re-applied); `MigrationStampSuite` (the bundle stamp is now 119); util-database-infra `testOnly *` 27 suites pass |

`PlanDroppedMigrationSuite` and `ManagerVocabularyMigrationSuite` re-apply V118 and V119 by running each migration's
own SQL on their scratch database (Flyway will not re-run a version below source_places' V120); `DataMergeLawSuite`
expects 117–120 (server suite, queue).
`PlanDroppedMigrationSuite` re-applies V118 by removing both later history rows; `DataMergeLawSuite` expects
117–119 (server suite, queue).

### 19.2 Seeding sourceless goals before their plan (branch `m9-seed`, 2026-12-27)

Master's `SeedService` (#3762 proposal 5) ran inside the watch kind's housework on every managers' tick, before the
ingest backlog's drain: with the autopilot on and not draining, up to `seed-goals-per-tick` goals with no linked
source and an active watcher, in the scheduler's goal order and each at most once per `seed-every-hours`, ran the
deterministic candidate sweep (the goal's queries, else its title; no model) and put up to `seed-ingest-per-goal`
new legal open-access candidates into the watcher's ingest backlog, marking them queued, with a `swept` event on the
watcher and one worklog line.

| item | built | proof |
|---|---|---|
| the pure rules | library model `Seeding`: the settings (`Count` refuses a negative, `Hours` anything under one), which goals are sourceless (unfinished — not `reviewed` or `done` —, no `source` link, an active `watch` manager of their own, the first by `Manager.Id.collated` of two), their order (the focus row's standing — a pin's boost over the priority —, then the oldest, then the slug), which are due (`AutopilotPolicy.due` over the last sweep, at most goals-per-tick, 0 = off) | library-model `SeedingSuite` 7 |
| the config boundary | library config `SeedingConfig` reads `agents.scheduler.seed-goals-per-tick`, `seed-every-hours`, `seed-ingest-per-goal` (keys already in `reference.conf`); a value its newtype refuses fails the server's settings graph (`Composition.seedSettings`, `Setting.Problem.Malformed`) instead of master's clamping | library-config `SeedingConfigSuite` 3; `SeedingPassesSuite` (the shipped block reads 2/24/5, a negative user value is refused) |
| the pass | library surface `GoalSeeding` over `GoalService`, `FocusService`, `ManagerService`, `CandidateService`, `Sweeping`, `WatchBacklog`, `QueueService`: the last sweep is the latest `last_run` of the goal's candidate watches (persisted, so a restart keeps it) or a pass's own try this run (a goal whose sweep failed waits too, as master's map did); the sweep in `Apply` mode, the goal's new open-access candidates paged until enough, parked with `WatchBacklog.parked` (a work its watcher already holds counts as known), marked `queued`, a `swept` event on the watcher, one worklog line for the pass; a goal not swept is answered `Unswept` and logged, the others go on | server `GoalSeedingContract` 5 cases on both twins (`InMemoryGoalSeedingSuite`, `PostgresGoalSeedingSuite` on `histmersion_test`): legal OA finds parked and marked, closed ones stay new; within every-hours nothing, after them the rest; sourced, finished, unwatched and paused-watcher goals never; goals-per-tick and the pin first, 0 = off; a held work not queued twice |
| when it runs | server `SeedingPasses`, a `Housework` listed before the backlog's drain: due each tick with the autopilot on and `Working` (not draining or drained), run off the tick on a worker of its own like the drain, one pass at a time, under `library-housework` with `library.write` and the creator `library/seed-before-plan` | `SeedingPassesSuite` 4 |

Migration §6 records the two differences (the pass runs beside the drain instead of before it in the same tick;
invalid values are refused rather than clamped).
