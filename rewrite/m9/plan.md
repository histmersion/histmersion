# M9 plan: Automation (written 2026-12-16)

The M9 row of [the roadmap](../roadmap.md): agents, runs, steps and leases; the toolbox and agent MCP;
model chains, budgets, allowances and plan quotas; HTTP AI providers and command-line runtime plugins;
workflows, definitions and their generator; approvals; goals, objectives, focus and worklists; managers,
holds, retries, cron and the supervisor; the non-blocking scheduler, autopilot, drain and activity.
Tool grants are capabilities, the automation decisions are proved, and TACIT gets the D18 sidecar spike.
Acceptance is `oracle/automation/**`, `contract/toolbox.json`, generated plugin trees, scripted-run write
equivalence, role/tool equality and the tool-grant canaries. Dependencies are M5 and M8, with the M4/M6/M7
owner services used by workflows. Each slice is one PR into `next` or a short stack, carrying its inventory
rows, named oracle sections, contracts on both twins and any owner-decided migration §6 difference.
[acceptance.md](acceptance.md) starts the ledger; this plan establishes no automation equivalence.

## 1. Sources, ownership and boundaries

Audit base: `next-base`, `8c4f81d0d57d80ee03bf18023927af1fb8a79073`. Master was read through
`git show origin/master:<path>` at `411ba5c21f77bb722d9e4423279904fb4d9ef256`. Its automation answers
are inventoried, with hashes and all 191 transcript test sections, in acceptance §2. No master scenario
was run for this plan. No automation answer files, toolbox contract or automation capture harness are
present at the audit base. Existing answer files on master are evidence to capture and replay in S0,
not evidence of a fresh #67 capture, which the owner's functional bar (#626) no longer requires.

Master roots below: **V** = `modules/values/src/main/scala/com/histmersion`, **C** =
`modules/core/src/main/scala/com/histmersion`, **D** = `modules/db/src/main/scala/com/histmersion`,
**S** = `modules/server/src/main/scala/com/histmersion`, **A** =
`modules/api/src/main/scala/com/histmersion`, **K** = `modules/config/src/main/scala/com/histmersion`,
**L** = `modules/cli/src/main/scala/com/histmersion`. Test suites use the corresponding test roots.
`oracle/` means master's `modules/server/src/test/resources/oracle/`, not a new top-level directory.
Read behavior, including the actual service/pipeline bodies, never copy master's Scala or tolerances.

| owned state or contribution | master specification and destination |
|---|---|
| runs and steps | V `domain/automation/{Run,Step}`, S `domain/automation/agents/{Engine,RunCtx,RunService,StepRecordState,StepAgent,Trace,Halt}`; D `AgentRepo`, `RunQuery`; util.jobs continues to own the `jobs` table, automation owns `agent_steps` and `agent_messages`; S7 |
| leases and scratch state | D `LeaseRepo`, `AgentStateRepo`; S `AgentLease`, `AgentStateService`, `RunTokens`, `RunTokenGate`; `agent_leases`, `agent_state`; S2/S3/S7 |
| model configuration and plan usage | D `ModelSettingsRepo`, `PlanQuotaRepo`; S `ModelPicker`, `AllowanceGuard`, `RunBudget`, `server/agents/PlanPools`; `agent_role_chains`, `agent_role_fallthrough`, `agent_allowances`, `plan_pools`, `plan_quota_readings`, `plan_quota_refreshes`; S6 |
| approvals | S `agents/ApprovalService`, `approvals/{Approvals,ApprovalEffects,AutoApprovals,ApprovalDigestService,ApprovalChecks}` and D `ApprovalQuery`, `ProposalEvidence`; `approvals`; S8/S13 |
| goals and worklists | S/D `automation/goals/*`, `worklists/*`, C `GoalFocus`, V `Goal`; `goals`, `goal_aliases`, `goal_links`, `goal_schedules`, `goal_focus`, `queue_items` tasks/log; S2/S9/S12. Acquisition rows of `queue_items` remain library's responsibility through its service |
| managers and autopilot | S/D `automation/managers/*`, S `autopilot/*`, `scheduler/SchedulerService`, C `ManagerPolicy`, `AutopilotPolicy`, `SchedulerPolicy`, `Cron`; `agent_managers`, `manager_items`, `manager_hints`, `manager_hint_uses`, `manager_events`, `agent_autopilot`; S11–S13 |
| workflow and tool contributions | S `automation/workflows/*`, `server/agents/{EngineContributions,ToolboxOrder,PipelineWorkflow}`, `agents/{Toolbox,AgentRoster}`; lower-owned protocols in automation-model, implementations in library/research-model, registration only in server; S3/S9–S11 |
| definitions and runtime trees | S `agents/{AgentDefinitions,AgentGenerator,AgentTrees,AgentTreeWriter,Prompts,AnswerSchemas}`, canonical `agents/`, `skills/`, writing guide, `plugin/`; named AgentHomes/CodexSessions stores; S3/S5 |
| AI providers and runtimes | master `plugin-api/Ai*`, `pluginhost/HostAiHttp`, `plugins/ai-http`, S `agents/{LlmClient,PluginAiClient,PluginModel}` and `server/agents/{ClaudeCode,Codex,Opencode,CliProcess}`; target plugin-api, util-plugins, plugins-ai-http/plugins-ai-cli and automation's client port; S4/S5 |
| provenance and activity | C `domain/Creator`, S `domain/CreatorControllers`, D `util/database/StoredCreator`, ADR 0029, `agents/RunCtx.byAnswer`, `workflows/InTreeWorkflow`; kernel creator and request context, owner writes, automation worklog, util.log structured events; S1/S2, applied throughout |

Use the generated `automation-{model,infra,wire,surface,config,verified}` and
`automation-verified-check` parts. Follow [modules](../design/modules.md),
[features](../design/features.md), [capabilities](../design/capabilities.md),
[agents](../design/agents.md), [verification](../design/verification.md),
[persistence](../design/persistence.md), [runtime](../design/runtime.md) and
[plugins](../design/plugins.md). Model owns canonical types, decisions, contribution/repository ports,
settings and services with private `Implementation` and public `InMemory`. Infra owns private rows,
stored JSON and Postgres repositories behind store facades and bounded I/O adapters. Wire owns separate
records, operations and Markdown; surface parses once and calls services with grants; config reads settings.
Verified owns only pure decisions and their contracts, consumed by the production model.

Automation sees util areas, never library, research, catalogue or media. Master's reverse imports and joins
in supervisor/focus/scheduler and proposal effects become batched facts and typed owner operations through
automation-owned `WorkflowDefinition`, `ToolContribution`, `ManagerKindDefinition`, `ObjectiveProgress` and
approval/effect ports. Higher owners implement them; server composes them without implementing behavior.
No cross-area SQL, controller repository calls or second article/source/review-ledger model. Personal data
is absent from agent tools. `query` cannot expose personal or authentication tables.

### 1.1 Existing foundations and prerequisites

M8 S5e supplies canonical goal/queue models, owner services and repositories, aliases, carried adapters,
merge decisions/follow-ups and shared transaction behavior. Its acceptance §35 proves rich goal/queue
projections, not public goal operations or the engine. S6 adds owner planning. M4 supplies subject/open-work
read ports used by acquisition. Extend these services and shared state; do not build a parallel automation
store. M8's whole import, sessions, apply and lifecycle acceptance remains M8's, even after M9 uses its ports.

Library contributes source reads/writes, acquisition, ingest/recheck/backlog, source proposals, three workflows,
six tools and enrich/watch manager kinds. Research contributes four workflows, four tools, review/seed manager
kinds, objective progress, draft validation, review ledgers and ArticleFilter effects. Automation contributes
plan-goal and hint-effect. Catalogue supplies geocoding through library's seam; media receives creator context
for imported figures and images. Identity owns aliases/tombstones/redirects; jobs owns persisted job rows and
their APIs. Preserve master's `agent` job-kind/detail projection while keeping a run distinct from a one-piece
job in the model. Reconcile About/storage counts with M1/M8 rather than inserting a second jobs repository.

M4's plugin host supplies staged registration, retained generations, secret references, guarded calls, budgets,
manifest grants, HTTP replay and PluginScan. Reuse it for AI. The command-line implementations are host code
on master (`HostProvided`); moving them into actual plugins is required by G40/SPI-9, not optional packaging.
Any missing process/streaming/YAML/grant API is an explicit prerequisite at its owner. A required graph or
boundary change is a separate enforcement-only PR before dependent code, with integrity checks green; a
loosening stops for the owner. This planning task changes no such file or rule.

### 1.2 Invariants carried by every slice

- Adopt the current schema unchanged. Read every retained stored shape/checkpoint/problem/creator without
  silently defaulting or deleting unreadable data. A demonstrated schema/index need follows migration §3 on
  restored copies before cut-over; the cut-over release applies no migration. Engine activation is explicit;
  reading a goal, model view or status must not start a manager, refresh a quota, perform a search or spend.
- Every service contract runs against populated Postgres and InMemory twins. Shared immutable owner states
  participate in the ambient transaction, including jobs, approvals, queues and identity effects. Lost races,
  stale revisions, refusal and rollback publish no partial state. Network/model/process/file work is outside
  transaction brackets; short commits recheck revisions, admission, lease authority and caps before publication.
- Use one deterministic total order matching the memory comparator: primary priority/rank and null placement,
  then a unique key; SQL text uses `COLLATE "C"`. Test tied clocks/priorities/scores, Unicode including
  supplementary characters, permuted insertion and nested outputs. Never sort response arrays in a normalizer.
- Tool grants are private engine-minted authorities lent for one step. The dispatcher is derived from the
  role's tools intersected with the starter's permissions; a `ToolGrant` never grants a corpus write. Reads get
  exactly their declared permissions. Workflow code settles validated proposals through owner services under
  the approving person's or bounded `Principal.System` authority. Provenance is distinct from authority.
- Workers/forks/resources belong to a generation's scoped runtime. Reload retains in-flight generation state;
  restore fences earlier work and discards stale queued references. No direct threads/processes/files/HTTP in
  feature code, global clock, sleep, mutable shared holder, unsafe capture escape or copied master exception.
- After the owner-authorized S0 recapture (Q4), oracle answers remain unchanged. No update environment, blanket normalization or manufactured final rows.
  Existing sanctioned migration differences need a narrow assertion alongside the original answer. Kindlings
  and Hearth gaps are fixed upstream; failed proofs, warnings or canaries are never suppressed.
- All tests use isolated databases on port 55473 with names ending `_test`; reject every other target before
  connecting. No real paid generation, personal login, live corpus mutation or unrestricted runtime in CI.
  Missing fixtures/tools/database fail the relevant run instead of yielding a skipped suite.
- Interactive admission/status/progress, list/detail, approvals, goals/worklists, models/quota, scheduler/why,
  focus/stalls and counters meet **≤100 ms** at restored live density. Expensive generation, doctor/probe,
  candidate searches and housekeeping run as bounded work with prompt acknowledgement. Preserve semantics or
  put the exact changed surface to the owner; a tiny fixture or warm cache is not latency evidence.

### 1.3 Settings and surface inventory

Audit the inventory's **206 agents settings** against K `AgentsConfig`, `LibraryAgentsConfig`,
`ResearchAgentsConfig`, `AgentApprovalsConfig`, `AutoApprovalsConfig`, `AgentAutopilotConfig`,
`AgentManagersConfig`, `AgentSchedulerConfig`, manager configs, `QuotaConfig` and `reference.conf`.
Include enabled/auto-enrich/prompts overrides; six provider URLs/commands/homes/login/billing/timeouts;
role chains/prices/overrides; run/pipeline/token/USD/cache-read budgets and call concurrency; retries and
structured-output/tool-result caps; allowance windows/reserves; plan pools/floors/staleness/refresh/fallthrough;
trace retention, lease/token/watchdog settings; approval modes/caps/digest; review/enrich/seed/watch rules;
cron/minimum intervals, backoff, focus, scheduler strategy/aging/fairness and autopilot/ingest/housekeeping.
Also audit CLI provenance defaults and shared HTTP/process/storage settings used by automation. Preserve
precedence, defaults and environment keys, and classify Live/Rebuilt/SetOnce; settings records are model data,
not `AppConfig` retained by a worker. Limits and paths do not become constants in the model.

Account for every automation row of [REST](../inventory/rest-endpoints.md),
[MCP](../inventory/mcp-tools.md), [CLI](../inventory/cli.md), [background](../inventory/background.md),
[plugins](../inventory/plugins.md), [database](../inventory/database.md),
[config](../inventory/config.md) and [planned](../inventory/planned.md). This includes `/api/agent-state`,
goal CRUD/view/areas/links/rename/schedules/export, queue CRUD/import/export, runs/compare/actions,
models/allowances/quota/refresh/guard, generate/doctor/probe, approvals/digest/decide-all,
manager CRUD/items/hints/events/actions/enqueue, autopilot/mode/focus/drain/repair-acquire,
scheduler/why/stalls, `/mcp/agent`, activity/log and UI counters. Agent MCP is a separate restricted projection,
not the human MCP catalogue. Agent scratch writes and the quota-guard report are special declared operations,
not extra tools admitted to a model's read-only toolbox. Every implementation slice carries generated
OpenAPI/MCP/CLI/settings snapshots, Markdown, reference pages, refusal and idempotency/revision tests.

## 2. Slices in dependency order

The order below is topological. A slice can prepare a typed port for later registration, but cannot claim the
dependent production section `same`. S3 declares approval/manager/owner protocols; S7 tests the run lifecycle
with scripted implementations, S8 registers approval effects, and S11–S13 complete live orchestration. This
keeps engine, approvals and workflow composition from becoming a cyclic dependency. S4–S8 establish their
own protocol/service contracts and exact oracle projections; full transcript blocks that execute enrich-source
wait for S9's registered workflow. Acceptance names that final execution owner explicitly. All named contracts
below are shared suites on both twins; names for new suites are proposed, not claims that they already exist.

| slice and prerequisites | parts and behavior ported | contract evidence and original replay targets |
|---|---|---|
| **S0 — Capture and executable ledger** | server test harness and committed capture tooling; original `AutomationOracleSuite`, `RunTranscripts`, 17 run suites, toolbox and registry/tree tests; compact replay inputs, scripted model/HTTP/process traffic and identity/clock provenance (§3) | pinned master original comparisons enabled; all 191 test blocks, workflow/tree answers and supporting registry sections accounted for; the answers' hashes and artifact completeness (a fresh #67 capture is no longer required, #626); no skipped DB suite |
| **S1 — Attribution across requests and owner writes** (S0; Q1) | kernel creator/request metadata and operations transport context; owner model/infra creator threading and stored codecs; wire/surface `createdBy`/`via`, generic CLI provenance flags; port `CreatorControllers`, `StoredCreator`, ADR 0029 and run/approval creator rules (§5) | `CreatorControllersSuite`, `StoredCreatorSuite`, `CreatorParseSuite`, `RunCreatorSuite` behavior and codec laws; exact M5 R6/R7/R9/R12 and M7 S8 creator/Markdown/SQL comparisons with no creator exclusion; REST/MCP/CLI/internal and retained bundle cases; malformed input writes nothing |
| **S2 — Goals, worklists, scratch and activity** (S1) | automation-model extends M8 Goal/Queue services with public CRUD/links/rename/referrers and AgentStateService; infra owned repositories/rows and atomic callbacks; wire/surface/config all goal/queue/state operations, log/counters; Goal referable through identity's contribution seam and server composition. Port `GoalService`, `QueueService`, `WorkListControllers`, `GoalLinkTargets` and source/worklist referrers | `GoalServiceContract`, `QueueServiceContract`, `AgentStateServiceContract` and referrer contracts; goal alias/cycle/period/status, queue open/done/note/prose/import and UTC log-day laws; M5 R9 article-link rename and R9c `delete eps` logEntry; unchanged M8 carried/merge-follow-up regressions; interactive budgets |
| **S3 — Registry, definitions, generator and tool capabilities** (S2) | automation-model workflow/tool/manager/objective/effect protocols, roster and per-role typed toolbox; infra definition resources/YAML boundary, generation writer, token service via util authority; wire/surface generate and restricted agent MCP; higher owner read adapters and server registration. Port `Contributions`, `Workflows`, `AgentDefinitions`, `AgentGenerator`, `AgentTrees`, `Toolbox`, `RunTokens` | `workflows.txt`, `agent-trees.txt`, `toolbox.json`, `PluginTreeSuite` (locate its current equivalent in S0), `AgentGeneratorSuite`, `PromptTrimSuite`, `AgentRosterSuite`; generated role→tool equality, duplicate/missing registration refusals, path/manifest/pruning/idempotence laws; §4 tool-grant canaries, token expiry/revoke/cross-agent/cross-step tests; MCP read latency |
| **S4 — AI SPI, guarded host and HTTP plugins** (S3) | plugin-api data-only AI request/turn/usage/stop/failure records and generation-scoped provider calls; util-plugins adapters/testkit/settings; `plugins-ai-http` anthropic/openai/local; automation-model client port and infra guarded adapter; native registration. Port `AiProvider`, `AiHttp`, `PluginAiClient`, `LlmClient`, `AiHttpPlugin` without kernel problems or sttp-ai types in the SPI | all four `PluginAiRunSuite` blocks, `AiHttpPluginsKitSuite`, `AiProvidersSuite`, `AiTrafficSuite`, strict-schema/tool-loop/error/cache/usage fixtures; third-party jar through actual factory; staged rollback, missing secret, targeted reload/in-flight retention, guard/scan/grant and external consumer/SPI-generation checks; no key/prompt leaked into logs |
| **S5 — Command-line runtime plugins** (S4) | `plugins-ai-cli` claude-code/codex/opencode as real plugins; plugin-api process/file/runtime ports and guarded util-process/storage implementation; generated homes/sessions, schema/output/tool naming, credentials by reference; automation consumes one client port. Port S `server/agents/{ClaudeCode,Codex,Opencode,CliProcess,QuotaGuard}` behavior, not host-provided fallback | `ClaudeCodeSuite`, `CliClientsSuite`, `CliProcessSuite`, `CodexHomeSuite`, scripted executable protocols, stream drain/output/time bounds and owned process-tree termination on timeout/cancel; `ProbeRetrySuite` CLI blocks and engine #1450/modelUsage/first-call blocks; disabled builtin shell/web/plugins, role-only MCP, loopback/personal-plan restrictions; JVM and native plugin/template smoke |
| **S6 — Model chains, budgets, allowances and plan pools** (S4/S5; Q2) | automation-model settings/model selection and service twins; infra chains/fallthrough/allowances/usage/readings/refresh repositories; config every model/price/window/floor; wire/surface models/reset, allowance, quota/hold/floors/fallthrough/refresh/guard, doctor and probe; automation-verified admission/spend decisions and production adapters | complete `ModelChainRunSuite`, `PlanQuotaRunSuite`, `PlanRefreshRunSuite`, probe blocks plus engine #1461; model-settings/quota/budget shared contracts, `PlanPoolsSuite`, `PlanRefreshSuite`, single-flight fake clocks; generated reservation/spend/window/reset/price laws and cache-off proofs (§4); no paid fallback without role consent, stale/older readings cannot clear a hold; read/refusal/ack budgets |
| **S7 — Durable engine, run/step lifecycles and leases** (S1–S6; Q3) | automation-model RunService, checkpointed code/model/parallel steps, trace, attempts, dry-run gate, engine/lease services; infra owned rows plus jobs owner port, worker/generation/watchdog/process adapters; wire/surface run/start/list/show/pause/resume/cancel/compare and config; automation-verified lifecycle tables | engine-owned `AgentEngineSuite` blocks, `RunServiceContract`, lease/engine shared contracts, `HowJobsStopSuite`, `RunTokensClockSuite`, checkpoint and former-problem golden reads; deterministic parallel numbering and halt precedence; interrupted/stalled/retry/budget/provider/restart/restore/lease-loss/fault cases, no repeated completed model call; dry remains dry across resume; cache-off lifecycle proof and real admission/progress latency |
| **S8 — Approvals and effects** (S7; Q7) | automation-model ApprovalService/twins, claim/settle, blocking/nonblocking approvals, effect protocol and policy; infra stored proposal/evidence/creator, ordered queries/cursors/facets; wire/surface list/decide/digest/decide-all; owner effect implementations and server binding; automation-verified approval lifecycle/manual gate | engine approval/auto/race blocks, `ApprovalServiceContract` and effect shared contracts: one claim, one effect, rejected/failed/second decision, cancel closes waiting approval, decide-before-wait, stale subject, corrupt payload, concurrent decision/crash/rollback; immutable proposals survive restarts; manual mode cannot auto-approve, laws/proofs (§4); interactive read/decision budgets |
| **S9 — Library workflows and goal planning** (S8) | library-model enrich-source v2, currency-check v1 and acquisition-sweep v1 contributions, proposals, source/acquisition/log/ingest ports; automation-model plan-goal v1 and goal-plan effects; infra boundary adapters only; wire/surface run options, goal planning and auto-enrich hook. Port `EnrichSourcePipeline`, `CurrencyCheckPipeline`, `AcquisitionSweepPipeline`, `PlanGoalPipeline`, `AutoEnrich` behavior | library-dependent engine blocks, `GoalAgentsRunSuite` plan blocks, all `AutoEnrichRunSuite`/`SchedulerRunSuite` blocks through later manager registration where needed; shared workflow contracts check quote/geocode/refusal/retry, upstream/retraction precedence, one patch/close, dry-run projections, DOI/legal-chain/seen/candidate deduplication and no model when none new; actual owner rows/files and run creators, no final-state injection |
| **S10 — Research workflows and convergence** (S9) | research-model review-article v6, compile-article v2, infer-filter v1, propose-articles v1, ObjectiveProgress and ArticleFilter effects; infra review-ledger/checkpoint persistence and owner operations; wire/surface role overrides/rounds/compare; call M5 `DraftService.checked` and verified critique pairing rather than duplicate validators | all 31 `ReviewArticleRunSuite` blocks and compile blocks in `GoalAgentsRunSuite`; populated workflow/ledger contracts on both twins: full/targeted/final panels, verified spot-checks/quotes, bounded fix retries, missing-critique/late critique/co-citation/regression cases, stale-write drop, one evolving task, alias/delete, dry-run next-round unwritten body, answer attribution and review chaining; M5 fixer hold closed |
| **S11 — Managers, supervisor, hints, holds, retries and cron** (S9/S10) | automation-model manager services, generic supervisor and hint-effect v1; infra manager/item/hint/use/event rows and atomic dispatch; library enrich/watch and research review/seed kind implementations; wire/surface manager CRUD/actions/items/hints/events/enqueue; config; automation-verified manager policies. Port `ManagerSupervisor`, `ManagerKindDefinition`, `ManagerPolicy`, `HintEffectPipeline`, `Cron` | all `ManagerRunSuite`, `ManagerPhase2Suite`, `ManagerPhase3Suite` blocks, `ManagerServiceContract`, kind contracts, `ManagerPolicySuite`, `ReviewManagerPolicySuite`, `CronSuite`; commit-before-submit crash/restart/evaluate once, hints snapshot/once retirement, bounded failures/monotone capped backoff, date/source/approval holds, daily caps/starvation log once, cron due once/UTC/OR-day semantics/minimum frequency; proof and interactive budgets |
| **S12 — Non-blocking scheduler and goal focus** (S11) | automation-model batched candidate/fact snapshot, pure SchedulerPolicy/strategies and GoalFocus, scheduler/focus services/twins; infra atomic admission and persisted overrides through existing owner ports; wire/surface status/why/strategy/focus/stalls and config; heavy kind housework dispatched to bounded workers | scheduler-owned `SchedulerDbSuite` blocks and `SchedulerPolicySuite`, `FocusServiceContract`, scheduler shared contracts/laws; person runs consume capacity, waiting approval releases it, pool/manager/global/unfinished-goal limits and target exclusion; dry pass writes/spends nothing and counts no hypothetical starts; blocked candidate search cannot block tick/control reads; tie/fairness/aging/goal-priority cases, no reintroduction of obsolete focus holds; real density ≤100 ms control paths |
| **S13 — Autopilot, drain, automatic decisions and housework** (S12) | automation-model autopilot/focus/drain/digest services; infra saved switch/mode/state and worker integration; library recheck/backlog/repair/seed housework and research status/progress/extend decisions through contributions; wire/surface switch/mode/drain/repair/digest/counters; config; automation-verified policies and allowance use | all `ManagerAutopilotSuite`, `IngestBacklogDbSuite`, `AcquireRecheckDbSuite` blocks and remaining scheduler digest/cap/drain/stall/seed blocks; `AutopilotRowServiceContract`, `FocusServiceContract`, drain/auto-decision shared contracts; manual defaults, pause/resume exactly owned work, depth caps, shared daily ingest/recheck allowance with backlog first, legal fetch only, restart/resume one recheck job, UTC once-a-day digest, safe lint cadence; proofs, failure and interactive budgets |
| **S14 — TACIT sidecar spike** (S3/S5/S7) | isolated spike and report, supervised JVM sidecar over stdio with a Histmersion read capability interface and policy generated from role permissions; no product runtime adoption, compiler embedded in native image or new trusted project assumed | measure cold/warm startup, peak/per-session memory, cancellation/timeout/cleanup and stable-compiler feasibility; prove positive allowed reads and refusals of filesystem/exec/network/forged/widened/escaped grants; report pins and native-server→sidecar round trip; D18's post-cut-over adoption remains the owner's decision |
| **S15 — Complete equivalence and handoffs** (S0–S14) | server production composition, all owner adapters, CLI/native runtime/plugin smoke, full operation/settings/inventory/registry audit and M5/M7/M8 regression evidence; no new parallel engine | every acceptance section executed, original 19 automation answers plus toolbox/registry/tree comparisons, scripted read/write/file equivalence on restored copies, master reads next-written data, fresh proofs and canaries, real density budgets and required CI; close only the exact holds in §5 whose evidence passes |

S4–S8 land their direct protocol/service contracts, laws and proofs with their implementation. Full
`AgentEngineSuite`, `ModelChainRunSuite`, `PlanQuotaRunSuite`, `PlanRefreshRunSuite` and `PluginAiRunSuite`
execution is S9's integration evidence, after library workflow registration; their original blocks remain
`notYet` until then. Registry rows for contributed workflows/kinds/objectives likewise wait for S9–S11,
even though S3 already proves the generic registry, generator and capability protocol.

Owner decisions of 2026-12-16 add mandatory evidence to these slices: S1 restores Q1's full master
attribution; S6 reserves before each call (Q2), S7 fences and stops on lease loss (Q3), and S8 publishes
atomic final decisions (Q7), retaining original answers with separate intended-difference assertions.
S7/S11–S13 test configured least-privilege system roles (Q5) and propose concrete defaults when needed.
S2/S6/S8/S10–S13 execute their selected Q6 checks in §6.1; S15 requires all of them before cut-over.
S0 applies Q4's owner decision of 2026-12-16: current master supplies every M9 reference answer.

S11 also executes the `SchedulerRunSuite` legacy `goal_schedules` conversion: paused watchers retain
cron, sweeps, budget and next firing, with one recorded conversion and no spending on deployment.
S2/M8 preserve stored schedules before that conversion. This is adopted-schema behavior, not permission
to add a Flyway migration or enable managers as a side effect of a read.

The roadmap's 11–15.5 lane-weeks remains an estimate, including about 1–1.5 for proofs. Capture, runtime
SPI/process work and owner decisions determine the critical path. S14 can follow S7 independently of
S8–S13; actual lane allocation follows the four-lane resource limit. No delegation is started by this plan.

## 3. S0: capture before implementation credit

Master has **19** automation answers: two generator/registry answers and **17 run transcripts with 191
`=== <test name>` blocks**. Acceptance lists each block exactly, not every Markdown heading inside rendered
output. Also capture `registries/engine.txt`, `contract/toolbox.json`, plugin-tree manifests and relevant
OpenAPI/MCP/CLI/settings/plugin/job-kind/data registries. `workflows.txt` has nine workflows, fifteen named
agent definitions, ten tools and eight engine roles (including probe); the definitions' tool sets refine a
role per workflow and step. Preserve both levels, not a global role union.

`RunTranscripts` is gated by a database URL and `HISTMERSION_ORACLE_RUNS=1`. It records rows whose `xmin`
is at least the test's starting transaction ID, sorts row lines, masks IDs/timestamps/durations/hashes and
abbreviates long text. It omits `source_chunks`, catalogue/map tables, `instance` and other named tables.
It therefore does not prove complete state, deletions, stable identity, raw bytes or causal replay.

S0 runs the original suites on the pinned current master, using only guarded scratch targets and scripted
providers/processes; per-test transcript comparisons run after the suites, updates disabled. Other original
assertions stay enabled. Credential redaction precedes every artifact write. It records exact suite/test/section
ownership, ordered requests/responses, model messages/tool calls/schema/usage/failures, fake runtime argv,
sanitized environment and stream events, clock/ID inputs, source/definition/prompt fingerprints and fixture
hashes. Retain one compact initial scenario input and replay causally through owner services; no committed
per-step database dumps or hand-authored final checkpoints. Keep generated full before/after row digests,
deletion/identity/creator/trigger checks and file/blob digests as independent assertions, including the tables
master's transcript excludes. Never include a live token, account, credential, personal text or machine path.

Build an executable ledger keyed by answer path and exact `===` test name, with section digest, responsible
slice, prerequisite slices, request/artifact references and state. S0 mechanically checks total coverage and
unique ownership; later slices execute actual production services and compare the unchanged section digest.
A block spanning several slices stays `notYet` until every dependency executes. Copying an answer or comparing
only an owner's projection is insufficient. New operation captures fill gaps for goals/queues/scratch/REST
refusals not covered by transcripts, using current master and the same provenance discipline. New captures
supplement the current-master answers selected in Q4. The recapture replaces all 191 original blocks and adds
the three tests absent from the old frozen answers. Neither this plan nor the presence of transcripts claims
complete causal capture or production equivalence; the remaining gates are reported in [capture.md](capture.md).

## 4. Laws, capabilities and proofs

The production functions ship from the stable compiler and are checked from the same source by the generated
Stainless check project (D22–D25). Carry proof and adapter laws in each owning slice, not a final-only exercise.

| owner slice | proved decision and evidence outside the proof |
|---|---|
| S6 | Total bounded admission/reservation/settlement for token and exact monetary allowances/quotas: available amount never negative, accepted reservations plus settled spend within the bound, refused admission reserves/spends nothing, no overflow, every applicable window/reserve/floor honored. Generated laws run on product bytecode and concurrent two-twin contracts check atomic reservation/use/release before every call under decided Q2, with a narrow assertion alongside master's one-call-overshoot answer |
| S7 | Run and step transition tables: terminal states have no exit, every state reachable from initial, every repository CAS edge allowed; replay never selects an unfinished/wrong-name checkpoint. Tests cover actual CAS, parallel numbering, interrupts, checkpoint corruption/version refusal and external call/commit failure windows; a proof does not establish exactly-once billing after a crash |
| S8 | Approval transition/decision policy: one open claim, terminal decisions cannot be repeated, only permitted effect/continuation, manual kinds never auto-approved. Decided Q7 requires atomic final publication with transactional owner effects, preserving failed outcomes without an intermediate approved claim. Two-twin crash/race/effect tests demonstrate the repository uses the decision and compare raw states alongside the frozen answer |
| S11 | Manager decisions: held/paused/stopped work never starts, retries bounded, backoff monotone up to its cap, capacity nonnegative and dispatch within global/manager/pool limits. Generated laws check the production adapters; kind-specific convergence/critique rules reuse research's verified decisions |
| S12/S13 | Scheduler admission and autopilot/auto-approval decisions: no over-admission or forbidden automatic decision; honor manual settings, depth/unfinished goals and daily/shared caps, drain permits no new work. Pure facts feed proofs; concurrent snapshot/recheck, scheduler strategies, focus and contribution contracts remain essential |

Integer/exact-decimal representations and opaque identity tokens feed verified functions; time, strings,
cron parsing, network responses, database queries and full loops stay outside Stainless. Cron uses
Kindlings parser and generated parse/next-time laws, including Sunday 0/7, DOM/DOW OR, leap dates,
macros/ranges/steps and bounded horizon. Quote/Markdown/schema parsing has pure tests and oracle evidence.
No `Double` budgeting or proof over a separate copy of the shipped policy. Public verified calls are total;
record source/compiler/solver pins, cache-off command/configuration, VC/termination counts and report hashes,
with no invalid/unknown/timeout/cached result accepted as a fresh proof.

S3 carries enforcement §5.8 negative tool-grant checks under actual generated flags: forged grant, wrong role,
undeclared read, tool reaching a write, returning/storing a grant, and fork escape. Positive canaries show
allowed reads compile, and flag-off controls establish the capture errors. Generate role→tool tables from
the typed dispatchers and compare to `workflows.txt`/toolbox, then test permission intersections, missing
contributions, token expiry/revocation/cross-run/cross-agent calls and resume with fresh grants. An API key
cannot substitute for a run token at agent MCP, nor a token authorize settings/approval writes. Provider
secrets stay host-signed headers; definition text, trace, doctor and failure output reveal none.

## 5. Pending work inherited from M5, M7, M8 and migration

The audit searched every literal `M9` occurrence in the three acceptance ledgers and migration, including
their later evidence. Repeated M7 references in §75 and its rebase record preserve one attribution hold; they are not new
accepted differences. The following assigns all those obligations, including the M8 boundary which is not
an engine blocker.

| origin | exact pending obligation | M9 closure and remaining boundary |
|---|---|---|
| M5 critique/pairing evidence (around R5) and R11 | review registers the existing checklist/pairing controllers; fixer `checkFix` must call `DraftService.checked`, decide majors, quote rejections, repair pairing and prevent regressions | S3 read-tool binding and S10 actual review/fixer workflow plus both-twin and 31 transcript cases; no duplicate validator |
| M5 R6, R7, R9 and R12; migration §6 source put/patch, article put/patch/rename | successful article puts and MCP `_Created by_` still differ in creator; patches/lint/retext versions use manual/unrecorded versus master unattributed/rest or mcp; `createdBy`/`via` refused/absent | Q1/S1 restores chosen request attribution on every owner write and reruns the affected replay/row comparisons whole. Do not waive creator or change unrelated body/argument/revision differences; R6's old R3 capture gap was subsequently closed |
| M5 R9 article rename | `goal_links` targeting an article must follow its rename through an automation-owned transactional port | S2 registers the research→automation follow-up and tests rename/rollback/aliases and delete policy on both twins; automation never updates article tables |
| M5 R9c, `research/articles.txt` `delete eps` (captured line 6439) and `rows after the renames and deletes` (6467) | answer remains `notYet` for the automation worklog `logEntry`; full row checkpoint follows source rename/delete | S2 writes through the worklist service in the owner transaction and replays the full sequence; no synthetic logEntry or final rows |
| M7 S8 continuation, acceptance creator comparison and migration §6 source-note row | restored local CLI note import differs at `$.assets[0].creator.kind`, `$.assets[0].creator.surface`, `$.source.creator.kind`, `$.source.creator.surface`; next manual/unrecorded, master unattributed/rest | Q1/S1 reruns actual local file/directory CLI→REST source/figure import on both restored copies, with full creator columns retained. The accepted local-file/figure protocol does not accept attribution. Kindlings/provider-policy/grammar holds remain M7's |
| M8 S5e acceptance §1/§35 and S6 evidence | goals/queues/aliases/merge-follow-ups/planning already exist; engine not prerequisite for those data paths; automation had zero verified declarations | S2 preserves rich rows/actors/job links and existing shared contracts; S7/S11–S13 supply runtime behavior, workers and proofs. M8 S7/S8/S9 still own sessions/global imports/apply/ledger/jobs/final rows; M9 does not mark those complete |
| migration §6 source operations | source `put_source`/`patch_source`/`rename_source` lack `createdBy`; import lacks `createdBy`/`via`; source delete worklog/referrer effects wait on M5–M9 | S1 attribution/request support, S2 automation goal/worklist source referrers and worklog; preserve independent accepted/proposed argument/CLI/file differences |
| migration §6 About/jobs and page config | About's job counts omit agent runs until M9; `agentsEnabled` belongs to the agents' UI config | S7/S15 reconcile persisted run/detail/count projections via jobs owner; server contributes effective agents state to config, with contract and restored counts |
| migration §6 seen/counters | board owners must supply `count`, `latest`, `fresh` and agents to `/api/ui/counters`; personal stores seen marks only | S2/S13/S15 supply worklist/approval/goal/agent facts through owner ports, preserve five-board order, test empty/nonempty/tied/seen reads and ≤100 ms |

M9 also supplies its full automation table/store/maintenance registrations to M8: AgentHomes/CodexSessions,
trace retention/cache invalidation, lease/engine/supervisor/recheck quiesce→restore→reconcile→resume, goal/queue
mirror/seed projections and existing carried data regressions. Backups preserve all automation tables; bundles
carry goals/queue items/aliases and creators, not runs, messages, approvals or managers. GOALS.md stays export-only
under M8's mirror policy. M8 owns the container/global runner/cross-reading; no new carried kinds are inferred.

## 6. Owner decisions (2026-12-16)

The owner selected all seven answers below on 2026-12-16. Existing D6/D7/D17/D18/D21–D25 decisions continue
to apply. [Migration §6](../migration.md#6-intended-differences-filled-during-the-rewrite-decided-by-the-owner)
accepts Q2, Q3, Q7 and Q6's additions. These decisions select behavior; they confer no implementation credit.

| question | owner decision 2026-12-16 and affected evidence |
|---|---|
| **Q1 — Attribution** | **Yes, master's full model.** Thread transport and creator through the registry and owner services; keep provenance separate from permission grants. Restore ADR 0029's unattributed REST/MCP default, explicit manual CLI/web and checked `createdBy`/`via`. Preserve existing record creators, nested agent null/absence semantics, bundle provenance, answer-producing model and master's replay/proposer and resumed-checkpoint run-level fallbacks. Invalid partial names/via refuse atomically. S1 closes held M5/M7 SQL/Markdown comparisons without dropping creator fields |
| **Q2 — Budgets** | **Reserve before each call.** Reserve a conservative provider-enforceable upper bound across every applicable run/model/window cap before dispatch, settle actual usage and release unused reservation; refuse a call without a defensible bound. S6 proves concurrent reservation/settlement and tests token/cache/cost rounding, unknown/failed-call accounting and plan readings' external uncertainty. Preserve manual paid-fallthrough consent. The difference from master's one-call overshoot is accepted; no claim about a subscription's unknowable remaining balance follows |
| **Q3 — Lease loss** | **Fence and stop.** No new admission, invalidate old write authority and stop owned processes/scopes with bounded grace; reconcile under the new lease before resume. Master's `AgentLease.claim` logs loss, and its start callback does not establish this guarantee. S7 proves races with fake clocks and two holders, including delayed results, reload and restore, and compares raw publication state alongside unchanged answers. The difference is accepted |
| **Q4 — Oracle drift** | **Owner decision, 2026-12-16: current master is the reference for M9.** Re-record all 191 original automation blocks and the three tests without frozen answers from current master (`411ba5c21f77bb722d9e4423279904fb4d9ef256`). Replace the old answers; retain them only in git history. Redact credentials before capture writes and refuse unredacted run tokens. Compare each test after the run so a mismatch cannot skip its suite. Keep causal capture gaps explicit and every production section `notYet` until its implementation replays the reference |
| **Q5 — Unattended permissions** | **Least-privilege configured system roles.** Restrict each role to its contributor's declared owner operations, with no inherited administrator key and refusal when authority is missing. Starting-person runs retain the intersection required by design/agents; test reload/revocation for resumed runs/tokens. Propose concrete defaults and their migration surface to the owner when S7/S11–S13 need them, before activation; the principle is decided, the defaults are not |
| **Q6 — Parity+** | **All of them.** M9 includes #121, #124–#129, #131, #148, #72, #11 and #116, and #130 before cut-over. The ownership/check table below is mandatory slice evidence. Audit each against current master first; retain implemented behavior and prove additions separately alongside unchanged frozen answers. After-cut-over #48/#82/#95 and D18 runtime adoption stay after as already planned. **Owner decision 2026-12-18:** #124's goal status history is stored in a new immutable `goal_status_history` table, added by migration `V118`, which ships in the first release after the rollback window (migration §2); until then #124 records no status history |
| **Q7 — Approvals** | **Atomic final decision.** Publish the final decision atomically with transactional owner effects, locking/claiming the open row inside the same short transaction; preserve failed outcomes without exposing approved as an intermediate claim. Blocking approvals remain decisions whose resumed run performs the continuation. S8 proves the terminal transition table and raw stored state under crash/race/effect failure. Specify crash recovery for nontransactional effects before enabling them; an adopted-schema gap goes to the owner rather than a hidden pending state. The difference is accepted |

### 6.1 Selected improvements: ownership and mechanical checks

Initial source audit at master `411ba5c21f77bb722d9e4423279904fb4d9ef256`: `GoalFocus` and
`GoalFocusService` already expose waits, finish-first ordering, seven-day progress and ETA;
`SchedulerService` already has status/why/stalls and a dry decision; `AutoApprovals.decides` already
distinguishes person/model authority. These are partial foundations, not proof that the issues are complete.
Each owner first audits the issue's full acceptance against its then-current master, records the exact source
and missing behavior, and executes the following check on both twins and every applicable public projection.
Cross-slice rows name one acceptance owner and contributing slices; no duplicated or unowned issue credit.

| issue | acceptance owner and contributions | mandatory mechanical check |
|---|---|---|
| #121 finish/stall explanations and divergence | S12; S10/S11/S13 supply facts | Deterministic goal stall/finish reasons include owner waits and detected divergence; missing critique, stopped work and contradictory progress scenarios agree in REST/MCP/CLI and page data |
| #124 status history/progress/rate/ETA | S2; S12 supplies progress | (Owner decision 2026-12-18: the history is the immutable `goal_status_history` table of migration `V118`, in the first release after the rollback window; until it ships, no history is recorded and this check waits for it.) Status transitions append exactly one from/to/time/creator event atomically; rollback/retry preserve history; injected-clock progress/rate/ETA includes zero-progress and tied-time cases, retaining master's existing seven-day projection |
| #125 blocked parents and reopened reviews | S12; S10/S11 supply child/review facts | Unplanned-child-blocked parents consume no unfinished-goal slot; planning children releases the right slot; stopped reviews reopen once, with cap/race tests and no duplicate dispatch |
| #126 approved done-definition and convergence | S10; S8/S9 plan approval, S13 spawning | Plan approval persists its done-definition atomically; actual convergence pauses spawning, including resumed runs, stale facts and failed approval; no fabricated completion |
| #127 dropped proposals/empty sweeps/relevance | S11; S9/S10 workflow facts | Dropped proposals and empty sweeps create idempotent goal-linked work/reasons; candidate relevance fixtures reject unrelated results; retry/rollback retains links and produces no duplicate work |
| #128 all hold/drop/starve reasons | S12; S11/S13 reason producers | Every hold/drop/starve code has a goal projection; page data, overview, CLI and MCP agree for each code, including cap, quota, person and empty-work cases |
| #129 scheduler view and guide | S12; M10 renders page | Status/why view contracts and documented command examples match registered operations; blocked-search and dry-view tests preserve bounded reads; M10 consumes the checked view for the web page before cut-over |
| #130 non-blocking tick and dry accounting | S12; S11 dispatch/housework | Stall a candidate search while tick/control requests complete within the budget; dry passes write/spend/start nothing and count no hypothetical starts; concurrent real admission still honors caps |
| #131 relevance before auto-ingest and suspect links | S13; S9/library acquisition | Irrelevant candidates cannot auto-ingest/link; relevant candidates link once; read-only audit reports existing suspect links without deleting or silently relinking them |
| #148 decision buckets | S8; S13 automatic policy | Approval views partition automatic versus owner decisions exhaustively and disjointly under modes, holds and missing authority; changing policy moves the item to the correct bucket without deciding it |
| #72 decide-by date | S8; S13 timed policy | Held automatic approval exposes the deadline derived from `approvals.auto_wait`; injected-clock boundary, timezone, reload and absent-deadline cases agree on all projections |
| #11 runless pipeline counts | S11; S7 jobs, S12 views | Runless items count under their kind's actual pipeline; mixed run/runless/tied cases conserve totals without double counting across status/overview/counters |
| #116 provider switches/no-provider state | S6; S4/S5 provider lifetime, M10 controls | Toggle each provider through the shared operation; disabled providers admit no new call, retained calls settle safely, reload preserves the selected state, and all-off reports a clear refusal/state; M10 web controls exercise the same operation before cut-over |

S2/S6/S8/S10/S11/S12/S13 must attach these rows' checks to their slice evidence in §2 and acceptance.
S15 audits completion of every row before cut-over, including M10's rendering/controls; selection is not a
permission to defer an addition until after cut-over.

## 7. Equivalence, risks and final gates

S15 restores a fresh anonymized backup into independent scratch databases, records backup hash/date,
master/next revisions, schema/tool/runtime pins and aggregate densities, and reads all retained automation
tables and stored JSON. It runs the same scripted runs and public operations on both implementations,
comparing response/status/Markdown, all owner rows, approvals/steps/messages/usage, identities, creators,
aliases/tombstones/trigger effects, original/figure bytes and generated trees. Normalize only named volatile
fields with a separate stable-identity/raw-byte assertion. Feed next-written rows and existing checkpoints
back to master during the rollback window; cross-reading M8 exports/backups remains M8/M12 evidence too.

Measure cold/warm p50/p95/max, query/sample counts, concurrency, returned sizes and background contention at
live density (inventory includes roughly 699k messages and 126k steps; measure the actual restore).
Long model/provider runtime is not an interactive latency claim. Record admission/progress and queue/why
reads while a candidate search, provider call, quota refresh or housework is stalled; the tick stays bounded
and no dry view mutates its own future scheduling inputs.

| risk or unresolved fact | required control and owner slice |
|---|---|
| Stored transcripts are normalized deltas and can be stale; Q4 now selects fresh current-master answers | S0 complete causal capture and executable ownership against the re-recorded answers; independent state, clock, identity and byte checks remain required. Missing causal capture blocks affected equivalence, never permitting invented inputs |
| Allowance/billing truth differs from local admission, especially concurrent calls and personal-plan readings | Q2 and S6 atomic conservative reservation with explicit uncertainty; proof is of the admission model, real provider responses/charges need scripted protocol and fault evidence |
| Crash after external call or owner effect but before checkpoint | S7/S8/S11 replay/idempotence/fault windows and transactional owner publication; never promise exactly-once external billing. A required new durable mechanism that cannot fit the adopted schema goes to migration §3/owner |
| Master's subject approval publishes an approved claim before effect settlement, which can later become failed | Q7/S8 atomic final publication and owner effect/failure contracts; do not prove a terminal-state table while the repository can leave that state |
| Master bypasses boundaries in supervisor/focus/approvals and sttp-ai is outside target part allow-lists | S3 lower-owned ports, S4 host-owned bounded tool loop, S9–S13 higher-owner contributions; no library dependency added as a shortcut; prerequisite enforcement PR if the valid design needs one |
| CLI plugins need bounded incremental streams, process trees, isolated homes and native reachability | S5 real plugin/testkit/template/native proofs; extend util-process/storage at their owners first, never move raw ProcessBuilder/files into a plugin or domain |
| Generator YAML/parser and macro/capture support may expose Kindlings/Hearth gaps | S3 D21 boundary audit and upstream fixes with native/golden tests; no handwritten substitute grammar/codec or suppression. Missing graph/API must be resolved before consuming code |
| Lease loss, reload, restore and unattended authorization interact | Q3/Q5 and S7/S11–S13 fail-closed admission, generation retention, fences and shared maintenance contracts; no stale queued work publishes into restored state |
| Focus commentary describes old holds while current master returns `inForce = false` after central scheduling | S12 ports the actual current implementation: pins/priorities rank goals and legacy focus holds are released; no historical active-goal hold algorithm restored from comments |
| The selected `parity+` improvements need current-master audits; the canonical plugin-tree test location needs verification | Q6 scope is decided in §6.1; each owning slice audits its issue first. S0 locates the live tree-check task (roadmap names `PluginTreeSuite`, current tree has generator/oracle suites), pinning exact coverage without inventing a passing test |

Each implementation slice runs affected `<project>/compile; <project>/test` through `sbt --client`,
then uncached `<project>/testOnly *` and `architecture/testOnly *`, the tracked
`bash scripts/enforcement/format-check.sh`, import-convention audit for changed Scala and docs build.
Final acceptance requires cache-off verification, tool-grant/canary/integrity jobs, all contracts and original
oracles, native server/CLI plus six provider/runtime plugins, plugin-template check, restored-copy write/read
and latency evidence and required CI on the head. List exact commands/revisions/counts and any failure;
no database suite skipped. The S0 implementation and fresh recording selected by the owner are described
in [capture.md](capture.md); no production ledger row is promoted by the presence of that evidence.
