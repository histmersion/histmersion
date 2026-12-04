package com.histmersion
package domain.automation.agents

import com.histmersion.api.automation.agents.GenerateRequest
import com.histmersion.api.automation.agents.GenerateResult
import com.histmersion.api.automation.planquota.PoolId
import com.histmersion.api.automation.planquota.PoolStatus
import com.histmersion.api.automation.planquota.QuotaInfo
import com.histmersion.api.automation.planquota.Cooldown
import com.histmersion.api.automation.planquota.PoolSet
import com.histmersion.api.automation.planquota.FallthroughSet
import com.histmersion.api.automation.planquota.QuotaRefresh
import com.histmersion.api.automation.planquota.QuotaRefreshed
import com.histmersion.api.automation.planquota.RefreshTrigger
import com.histmersion.api.automation.planquota.PoolRefreshed
import com.histmersion.api.automation.planquota.ModReport
import com.histmersion.api.automation.planquota.GuardAnswer
import com.histmersion.api.automation.agents.ModelRef
import com.histmersion.api.automation.agents.Price
import com.histmersion.api.automation.agents.ModelsInfo
import com.histmersion.api.automation.agents.RoleModel
import com.histmersion.api.automation.modelchains.RoleChain
import com.histmersion.api.automation.modelchains.ChainSet
import com.histmersion.api.automation.modelchains.AllowanceSet
import com.histmersion.api.automation.modelchains.AllowanceStatus
import com.histmersion.api.automation.modelchains.Allowance
import com.histmersion.api.automation.agents.DoctorReport
import com.histmersion.api.automation.agents.DoctorCheck
import com.histmersion.api.automation.agents.CheckLevel
import com.histmersion.api.automation.agents.RunRequest
import com.histmersion.api.automation.agents.RunInfo
import com.histmersion.api.automation.agents.Origin
import com.histmersion.api.automation.agents.RunParams
import com.histmersion.api.automation.agents.ModelOverride
import com.histmersion.api.automation.managers.ManagerInfo
import com.histmersion.api.automation.listfilters.RunFilter
import com.histmersion.api.automation.agents.RunDetail
import com.histmersion.api.automation.agents.ApprovalInfo
import com.histmersion.api.automation.listfilters.ApprovalFilter
import com.histmersion.api.automation.agents.DecisionRequest
import com.histmersion.api.automation.agents.ProbeRequest
import com.histmersion.api.automation.agents.ProbeResult
import com.histmersion.api.automation.agents.ProbeAnswer
import com.histmersion.api.automation.agents.Usage
import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import com.histmersion.util.json.RawJson.*
import com.histmersion.util.json.Cursor
import com.histmersion.util.json.RawJson
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.problem.{Problem, Problems}
import com.histmersion.util.problem.Text.{sentence, sentences}

import io.scalaland.chimney.dsl.*
import com.histmersion.domain.KernelTransformers.given

import com.histmersion.PageSize
import com.histmersion.domain.automation.agents.AgentsControllers.{BudgetTokens, BudgetUsd, ModelName, PositiveAmount}
import com.histmersion.domain.automation.approvals.{ApprovalDigestService, ApprovalQuery, Approvals, AutoApprovals}
import com.histmersion.domain.automation.goals.BGoalLinkRow
import com.histmersion.domain.automation.{
  Approval as DomainApproval,
  Goal as DomainGoal,
  Pipeline as DomainPipeline,
  Run as DomainRun
}
import com.histmersion.domain.automation.autopilot.AutopilotService
import com.histmersion.domain.automation.goals.GoalFocusService
import com.histmersion.domain.automation.managers.{DrainService, ManagersControllers, ManagerSupervisor, Zero}
import com.histmersion.domain.automation.scheduler.SchedulerService
import com.histmersion.domain.automation.workflows.InTreeWorkflow
import com.histmersion.server.agents.{AgentDoctor, BuiltinAi, ClaudeCode, CliRuntime, Codex, Opencode, PlanPools}

import com.histmersion.domain.automation.worklists.QueueItemId

import com.histmersion.domain.automation.agents.VerbatimFailure
import com.histmersion.domain.automation.workflows.{ToolName, Workflows}
import hearth.kindlings.optics.syntax.*
import com.histmersion.pluginhost.HostAiHttp

import com.histmersion.util.database.{Transactor, WritePermit}
import com.histmersion.util.data.maintenance.WriteGate
import com.histmersion.api.{Paging, Write}
import com.histmersion.config.*
import com.histmersion.domain.*
import com.histmersion.api.automation.Agents.*
import com.histmersion.api.automation.Goal.Plans.*
import com.histmersion.domain.automation.agents.ModelSettingsRepo
import com.histmersion.api.automation.{Agents, ListFilters, Managers, ModelChains, PlanQuota, RunCompare}
import com.histmersion.api.Api
import com.histmersion.api.automation.Goal
import com.histmersion.domain.automation.goals.GoalService
import com.histmersion.domain.automation.managers.ManagerService
import com.histmersion.domain.automation.goals.FocusService
import com.histmersion.domain.automation.autopilot.AutopilotRowService
import com.histmersion.domain.automation.workflows.AutomationHost
import com.histmersion.domain.automation.worklists.WorkListControllers
import com.histmersion.util.jobs.JobRuns
import com.histmersion.domain.automation.worklists.QueueService
import com.histmersion.util.jobs.Pinning
import com.histmersion.util.jobs.JobStops
import com.histmersion.util.jobs.Workers
import com.histmersion.util.time.Timer
import com.histmersion.util.time.Pause
import com.histmersion.domain.automation.approvals.ApprovalEffects
import com.histmersion.plugin.AiHttp
import com.histmersion.util.plugins.Plugin
import com.histmersion.domain.automation.managers.SweepAcquireItem
import com.histmersion.domain.automation.managers.ManagerContext
import com.histmersion.server.ListQueries
import com.histmersion.api.library.Filter
import com.histmersion.api.library.Facet
import com.histmersion.util.jobs.Job
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.Title
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.util.database.Unused
import com.histmersion.domain.Creator
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.domain.automation.Goal.Linked

/** The ONE implementation of the embedded-agent operations (docs/research-embedded-agents.md): the model check, the
  * probe and (through [[Engine]]) pipeline runs. REST ([[AgentsRoutes]]) and the CLI reach it; it is held as
  * `ServerWiring.agents`.
  *
  * `clientFor` is the seam a test uses to put sttp-ai's scripted model in place of a provider; `planSeams` how the plan
  * pools are read on purpose ([[PlanPools.Seams]]).
  */
@tolerated(LintRule.Direction, "pending G12 (a domain names only lower places)")
final class AgentsControllers(
    site: EngineSite,
    clientFor: LlmClient.Factory,
    val cli: CliRuntime,
    planSeams: PlanPools.Seams
):

  /** A test's factory (sttp-ai's scripted model) over the server's own CLI context. No CLI is started to read a plan
    * pool (a scripted model's test must never spend a real plan on a probe).
    */
  def this(site: EngineSite, clientFor: LlmClient.Factory) =
    this(
      site,
      clientFor,
      CliRuntime(site.config, site.roster, site.userPaths)(using site.stores, site.resources, site.clock, site.jvmHome),
      PlanPools.Seams.Offline
    )

  private def this(site: EngineSite, w: (LlmClient.Factory, CliRuntime)) =
    this(site, w._1, w._2, PlanPools.Seams.Real)

  /** The server's own providers ([[LlmClient.factory]]: the ones registered in the pinned plugin generation — the HTTP
    * ones, the CLI runtimes and any plugin's).
    */
  def this(site: EngineSite) = this(site, AgentsControllers.serverWiring(site))

  /** Read at each use: a config reload switches it (Deps). */
  private def cfg = site.config.agents

  /** The agents' settings now (read at each use). */
  def config: AgentsConfig = cfg

  /** How many sources a goal gathers before its articles are planned (the site's, read at each use). */
  def sourcesToPlan: AgentsControllers.SourcesCount = site.sourcesToPlan

  /** The most panel rounds a run or a manager may ask a review for ([[EngineSite.roundsCap]]). */
  def roundsCap: AgentsControllers.RoundsCap = site.roundsCap
  private val ds = site.ds

  /** The goals: their sub-goals, links, plans and the schedules not moved into a watcher yet. */
  val goals: GoalService =
    GoalService(Transactor(ds), site.clock)

  /** The agent runs and their steps, as the engine's features read them. */
  val runs: RunService = RunService(Transactor(ds))

  /** The process managers, their items and events, as the engine's other features reach them. */
  val managerStore: ManagerService =
    ManagerService(Transactor(ds))

  /** What the focus records of every goal, and its reads over them. */
  val focusStore: FocusService =
    FocusService(Transactor(ds))

  /** The approvals: what runs proposed for a person to decide. */
  val approvalStore: ApprovalService =
    ApprovalService(Transactor(ds), site.clock)

  /** The autopilot's row: its switch, housekeeping times, the scheduler's strategy, the digest's day, the drain. */
  val autopilotRow: AutopilotRowService =
    AutopilotRowService(Transactor(ds))

  /** What the engine asks of the rest of the server (goals, the housekeeping) until the owners offer services. */
  val host: AutomationHost = site.host(this)

  /** The work lists' operations as a person's go: the worklog lines of the engine's services. */
  val workLists: WorkListControllers = site.workLists

  /** The runs' rows, recorded through the jobs area that owns the `jobs` table. */
  val jobRuns: JobRuns = JobRuns(Transactor(ds))

  /** The work lists' kernel (the runs' log lines, the review's tasks). */
  val queues: QueueService = site.queues

  /** How the engine, the managers and their threads keep work on the generation it started on. */
  val pins: Pinning = site.pins

  /** The server's long-running workers, as a restore holds them: each run, tick and renewal is one unit of work. */
  val workers: Workers = site.workers

  /** A person's pause and cancel of the server's long background jobs. */
  val jobStops: JobStops = site.jobStops

  /** The time the managers' tick, the autopilot, the scheduler and the digest decide by. */
  val clock: java.time.Clock = site.clock
  val timer: Timer = site.timer
  val pause: Pause = site.pause

  /** What the daily approval digest also reads the hour on ([[EngineSite.digestClock]]). */
  val digestClock: Option[java.time.Clock] = site.digestClock

  val definitions: AgentDefinitions = cli.definitions
  val tokens: RunTokens = cli.tokens

  /** The subscription pools (also what the CLI clients report their readings to). */
  val pools: PlanPools = PlanPools(ds, cfg, () => cli.trees.codexHome, planSeams)(using site.jvmHome)
  cli.pools = Some(pools)

  /** A `hint-effect` approval a person approves is applied by the managers (read when it happens, so the forward
    * reference to [[managing]] is safe).
    */
  val approvals: Approvals = Approvals(
    approvalStore,
    cfg,
    site.approvalEffects,
    p => managing.applyProposal(p)
  )

  /** What the domains register into the engine: their workflows and agent tools. A registration the engine refuses (two
    * workflows with one identifier, a tool nobody contributes) stops the server here.
    */
  val workflows: Workflows =
    Workflows.of(site.contributions(this)).fold(m => throw IllegalStateException(s"workflows: $m"), identity)

  /** A workflow whose roles the definitions were not told of would run agents nobody may define: refused here. */
  private val unrostered =
    workflows.definitions.flatMap(_.roles).distinct.filterNot(definitions.roster.roles.contains)
  if unrostered.nonEmpty then
    throw IllegalStateException(
      s"workflows: roles the agent definitions do not know: ${unrostered.map(_.wire).mkString(", ")}"
    )

  /** The contributed agent tools, by name. */
  val toolbox: Toolbox = Toolbox(workflows.tools)

  /** The run pool. Constructed here, started by [[start]] (from `Main`, after the OCR pool). */
  val engine: Engine = Engine(ds, cfg, this, workflows)

  /** The process managers' supervisor (started with the pool), nudged whenever a run settles. */
  val managers: ManagerSupervisor = ManagerSupervisor(ds, cfg, this, site.workLists, workflows.managerKinds)
  engine.onSettled(r => managers.settled(r))

  /** The maintenance gate: the operations here that write hold its permit, so a restore waits for them. */
  val maintenance: WriteGate = site.maintenance

  /** The operations on the managers (REST, MCP, CLI). */
  val managing: ManagersControllers = ManagersControllers(ds, cfg, site.config.limits, this, managers, host)

  /** The checked auto approvals the managers' tick runs (article-plan, goal-plan, article-publish). */
  val autoApprovals: AutoApprovals = AutoApprovals(ds, cfg, this)

  /** The autopilot: one switch that lets the managers carry every goal from planned to reviewed. */
  val autopilot: AutopilotService = AutopilotService(ds, cfg, this)

  /** The autopilot's focus: how the goals rank (its pins and priorities are the goals' priorities in the scheduler); it
    * holds nothing since the central scheduler admits the work.
    */
  val focus: GoalFocusService = GoalFocusService(ds, cfg, this)

  /** The central scheduler: which of the managers' pending items start a run, across every job type. */
  val scheduler: SchedulerService = SchedulerService(ds, cfg, this)

  /** The approval digest: everything waiting for a person, a daily worklog line, a group decided at once. */
  val digest: ApprovalDigestService = ApprovalDigestService(ds, cfg, this)

  /** Drain mode: nothing new starts while the runs in flight finish (a deploy). */
  val drain: DrainService = DrainService(ds, cfg, this)

  /** One agent server per database: the engine and the managers start only in the server that holds it (ttl 3 × the
    * managers' tick).
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  val lease: AgentLease =
    AgentLease(ds, AgentLease.TtlSeconds(3 * math.max(5, cfg.managers.tickSeconds.value)), workers = workers)

  /** Start the run pool and the managers — only when agents are enabled, and only once this server holds the agent
    * lease (a second server on the same database waits for it to be free); off, no thread is started and queued or
    * paused runs simply wait. Every start first moves the goal schedules left into their goals' watchers (created
    * paused; idempotent — agents on or off). Returns how many interrupted runs were paused (0 when the lease is held
    * elsewhere).
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def start()(using Creator.New): Int = maintenance.writing:
    val _ = managers.migrateSchedules(java.time.Instant.now(clock))
    if !cfg.enabled.value then 0
    else
      if cfg.runtimes.generate.value then
        generate(GenerateRequest()).left.map(Api.Error(_)) match
          case Right(r) =>
            scribe.info(
              s"agent runtimes generated in ${r.dir}: ${r.files} file(s), ${r.written} changed, ${r.removed} removed"
            )
          case Left(e) => scribe.warn(s"agent runtimes not generated: ${e.problems.sentences.mkString("; ")}")
      managers.ensureDefaults()
      val paused = java.util.concurrent.atomic.AtomicInteger(0)
      // on the renewing thread when the lease comes later: an operation of its own there (no unit, so the threads it
      // starts inherit no epoch)
      Unused(
        lease.start { () =>
          maintenance.writing {
            paused.set(engine.start())
            managers.start()
          }
        },
        Unused.Why.Reported
      )
      paused.get

  // ── the generated runtime trees ────────────────────────────────────────────────────────────────

  /** The MCP tools `/mcp` advertises — what a placeholder may name. A `var` because the tool list is built after the
    * handlers ([[com.histmersion.server.McpTools]] needs them); `Main` attaches it before [[start]]. Until then, the
    * agent tools.
    */
  @volatile private var knownTools: Set[ToolName] = toolbox.names.toSet

  def attachTools(names: Set[ToolName]): Unit = knownTools = names ++ toolbox.names

  /** `POST /api/agents/generate` — works with agents off too: the interactive plugin the research workspace installs is
    * one of the trees.
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  def generate(req: GenerateRequest): Either[Problems, GenerateResult] =
    for
      rts <- req.runtimes
        .map(r => AgentRuntime.parse(AgentRuntime.Wire(r.value)).filter(AgentRuntime.Generated.contains).toRight(r))
        .partitionMap(identity) match
        case (Nil, ok)          => Right(if ok.isEmpty then AgentRuntime.Generated else ok)
        case (first :: more, _) =>
          val known = AgentRuntime.Generated.toVector.map(r => Problem.Raw.of(r.wire))
          def unknown(r: GenerateRequest.Runtimes): Problem =
            Problem.Invalid.Unknown.here(Problem.TypeName.of(AgentRuntime.Wire), Problem.Raw.of(r), known)
          Left(Problems.of(unknown(first), more.map(unknown)*))
      r <- cli.trees
        .generate(knownTools, rts, AgentTrees.out(req.out.map(_.value), site.userPaths))
    yield r

  // ── plan pools ─────────────────────────────────────────────────────────────────────────────────

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def covers(p: PoolId): List[PoolStatus.Covers] = p match
    case PoolId.ClaudePlan  => List(PoolStatus.Covers(s"${ProviderKind.ClaudeCode.wire}:*"))
    case PoolId.ChatgptPlan =>
      PoolStatus.Covers(s"${ProviderKind.Codex.wire}:*") :: Option
        .when(cfg.providers.opencode.chatgptLogin.value)(
          PoolStatus.Covers(s"${ProviderKind.Opencode.wire}:openai/*")
        )
        .toList

  /** `GET /api/agents/quota` — readable with agents off. Nothing is spent and nothing written: every pool as last
    * recorded — the ChatGPT pool as the app-server's last read (a run, the scheduler's pass or schedule, or `agent
    * quota refresh` takes one), the Claude pool from what runs, probes and mods reported.
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  def quota: QuotaInfo =
    val now = PlanQuotaRepo.EpochMillis(clock.millis())
    QuotaInfo(
      pools.statuses(covers, PlanQuota.Now(now.value)),
      picker.allowanceStatuses(now),
      Role.values.toList.filter(picker.fallthrough).map(r => QuotaInfo.Fallthrough(r.wire.value)),
      QuotaInfo.Now(java.time.Instant.ofEpochMilli(now.value).toString),
      picker
        .cooldowns(now)
        .map((m, u) =>
          Cooldown(
            Cooldown.Model(m.value),
            Cooldown.Until(u.toString),
            PlanQuota.Rationale(ModelPicker.CoolingWhy)
          )
        )
    )

  private def poolOf(raw: PoolId.Wire): Either[Problems, PoolId] =
    PoolId
      .parse(raw)
      .toRight(
        Problem.Invalid.Unknown.here(
          Problem.TypeName.of(PoolId.Wire),
          Problem.Raw.of(raw),
          PoolId.values.toVector.map(v => Problem.Raw.of(v.wire))
        )
      )

  /** `PUT /api/agents/quota/{pool}` — the hold switch and the floors. */
  def setPool(pool: PlanQuota.PoolIdText, in: PoolSet): Either[Problems, PoolStatus] =
    maintenance.writing:
      setPoolHeld(pool, in)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def setPoolHeld(pool: PlanQuota.PoolIdText, in: PoolSet)(using
      WritePermit
  ): Either[Problems, PoolStatus] =
    for
      p <- poolOf(PoolId.Wire(pool.value))
      f <- in.floors.map(_.value.trim) match
        case Some("") => Right(Some(None))
        case Some(t)  =>
          api.automation.planquota.Floors
            .parse(api.automation.planquota.Floors.Wire(t))
            .map(fs => Some(Some(fs.text)))
        case None => Right(None)
      _ = in.hold.foreach(h => pools.hold(p, PlanQuotaRepo.Pool.Held(h.hold)))
      _ = f.foreach(x => pools.setFloors(p, x.map(w => PlanQuotaRepo.Pool.Floors(w.value))))
      st <- pools
        .statuses(covers)
        .find(_.pool == p.wire)
        .toRight(Problem.NotFound.Entity(Problem.TypeName.of(PoolId.Wire), Problem.Raw.of(p.wire)))
    yield st

  /** `PUT /api/agents/quota/fallthrough/{role}`. */
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  def setFallthrough(role: Role.Wire, in: FallthroughSet): Either[Problems, QuotaInfo] =
    maintenance.writing:
      roleOf(role).map { r =>
        Transactor(ds).write(
          PlanQuotaRepo.setFallthrough(ModelSettingsRepo.ChainRole(r.wire.value), in.fallthrough.fallthrough)
        )
        quota
      }

  /** `POST /api/agents/quota/refresh` — a fresh reading of one pool (None: every pool) now, whatever its age: the
    * ChatGPT plan from the app-server (free), the Claude plan from its probe (one minimal `claude -p` turn) unless
    * `refresh = off`. The login is checked again first; a pool without one is not read.
    */
  def refreshQuota(in: QuotaRefresh): Either[Problems, QuotaRefreshed] =
    maintenance.writing:
      refreshQuotaHeld(in)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def refreshQuotaHeld(
      in: QuotaRefresh
  )(using WritePermit): Either[Problems, QuotaRefreshed] =
    in.pool
      .map(_.value.trim)
      .filter(_.nonEmpty)
      .map(t => poolOf(PoolId.Wire(t)).map(List(_)))
      .getOrElse(Right(PoolId.values.toList))
      .map { ps =>
        val cooled = picker.cooldowns().map(_._1)
        val done =
          ps.map(p => p -> pools.refreshPool(p, RefreshTrigger.Command, force = PlanPools.Force(true)))
        val after = pools.statuses(covers).map(st => st.pool -> st).toMap
        // a model parked after its plan's limit comes back as soon as a reading taken now says so (#1827)
        val still = picker.cooldowns().map(_._1).toSet
        QuotaRefreshed(
          done.flatMap { (p, r) =>
            after
              .get(p.wire)
              .map(st =>
                r match
                  case Right(x) =>
                    PoolRefreshed(
                      p.wire,
                      (if x.ok.value then PoolRefreshed.Refreshed.Refreshed
                       else PoolRefreshed.Refreshed.Unchanged),
                      PoolRefreshed.Detail(x.text.value),
                      st
                    )
                  case Left(why) =>
                    PoolRefreshed(
                      p.wire,
                      PoolRefreshed.Refreshed.Unchanged,
                      PoolRefreshed.Detail(s"not read: $why"),
                      st
                    )
              )
          },
          cooled.filterNot(still).map(m => QuotaRefreshed.Lifted(m.value))
        )
      }

  /** `POST /api/agents/quota/claude` — a mod's report, answered with go on or stop. */
  def guard(r: ModReport): GuardAnswer = maintenance.writing(pools.guard(r))

  /** Stop the managers and the pool (tests; the server process just exits). */
  def stop(): Unit =
    managers.stop()
    engine.stop()
    lease.stop()

  /** A config reload swapped the database and this server holds the agent lease on the new one
    * (docs/research-plugins.md §3.6): do there what a start does — the goal schedules moved, the default managers made,
    * interrupted runs paused and queued ones enqueued (the engine and the managers keep their threads; their next unit
    * of work runs on the new database).
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def adoptDatabase()(using Creator.New): Unit = maintenance.writing:
    if cfg.enabled.value then
      val _ = managers.migrateSchedules(java.time.Instant.now(clock))
      managers.ensureDefaults()
      val paused = engine.start()
      managers.start()
      scribe.info(s"agents: running on the new database ($paused interrupted run(s) paused there)")

  /** Off unless `agents.enabled`: every agent operation but the read-only model listing refuses. */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def enabled: Either[Problems, Unit] =
    if cfg.enabled.value then Right(())
    else
      Left(
        Problem.Refused
          .Disabled(
            Problem.Refused.Feature("the embedded agent runtime"),
            Problem.SettingKey("agents.enabled"),
            Some(Problem.SettingKey("HISTMERSION_AGENTS_ENABLED")),
            None
          )
      )

  /** The price table, parsed once per call (config is immutable; parsing is microseconds): every entry that does not
    * read is a problem of its own.
    */
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def prices: Either[Problems, Map[ModelRef.Model, Price]] =
    Agents.Prices
      .parse(Agents.Prices.Wire(cfg.prices.value))
      .left
      .map(_.at(Problem.Field("agents.prices")))

  /** A model that can run: on a plan pool or PRICED (an unpriced metered model is refused, never treated as free), and
    * with a client its provider can build (a hosted provider needs its key; `claude-code` a loopback server).
    */
  def resolve(m: ModelRef): Either[Problems, (LlmClient, api.automation.agents.Billing)] =
    for
      ps <- prices
      b <- Agents.Prices.billing(ps, m, pools.poolOf(m))
      c <- clientFor(cfg, m)
    yield (c, b)

  /** The names plugin AI providers are registered under in the pinned generation — what a `provider:model` may name
    * besides the host's own (docs/research-plugins.md §22).
    */
  /** The client plugin AI providers' doctor checks and model listings go through. */
  private val aiHttp: AiHttp = HostAiHttp()

  def knownProviders: Set[Plugin.Id] = BuiltinAi.known(site.aiProviders())

  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def knownPluginNames: Set[ProviderKind.Plugin.Name] =
    knownProviders.map(id => ProviderKind.Plugin.Name(id.value))

  /** The model chains and allowances in effect, and the choice before every LLM call. */
  val picker: ModelPicker = ModelPicker(ds, cfg, resolve, pools, () => knownPluginNames)(using clock)

  /** A role's chain can run at all: at least one of its models is on a plan or priced, and buildable (allowances are
    * not looked at — a run whose models are all spent queues and pauses until a window frees).
    */
  def runnable(role: Role, overrideRef: Option[ModelName]): Either[Problems, Unit] =
    picker.chainFor(role, overrideRef).flatMap { chain =>
      val tried = chain.map(m => m -> resolve(m))
      if tried.exists(_._2.isRight) then Right(())
      else
        Left(
          Problem.Run.NoModel(
            Problem.Run.Role.of(role.wire),
            Problem.Run.Shortfall.Unusable,
            tried.collect { case (m, Left(w)) =>
              Problem.Run.PassedOver(Problem.Run.Model.of(m.wire), w.toNonEmpty)
            }.toVector
          )
        )
    }

  /** `GET /api/agents/models` — each role's chain, the model it would use now, and every allowance's use per window.
    * Sends nothing to a provider: clients are constructed, spends summed.
    */
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  def models: ModelsInfo = models(PlanQuotaRepo.EpochMillis(clock.millis()))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  def models(now: PlanQuotaRepo.EpochMillis): ModelsInfo =
    val chains = picker.roleChains(now)
    val roles = chains.map { c =>
      val shown = c.active.map(_.value).orElse(c.models.headOption.map(_.model.value))
      val entry = c.models.find(e => shown.contains(e.model.value))
      RoleModel(
        Role.Wire(c.role.value),
        shown.map(RoleModel.Model(_)),
        ready = (if c.active.isDefined then RoleModel.Ready.Ready else RoleModel.Ready.Unready),
        if c.active.isDefined then Nil
        else if c.problems.nonEmpty then c.problems
        else
          c.models.flatMap(e =>
            NonEmptyVector.from(e.problems.toVector).map(Problem.Run.PassedOver(Problem.Run.Model.of(e.model), _))
          )
      )
    }
    // a mode that is no mode is treated as manual: said, with the modes there are
    val modes = List(
      "status-change" -> cfg.approvals.statusChange,
      "edges" -> cfg.approvals.edges,
      "article-publish" -> cfg.approvals.articlePublish
    ).collect {
      case (k, v) if ApprovalMode.parse(ApprovalMode.Wire(v.value)).isEmpty =>
        Problem.Config.Setting(
          Problem.SettingKey(s"agents.approvals.$k"),
          Problem.Config.Fault.Defaulted(
            Problem.Raw.of(v),
            ApprovalMode.values.toVector.map(m => Problem.Raw.of(m.wire)),
            Problem.Raw.of(ApprovalMode.Manual.wire)
          )
        )
    }
    val problems = prices.left.toOption.toList.flatMap(_.toVector) ++ modes ++ picker.allowances._2 ++
      Option.when(!cfg.enabled.value)(
        Problem.Refused.Disabled(
          Problem.Refused.Feature("embedded agents"),
          Problem.SettingKey("agents.enabled"),
          None,
          None
        )
      )
    ModelsInfo(
      (if cfg.enabled.value then ModelsInfo.Enabled.Enabled else ModelsInfo.Enabled.Disabled),
      roles,
      Pipeline.values.toList.map(p => ModelsInfo.Pipelines(p.wire.value)),
      ModelsInfo.MaxConcurrentRuns(cfg.maxConcurrentRuns.value),
      problems,
      chains,
      picker.allowanceStatuses(now),
      ModelsInfo.Now(java.time.Instant.ofEpochMilli(now.value).toString)
    )

  // ── chains and allowances: saved over config ───────────────────────────────────────────────────

  private def roleOf(raw: Role.Wire): Either[Problems, Role] =
    Role
      .parse(raw)
      .toRight(
        Problem.Invalid.Unknown.here(
          Problem.TypeName.of(Role.Wire),
          Problem.Raw.of(raw),
          Role.values.toVector.map(v => Problem.Raw.of(v.wire))
        )
      )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def chainOf(role: Role): Either[Problems, RoleChain] =
    picker
      .roleChains(PlanQuotaRepo.EpochMillis(clock.millis()))
      .find(_.role.value == role.wire.value)
      .toRight(Problem.NotFound.Entity(Problem.TypeName.of(Role.Wire), Problem.Raw.of(role.wire)))

  /** `PUT /api/agents/models/{role}` — the role's chain, saved over `agents.roles.<role>`. Every model must be a
    * `provider:model`; one that is not priced or buildable yet is accepted and shown as not ready (a price or key may
    * come next). Works with agents off.
    */
  def setChain(role: Role.Wire, in: ChainSet): Either[Problems, RoleChain] =
    maintenance.writing(setChainHeld(role, in))

  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def setChainHeld(role: Role.Wire, in: ChainSet)(using
      WritePermit
  ): Either[Problems, RoleChain] =
    for
      r <- roleOf(role)
      ms <- ModelChains
        .parseModels(in.models.map(m => ModelRef.Model.Spec(m.value)), knownPluginNames)
      _ <- Either.cond(
        ms.nonEmpty,
        (),
        Problem.Invalid.Broken.here(Problem.Invalid.Rule.ChainGiven)
      )
      _ = Transactor(ds).write(ModelSettingsRepo.setChain(ModelSettingsRepo.ChainRole(r.wire.value), ms.map(_.wire)))
      c <- chainOf(r)
    yield c

  /** `DELETE /api/agents/models/{role}` — back to `agents.roles.<role>`. */
  def resetChain(role: Role.Wire): Either[Problems, RoleChain] = maintenance.writing(resetChainHeld(role))

  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def resetChainHeld(role: Role.Wire)(using WritePermit): Either[Problems, RoleChain] =
    for
      r <- roleOf(role)
      _ = Transactor(ds).write(ModelSettingsRepo.removeChain(ModelSettingsRepo.ChainRole(r.wire.value)))
      c <- chainOf(r)
    yield c

  /** `PUT /api/agents/allowances` — one model's or provider's limits and reserve, saved over config. */
  def setAllowance(in: AllowanceSet): Either[Problems, AllowanceStatus] =
    maintenance.writing(setAllowanceHeld(in))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def setAllowanceHeld(in: AllowanceSet)(using
      WritePermit
  ): Either[Problems, AllowanceStatus] =
    for
      t <- api.automation.modelchains.Aim
        .parse(api.automation.modelchains.Aim.Spec(in.target.value), knownPluginNames)
      ls <- in.limits.map(api.automation.modelchains.Limit.fromSpec).partitionMap(identity) match
        case (Nil, ok)          => Right(ok)
        case (first :: more, _) => Left(Problems.of(first, more*))
      a <- Allowance.of(t, ls, in.reservePct)
      _ = Transactor(ds).write(
        ModelSettingsRepo.setAllowance(
          ModelSettingsRepo.Saved.Target(t.wire.value),
          a.limits.map(_.spec),
          ModelSettingsRepo.Saved.ReservePct(a.reservePct.value)
        )
      )
      st <- picker
        .allowanceStatuses(PlanQuotaRepo.EpochMillis(clock.millis()))
        .find(_.target.value == t.wire.value)
        .toRight(
          Problem.NotFound.Entity(Problem.TypeName.of(api.automation.modelchains.Aim.Wire), Problem.Raw.of(t.wire))
        )
    yield st

  /** `DELETE /api/agents/allowances?target=…` — the saved allowance goes; config's (if any) applies again. */
  def removeAllowance(target: AllowanceSet.Target): Either[Problems, Goal.Plans.Removed] =
    maintenance.writing(removeAllowanceHeld(target))

  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def removeAllowanceHeld(target: AllowanceSet.Target)(using
      WritePermit
  ): Either[Problems, Goal.Plans.Removed] =
    api.automation.modelchains.Aim
      .parse(api.automation.modelchains.Aim.Spec(target.value), knownPluginNames)
      .map(t =>
        Goal.Plans.Removed(
          (if Transactor(ds).write(ModelSettingsRepo.removeAllowance(ModelSettingsRepo.Saved.Target(t.wire.value))) then
             Goal.Plans.Removed.Value.Removed
           else Goal.Plans.Removed.Value.Kept)
        )
      )

  /** `GET /api/agents/doctor` — every provider checked without spending anything. */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  def doctor(offline: AgentsControllers.Offline): DoctorReport =
    val r =
      AgentDoctor(
        site.config,
        picker,
        resolve(_),
        registry = Some(site.aiProviders().map((k, v) => AgentDoctor.RegistryKey(k.value) -> v)),
        aiHttp = aiHttp,
        paths = site.userPaths
      )
        .report(online = (if !offline.value then DoctorReport.Online.Online else DoctorReport.Online.Offline))
    val held = lease.status match
      case Some((o, u, false, true)) =>
        DoctorCheck(
          DoctorCheck.Name("agent lease"),
          CheckLevel.Ok,
          DoctorCheck.Detail(s"held by this server ($o) until $u")
        )
      case Some((o, u, false, false)) =>
        DoctorCheck(
          DoctorCheck.Name("agent lease"),
          CheckLevel.Warn,
          DoctorCheck.Detail(
            s"held by another server ($o) until $u: this one runs no agents, schedules or managers on this database"
          )
        )
      case Some((o, u, true, _)) =>
        DoctorCheck(
          DoctorCheck.Name("agent lease"),
          CheckLevel.Warn,
          DoctorCheck.Detail(s"expired ($o until $u): the next server to start takes it")
        )
      case None if cfg.enabled.value =>
        DoctorCheck(
          DoctorCheck.Name("agent lease"),
          CheckLevel.Warn,
          DoctorCheck.Detail("not held: the agents have not started")
        )
      case None =>
        DoctorCheck(DoctorCheck.Name("agent lease"), CheckLevel.Ok, DoctorCheck.Detail("not held (agents off)"))
    r.modify(_.checks).using(_ :+ held)

  // ── runs ───────────────────────────────────────────────────────────────────────────────────────

  /** `POST /api/agents/runs` — validated up front (pipeline, target, model, prices, budgets) so a mistake is a 400 now,
    * not a failed run later; then queued.
    */
  def startRun(req: RunRequest)(using Creator.New): Either[Api.Error, RunInfo] = startRunAs(req, Origin.Person, None)

  /** [[startRun]] for a schedule or another run: `parent` is the run that starts this one (its goal and model carry
    * over when the request names none).
    */
  def startRunAs(req: RunRequest, origin: Origin, parent: Option[RunInfo])(using
      Creator.New
  ): Either[Api.Error, RunInfo] =
    startRunWith(req, origin, parent, identity)

  /** [[startRunAs]] with the options a request does not carry set by `tweak` (a hint-effect run's hint). */
  def startRunWith(
      req: RunRequest,
      origin: Origin,
      parent: Option[RunInfo],
      tweak: RunParams => RunParams
  )(using Creator.New): Either[Api.Error, RunInfo] =
    maintenance.guard(WriteGate.OperationName("start_run"))(startRunHeld(req, origin, parent, tweak))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def startRunHeld(
      req: RunRequest,
      origin: Origin,
      parent: Option[RunInfo],
      tweak: RunParams => RunParams
  )(using WritePermit)(using Creator.New): Either[Api.Error, RunInfo] =
    prepare(req, parent).map { pr =>
      val id = jobRuns.create(
        RunService.row(
          pr.pipeline,
          pr.target,
          pr.model,
          BigDecimal(pr.usd.value),
          pr.tokens,
          tweak(pr.params),
          req.acquireItem.map(i => SweepAcquireItem.Item(i.value)),
          pr.goal,
          parent.map(p => DomainRun.Id.assume(p.id.value)),
          origin,
          dryRun = pr.dryRun
        )
      )
      val run = runs.get(id).get
      engine.submit(DomainRun.Id.assume(run.id.value))
      run
    }

  /** A run request checked and resolved, ready to be created (a manager creates it inside its own transaction,
    * [[com.histmersion.util.jobs.JobRuns.createIn]], and submits it after the commit).
    */
  final case class Prepared(
      pipeline: Pipeline,
      target: AgentsControllers.Target,
      model: Option[ModelName],
      usd: BudgetUsd,
      tokens: BudgetTokens,
      params: RunParams,
      goal: Option[DomainGoal.Slug],
      dryRun: RunService.DryRun
  )

  /** Everything [[startRunAs]] checks before it queues a run — pipeline, target, models, options, goal, budgets —
    * without creating it. `creating`: the goal the caller creates in the same transaction as the run (a new research
    * area); a goal pipeline's target is that goal, which no other connection sees yet.
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  def prepare(
      req: RunRequest,
      parent: Option[RunInfo],
      creating: Option[DomainGoal.Slug] = None
  ): Either[Api.Error, Prepared] =
    for
      _ <- enabled.left.map(Api.Error(_))
      p <- Pipeline
        .parse(Pipeline.Wire(req.pipeline.value))
        .toRight(
          Api.Error(
            Problem.Invalid.Unknown.here(
              Problem.TypeName.of(Pipeline.Wire),
              Problem.Raw.of(req.pipeline),
              Pipeline.values.toVector.map(v => Problem.Raw.of(v.wire))
            )
          )
        )
      target <- creating.filter(_ => p.targetKind == TargetKind.Goal) match
        case Some(g) => Right(AgentsControllers.Target(g.value))
        case None    => targetOf(p, AgentsControllers.Target(req.target.value))
      over <- overrides(p, req.modelFor)
      // every role the pipeline uses must have a chain with a priced model it can build, NOW — its
      // own --model-for when it has one, else --model, else its chain
      _ <- p.roles.foldLeft[Either[Api.Error, Unit]](Right(())) { (acc, role) =>
        acc.flatMap(_ =>
          runnable(role, over.get(role).orElse(req.model.map(m => ModelName(m.value)))).left
            .map(e => Api.Error(e))
        )
      }
      // and an override for a role the pipeline only reaches through a chained run (compile-article's
      // review) is checked the same way
      _ <- over.toList.filterNot((r, _) => p.roles.contains(r)).foldLeft[Either[Api.Error, Unit]](Right(())) {
        case (acc, (role, ref)) =>
          acc.flatMap(_ => runnable(role, Some(ref)).left.map(e => Api.Error(e)))
      }
      _ <- host.runOptions(
        p,
        req,
        ManagerContext.ItemTarget(target.value),
        AutomationHost.RunOptionsRoundsCap(roundsCap.value)
      )
      goal <- goalOf(p, target, req.goal.orElse(parent.flatMap(_.goal)).map(_.value))
      usd <- positive(
        PositiveAmount(
          req.budgetUsd.map(_.value).orElse(goal.flatMap(goalBudget).map(_.value)).getOrElse(cfg.budgets.runUsd.value)
        ),
        "budget-usd"
      ).left.map(Api.Error(_))
      tok <- positive(
        PositiveAmount(
          req.budgetTokens
            .map(_.value)
            .getOrElse(cfg.budgets.runTokensFor(DomainPipeline.Wire(p.wire.value)).value)
            .toDouble
        ),
        "budget-tokens"
      ).left.map(Api.Error(_))
    yield
      val clean = (xs: List[String]) => Option(xs.map(_.trim).filter(_.nonEmpty).distinct).filter(_.nonEmpty)
      val params = RunParams(
        fix = req.fix.filter(_.fix),
        rounds = req.rounds,
        title = req.title.map(_.value.trim).filter(_.nonEmpty).map(RunRequest.Title(_)),
        kind = req.kind.map(_.value.trim.toLowerCase).filter(_.nonEmpty).map(RunRequest.Kind(_)),
        query = req.query.map(_.value.trim).filter(_.nonEmpty).map(RunRequest.Query(_)),
        topics = clean(req.topics.map(_.value)).map(_.map(RunRequest.Topics(_))),
        tags = clean(req.tags.map(_.value)).map(_.map(RunRequest.Tags(_))),
        modelFor = Option.when(over.nonEmpty)(
          over.toList.sortBy(_._1.ordinal).map((r, m) => ModelOverride(r.wire, ModelOverride.Model(m.value)))
        )
      )
      // a run started by a dry run is one too (nothing it starts may write)
      val dry = req.dryRun.exists(_.dryRun) || parent.exists(_.dryRun.dryRun)
      Prepared(
        p,
        target,
        req.model.map(_.value.trim).filter(_.nonEmpty).map(ModelName(_)),
        BudgetUsd(usd.value),
        BudgetTokens(tok.value.toLong),
        params,
        goal,
        RunService.DryRun(dry)
      )

  /** `--model-for role=provider:model`, checked before the run is queued: a role the pipeline uses, once, with a model
    * ref (or `a > b` chain) that parses. Whether that model can run is checked with the rest of the roles (the
    * readiness `models set` shows).
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def overrides(p: Pipeline, asked: List[ModelOverride]): Either[Api.Error, Map[Role, ModelName]] =
    val roles = host.runRoles(p)
    asked.foldLeft[Either[Api.Error, Map[Role, ModelName]]](Right(Map.empty)) { (acc, o) =>
      acc.flatMap { m =>
        for
          r <- Role
            .parse(o.role)
            .toRight(
              Api.Error(
                Problem.Invalid.Unknown(
                  Problem.TypeName.of(Role.Wire),
                  Problem.Raw.of(o.role),
                  Role.values.toVector.map(v => Problem.Raw.of(v.wire)),
                  Vector(Problem.Field("--model-for"))
                )
              )
            )
          _ <- Either.cond(
            roles.contains(r),
            (),
            Api.Error(
              Problem.Invalid.Broken(
                Problem.Invalid.Rule.RoleUsed(
                  Problem.Invalid.RoleOwner.Pipeline,
                  Problem.Raw.of(p.wire),
                  Problem.Raw.of(r.wire),
                  roles.toVector.map(v => Problem.Raw.of(v.wire))
                ),
                Vector(Problem.Field("--model-for"))
              )
            )
          )
          _ <- Either.cond(
            !m.contains(r),
            (),
            Api.Error(
              Problem.Invalid
                .Repeated(Problem.TypeName.of(Role.Wire), Problem.Raw.of(r.wire), Vector(Problem.Field("--model-for")))
            )
          )
          _ <- ModelChains
            .parseChain(ModelChains.Chain.Spec(o.model.value), knownPluginNames)
            .left
            .map(e => Api.Error(e.at(Problem.Field(s"--model-for ${r.wire}"))))
        yield m + (r -> ModelName(o.model.value.trim))
      }
    }

  /** The target as the pipeline names it (its workflow's domain resolves it), or a manager. */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def targetOf(p: Pipeline, raw: AgentsControllers.Target): Either[Api.Error, AgentsControllers.Target] =
    host
      .runTarget(p, AutomationHost.RunTargetRaw(raw.value))
      .map(_.map(t => AgentsControllers.Target(t.value)))
      .getOrElse(
        managerStore
          .get(ManagerInfo.Id(raw.value.trim))
          .map(m => AgentsControllers.Target(m.id.value))
          .toRight(
            Api.Error(
              Problem.NotFound.Entity(Problem.TypeName.of(ManagerInfo.Id), Problem.Raw.of(raw)),
              Some(Api.Error.Code(Write.CodeNotFound))
            )
          )
      )

  /** The goal a run works for: the target of a goal pipeline, else the one the request names (which must exist).
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def goalOf(
      p: Pipeline,
      target: AgentsControllers.Target,
      named: Option[String]
  ): Either[Api.Error, Option[DomainGoal.Slug]] =
    def slug(raw: String): Either[Api.Error, DomainGoal.Slug] =
      DomainGoal.Slug
        .either(raw)
        .left
        .map(_ =>
          Api.Error(
            Problem.NotFound.Entity(Problem.TypeName.of(Goal.Slug), Problem.Raw(s"$raw")),
            Some(Api.Error.Code(Write.CodeNotFound))
          )
        )
    if p.targetKind == TargetKind.Goal then slug(target.value).map(Some(_))
    else
      named.map(_.trim).filter(_.nonEmpty) match
        case None    => Right(None)
        case Some(g) => slug(g).flatMap(s => host.goal(s).map(_ => Some(s)))

  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def goalBudget(goal: DomainGoal.Slug): Option[BudgetUsd] =
    goals.planAndBudget(goal).flatMap(_._2).map(b => BudgetUsd(b.toDouble))

  /** Budgets are stored to the micro-dollar (numeric(12,6)): anything smaller would round to 0. */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def positive(v: PositiveAmount, what: String): Either[Problems, PositiveAmount] =
    if v.value >= 0.000001 then Right(v)
    else
      Left(
        Problem.Invalid.OutOfRange(
          Problem.TypeName.of(PositiveAmount),
          Problem.Raw.of(v),
          Problem.Invalid.Bounds(Some(Problem.Raw("0.000001")), None),
          Vector(Problem.Field(what))
        )
      )

  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def notFound(message: Problem): Api.Error =
    Api.Error(message, Some(Api.Error.Code(Write.CodeNotFound)))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def searchPage: PageSize = PageSize.applyUnsafe(math.max(1, site.config.limits.search.value))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  def runs(
      status: Option[RunQuery.Status],
      limit: Option[PageSize],
      goal: Option[DomainGoal.Slug] = None
  ): Either[Problems, List[RunInfo]] =
    status.map(st => RunQuery.Status(st.value.trim)).filter(_.value.nonEmpty) match
      case Some(st) if RunState.parse(RunState.Wire(st.value)).isEmpty =>
        Left(
          Problem.Invalid.Unknown.here(
            Problem.TypeName.of(RunQuery.Status),
            Problem.Raw.of(st),
            RunState.values.toVector.map(v => Problem.Raw.of(v.wire))
          )
        )
      case st => Right(runs.list(st, RunQuery.Limit(site.config.limits.page(limit, searchPage).value), goal).toList)

  /** `GET /api/agents/runs` — one page, newest first ([[Paging]]), with the per-state counts of the runs (of `goal`,
    * when given).
    */
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  def runsPage(
      status: Option[RunQuery.Status],
      limit: Option[PageSize],
      goal: Option[DomainGoal.Slug] = None,
      before: Option[Paging.Cursor] = None,
      upTo: Option[Paging.Cursor] = None
  ): Either[Api.Error, (List[RunInfo], Paging.Page)] =
    runsPage(
      RunFilter(
        status = status.toList.map(st => RunFilter.Status(st.value)),
        goal = goal.map(g => Goal.Slug(g.value))
      ),
      limit,
      before,
      upTo
    )

  /** `GET /api/agents/runs` filtered ([[ListFilters.RunFilter]]): one page, newest first, with the per-state counts and
    * the facet counts under the same filter.
    */
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  def runsPage(
      f: RunFilter,
      limit: Option[PageSize],
      before: Option[Paging.Cursor],
      upTo: Option[Paging.Cursor]
  ): Either[Api.Error, (List[RunInfo], Paging.Page)] =
    for
      q <- ListQueries.runs(f, java.time.Instant.now(clock))
      page <- runs
        .page(
          q,
          RunQuery.Limit(site.config.limits.page(limit, searchPage).value),
          cursor(before).map(c => AgentRepo.PageCursor(c.value)),
          cursor(upTo).map(c => RunQuery.UpTo(c.value))
        )
        .left
        .map(p => Api.Error(p, Some(Api.Error.Code(Write.CodeNotFound))))
    yield
      val (rows, more) = page
      val (counts, facets) = runs.runFacets(q)
      (
        rows.toList,
        Paging.Page.filtered(
          counts.map((state, n) => (Paging.Page.CountState(state.value), Paging.Count(n.value))),
          q.status.map(st => Paging.Page.CountState(st.value)),
          Option.when(more)(Filter.Last(rows.last.id.value)),
          facets.map((name, values) =>
            (
              Facet.Name(name),
              values.map((v, n) => (Facet.Value(v), Facet.Count(n.value)))
            )
          )
        )
      )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def cursor(c: Option[Paging.Cursor]): Option[Paging.Cursor] =
    c.map(x => Paging.Cursor(x.value.trim)).filter(_.value.nonEmpty)

  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  def run(id: DomainRun.Id): Either[Api.Error, RunDetail] =
    runs
      .get(id)
      .toRight(notFound(Problem.NotFound.Entity(Problem.TypeName.of(DomainRun.Id), Problem.Raw(s"$id"))))
      .map(r =>
        RunDetail(
          r,
          runs.steps(Job.Id.assume(id.value), AgentRepo.OutputChars(cfg.trace.maxToolResultChars.value)),
          runs.messages(Job.Id.assume(id.value))
        )
      )

  /** `GET /api/agents/compare?id=…` (#992) — runs of one pipeline on one target side by side, from their recorded steps
    * (full outputs, not the display cut). How each configured model is paid for is named from the server's prices and
    * plan pools.
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  @tolerated(LintRule.G44PlainDef, "pending G1 (the parameter takes the newtype, not its raw value)")
  def compare(ids: List[DomainRun.Id]): Either[Api.Error, RunCompare.Comparison] =
    for
      wanted <- AgentsControllers.runIds(ids.map(_.value))
      runs <- wanted.foldLeft[Either[Api.Error, List[RunDetail]]](Right(Nil)) { (acc, id) =>
        acc.flatMap(rs =>
          runs
            .get(id)
            .toRight(notFound(Problem.NotFound.Entity(Problem.TypeName.of(DomainRun.Id), Problem.Raw(s"$id"))))
            .map(r => rs :+ RunDetail(r, runs.steps(Job.Id.assume(id.value), AgentRepo.OutputChars(Int.MaxValue)), Nil))
        )
      }
      compared = runs.map(CompareRunsViews.run)
      // what the runs' workflow produced is compared as its owner says
      outputs = compared.headOption
        .flatMap(r => workflows.parse(r.run.pipeline.value))
        .fold(OutputComparison.none)(_.outputs)
      cmp <- CompareRuns.compare(compared, billingOf, outputs).left.map(p => Api.Error(p))
    yield CompareRunsViews.comparison(cmp)

  /** How a configured model is paid for, as `agent models` words it (None: it cannot be read). */
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def billingOf(ref: CompareRuns.Step.Model): Option[CompareRuns.StepSide.Billing] =
    ModelRef
      .parse(ModelRef.Wire(ref.value), knownPluginNames)
      .toOption
      .flatMap(m => prices.toOption.flatMap(ps => Agents.Prices.billing(ps, m, pools.poolOf(m)).toOption))
      .map(b => CompareRuns.StepSide.Billing(b.describe))

  def control(
      id: DomainRun.Id,
      action: Action,
      budgetUsd: Option[BudgetUsd],
      budgetTokens: Option[BudgetTokens]
  )(using Creator.New): Either[Api.Error, RunInfo] =
    maintenance.guard(WriteGate.OperationName("control_run"))(controlHeld(id, action, budgetUsd, budgetTokens))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def controlHeld(
      id: DomainRun.Id,
      action: Action,
      budgetUsd: Option[BudgetUsd],
      budgetTokens: Option[BudgetTokens]
  )(using WritePermit)(using Creator.New): Either[Api.Error, RunInfo] =
    action.value.trim.toLowerCase match
      case "pause"  => engine.pause(id)
      case "resume" => enabled.left.map(Api.Error(_)).flatMap(_ => engine.resume(id, budgetUsd, budgetTokens))
      case "cancel" => engine.cancel(id)
      case other    =>
        Left(
          Api.Error(
            Problem.Invalid.Unknown.here(
              Problem.TypeName.of(Agents.Action),
              Problem.Raw(other),
              Vector(Problem.Raw("pause"), Problem.Raw("resume"), Problem.Raw("cancel"))
            )
          )
        )

  // ── approvals ──────────────────────────────────────────────────────────────────────────────────

  /** `GET /api/agents/approvals` — readable whether or not agents are on (a person can still decide what an earlier run
    * proposed).
    */
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  def approvalsList(
      state: Option[ApprovalQuery.State],
      limit: Option[PageSize]
  ): Either[Problems, List[ApprovalInfo]] =
    approvals.list(
      state,
      limit.map(l => ApprovalQuery.Limit(l.value)),
      ApprovalQuery.Limit(site.config.limits.page(limit, searchPage).value)
    )

  /** One page of [[approvalsList]] ([[Paging]]), with the per-state counts of every approval. */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def approvalsPage(
      state: Option[ApprovalQuery.State],
      limit: Option[PageSize],
      before: Option[Paging.Cursor] = None,
      upTo: Option[Paging.Cursor] = None
  ): Either[Api.Error, (List[ApprovalInfo], Paging.Page)] =
    approvalsPage(
      ApprovalFilter(state = state.map(st => ApprovalFilter.State(st.value))),
      limit,
      before,
      upTo
    )

  /** `GET /api/agents/approvals` filtered ([[ListFilters.ApprovalFilter]]): one page, with the per-state and facet
    * counts under the same filter.
    */
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  def approvalsPage(
      f: ApprovalFilter,
      limit: Option[PageSize],
      before: Option[Paging.Cursor],
      upTo: Option[Paging.Cursor]
  ): Either[Api.Error, (List[ApprovalInfo], Paging.Page)] =
    approvals.page(
      f,
      ApprovalQuery.Limit(site.config.limits.page(limit, searchPage).value),
      cursor(before).map(c => ApprovalQuery.Cursor(c.value)),
      cursor(upTo).map(c => ApprovalQuery.UpTo(c.value))
    )

  /** `POST /api/agents/approvals/{id}/{approve|reject}`. Deciding works with agents off too: it only applies a change a
    * person accepts, through the ordinary patch.
    */
  def decide(
      id: DomainApproval.Id,
      decision: DomainApproval.Outcome,
      req: DecisionRequest
  )(using Creator.New): Either[Api.Error, ApprovalInfo] =
    maintenance.guard(WriteGate.OperationName("decide_approval"))(decideHeld(id, decision, req))

  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def decideHeld(
      id: DomainApproval.Id,
      decision: DomainApproval.Outcome,
      req: DecisionRequest
  )(using WritePermit)(using Creator.New): Either[Api.Error, ApprovalInfo] =
    approvals.decide(id, decision, req.note.map(n => DomainApproval.Note(n.value))).map { a =>
      // a blocking approval: the run waiting on it goes back to the queue (it applies the decision)
      if a.approvalKind.exists(_.blocking.blocking) then
        a.runId.foreach(r => Unused(engine.wake(DomainRun.Id.assume(r.value)), Unused.Why.Idempotent))
      // an approved plan of articles: its seeding manager gets one compile item per article (the item
      // held for it is settled by the next tick, which the nudge brings forward)
      if a.approvalKind.contains(ApprovalKind.ArticlePlan) then { Unused(managers.applyPlan(a), Unused.Why.Reported) }
      if a.approvalKind.exists(_.aboutSubject) then managers.nudge()
      a
    }

  // ── goals: view, links, schedules (P3) ─────────────────────────────────────────────────────────

  /** `GET /api/goals/{slug}/view` — readable whether or not agents are on. */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  def goalView(slug: DomainGoal.Slug): Either[Api.Error, GoalView] =
    host.goal(slug).map { g =>
      val (plan, budget) = goals.planAndBudget(slug).getOrElse((None, None))
      GoalView(
        g,
        goals.children(slug).map(_.transformInto[Goal]),
        goals.links(slug).map(_.transformInto[GoalLink]),
        managing.goalSchedules(Some(slug)),
        plan.flatMap(j => RawJson.decode[Plan](j.value).toOption),
        budget.map(b => GoalView.BudgetUsd(b.toDouble))
      )
    }

  def addGoalLink(slug: DomainGoal.Slug, in: LinkAdd)(using Creator.New): Either[Api.Error, GoalLink] =
    maintenance.guard(WriteGate.OperationName("add_goal_link"))(addGoalLinkHeld(slug, in))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def addGoalLinkHeld(slug: DomainGoal.Slug, in: LinkAdd)(using
      WritePermit
  )(using Creator.New): Either[Api.Error, GoalLink] =
    val ref = in.ref.value.trim
    for
      _ <- host.goal(slug)
      r <- in.kind match
        case LinkKind.Source =>
          host.linkRef(DomainGoal.LinkKind.Source, AutomationHost.LinkRefRaw(ref)).map(x => GoalLink.Ref(x.value))
        case LinkKind.Article =>
          host.linkRef(DomainGoal.LinkKind.Article, AutomationHost.LinkRefRaw(ref)).map(x => GoalLink.Ref(x.value))
        case LinkKind.QueueItem =>
          ref.toIntOption
            .flatMap(i => site.queues.get(QueueItemId(i)))
            .map(i => GoalLink.Ref(i.id.toString))
            .toRight(notFound(Problem.NotFound.Entity(Problem.TypeName.of(QueueItemId), Problem.Raw(ref))))
        case LinkKind.Query =>
          Either.cond(
            ref.nonEmpty && ref.length <= cfg.plan.queryChars.value,
            GoalLink.Ref(ref),
            Api.Error(
              Problem.Invalid.OutOfRange(
                Problem.TypeName.of(GoalLink.Ref),
                Problem.Raw.of(ref.length.toLong),
                Problem.Invalid.Bounds(Some(Problem.Raw.of(1L)), Some(Problem.Raw.of(cfg.plan.queryChars))),
                Vector(Problem.Field("query"))
              )
            )
          )
      _ = goals.link(
        slug,
        in.kind.transformInto[DomainGoal.LinkKind],
        r.transformInto[Linked.Ref],
        in.note.map(_.value.trim).filter(_.nonEmpty).map(Linked.Note(_))
      )
      l <- goals
        .links(slug)
        .map(_.transformInto[GoalLink])
        .find(l => l.kind == in.kind && l.ref == r)
        .toRight(Api.Error(Problem.NotFound.Entity(Problem.TypeName.of(GoalLink.Ref), Problem.Raw.of(r))))
    yield l

  def removeGoalLink(slug: DomainGoal.Slug, kind: LinkKind.Wire, ref: BGoalLinkRow.Ref): Either[Api.Error, Removed] =
    maintenance.guard(WriteGate.OperationName("remove_goal_link"))(removeGoalLinkHeld(slug, kind, ref))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def removeGoalLinkHeld(slug: DomainGoal.Slug, kind: LinkKind.Wire, ref: BGoalLinkRow.Ref)(using
      WritePermit
  ): Either[Api.Error, Removed] =
    for
      _ <- host.goal(slug)
      k <- LinkKind
        .parse(kind)
        .toRight(
          Api.Error(
            Problem.Invalid.Unknown.here(
              Problem.TypeName.of(LinkKind.Wire),
              Problem.Raw.of(kind),
              LinkKind.values.toVector.map(v => Problem.Raw.of(v.wire))
            )
          )
        )
    yield Removed(
      (if goals.unlink(slug, k.transformInto[DomainGoal.LinkKind], Linked.Ref(ref.value.trim)) then
         Removed.Value.Removed
       else Removed.Value.Kept)
    )

  private def scheduleKind(kind: ScheduleKind.Wire): Either[Problems, ScheduleKind] =
    ScheduleKind
      .parse(kind)
      .toRight(
        Problem.Invalid.Unknown.here(
          Problem.TypeName.of(ScheduleKind.Wire),
          Problem.Raw.of(kind),
          ScheduleKind.values.toVector.map(v => Problem.Raw.of(v.wire))
        )
      )

  /** `PUT /api/goals/{slug}/schedules/{kind}` — a sweep of the goal's watcher since phase 3
    * ([[ManagersControllers.setSchedule]]: created paused when it does not exist; the cron is checked, no more often
    * than `agents.scheduler.min-interval-minutes`). Works with agents off: nothing fires until they are on and the
    * watcher is resumed.
    */
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  def setSchedule(
      slug: DomainGoal.Slug,
      kind: ScheduleKind.Wire,
      in: ScheduleSet,
      now: java.time.Instant = java.time.Instant.now(clock)
  )(using Creator.New): Either[Api.Error, GoalSchedule] =
    for
      _ <- host.goal(slug)
      k <- scheduleKind(kind).left.map(Api.Error(_))
      _ <- in.budgetUsd.fold[Either[Api.Error, PositiveAmount]](Right(PositiveAmount(0)))(b =>
        positive(PositiveAmount(b.value), "budget-usd").left.map(Api.Error(_))
      )
      out <- managing.setSchedule(slug, k, in, now)
    yield out

  def removeSchedule(slug: DomainGoal.Slug, kind: ScheduleKind.Wire): Either[Api.Error, Removed] =
    for
      _ <- host.goal(slug)
      k <- scheduleKind(kind).left.map(Api.Error(_))
    yield managing.removeSchedule(slug, k)

  /** Every goal's schedules: its watcher's sweeps. */
  def schedules: List[GoalSchedule] = managing.goalSchedules(None)

  /** `POST /api/agents/probe` — one LLM call offered exactly one read-only tool (`get_source`) and asked for a typed
    * answer about one source. It proves, end to end, that the model is reachable, calls tools, and returns structured
    * output — and the answer is checked against the record.
    */
  def probe(req: ProbeRequest): Either[Api.Error, ProbeResult] =
    maintenance.guard(WriteGate.OperationName("probe"))(probeHeld(req))

  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def probeHeld(req: ProbeRequest)(using WritePermit): Either[Api.Error, ProbeResult] =
    for
      _ <- enabled.left.map(Api.Error(_))
      ck <- Citekey
        .either(req.citekey.value)
        .left
        .map(_ => notFound(Problem.NotFound.Entity(Problem.TypeName.of(Citekey), Problem.Raw(s"${req.citekey}"))))
      src <- host.probeSubject(ck)
      picked <- picker.pick(Role.Probe, req.model.map(m => ModelName(m.value))).left.map {
        case PickFailure.Unavailable(ps)    => Api.Error(ps)
        case PickFailure.Exhausted(m, _, _) => Api.Error(m)
      }
      result <- probeWith(picked.client, picked.billing, src)
    yield result

  private def probeWith(client: LlmClient, billing: api.automation.agents.Billing, src: ProbeAnswer)(using
      WritePermit
  ): Either[Api.Error, ProbeResult] =
    for
      d <- definitions.agent(StepAgent.Probe).left.map(Api.Error(_))
      sys <- definitions.system(d, ToolStyle.Bare).left.map(Api.Error(_))
      r <- probeCall(client, billing, src, d, sys)
    yield r

  /** The probe's call, asked again (up to `step.max-retries` times) with the problems stated while its answer leaves a
    * field it asks for empty ([[ProbeAnswer.problems]]) or is no typed answer at all — prose, or JSON the schema
    * refuses (#915: claude-code:haiku answered in prose), told why in [[Engine.answerProblem]]'s words — as every
    * pipeline step is, whatever the runtime. Usage, cost and time are summed over the attempts; the last answer is the
    * one shown.
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def probeCall(
      client: LlmClient,
      billing: api.automation.agents.Billing,
      src: ProbeAnswer,
      d: AgentDef,
      system: String
  )(using WritePermit): Either[Api.Error, ProbeResult] =
    val ask = s"Call get_source with citekey \"${src.citekey}\" and section \"summary\", then " +
      "reply with that source's citekey, exact title and publication year."
    def call(user: String) = LlmCall[ProbeAnswer](
      system = LlmCall.System(system),
      user = LlmCall.User(user),
      tools = toolbox.tools(d.tools)(using InTreeWorkflow.AgentTools.creator),
      schema = AnswerSchemas.probe,
      maxIterations = LlmCall.MaxIterations(math.min(cfg.step.maxIterations.value, 3)),
      maxTokens = LlmCall.MaxTokens(math.min(cfg.step.maxTokens.value, 512)),
      agent = Some(d)
    )
    val maxAttempts = 1 + math.max(0, cfg.step.maxRetries.value)
    val t0 = timer.start()
    @annotation.tailrec
    def go(attempt: Int, user: String, used: Usage, calls: List[String]): Either[Api.Error, ProbeResult] =
      AgentsControllers.attempt(client.model)(client.run(call(user))).left.map(Api.Error(_)) match
        case Left(e)    => Left(e)
        case Right(res) =>
          val use = used + LlmClient.usage(res.usage)
          val answer = res.finalAnswer.toOption
          val problems =
            res.finalAnswer.fold(
              f => List(Engine.answerProblem(f, res.finishReason)),
              _.problems(src.year.map(y => ProbeAnswer.RecordYear(y.value.toInt)))
            )
          val toolCalls = calls ++ res.toolCalls.toList.map(c => s"${c.toolName} ${c.input}")
          if problems.nonEmpty && attempt < maxAttempts then
            go(
              attempt + 1,
              ask + Prompt.retry(
                problems,
                answer.map(a => writeToString(a))
              ),
              use,
              toolCalls
            )
          else
            Right(
              ProbeResult(
                model = ProbeResult.Model(client.model.wire.value),
                answer = answer,
                rawAnswer = ProbeResult.RawAnswer(LlmClient.rawAnswer(res.finalAnswer).take(2000)),
                matchesRecord =
                  (if problems.isEmpty && answer
                       .exists(a => host.sameTitle(Title(a.title.value), Title(src.title.value)) && a.year == src.year)
                   then ProbeResult.MatchesRecord.Matches
                   else ProbeResult.MatchesRecord.Differs),
                toolCalls = toolCalls.map(ProbeResult.ToolCalls(_)),
                iterations = ProbeResult.Iterations(res.iterations),
                finish = ProbeResult.Finish(LlmClient.finish(res.finishReason)),
                usage = use,
                costUsd = Some(ProbeResult.CostUsd(billing.cost(use).toDouble)),
                millis = ProbeResult.Millis(t0.elapsed.toMillis),
                problems = problems.map(p => ProbeResult.Problems(p.sentence)),
                attempts = ProbeResult.Attempts(attempt)
              )
            )
    go(1, ask, Usage.Zero, Nil)

object AgentsControllers:
  type BudgetTokens = BudgetTokens.T
  object BudgetTokens extends Newtype[Long, Pure]
  type BudgetUsd = BudgetUsd.T
  object BudgetUsd extends Newtype[Double, Pure]
  type ModelName = ModelName.T
  object ModelName extends Newtype[String, Pure]
  type Offline = Offline.T
  object Offline extends Newtype[Boolean, Pure]
  type PositiveAmount = PositiveAmount.T
  object PositiveAmount extends Newtype[Double, Pure]
  type RoundsCap = RoundsCap.T
  object RoundsCap extends Newtype[Int, Pure]
  type SourcesCount = SourcesCount.T
  object SourcesCount extends Newtype[Int, Pure]
  type Target = Target.T
  object Target extends Newtype[String, Pure]

  /** A run id a request names: one that is not a run id names no run. */
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  def runId(raw: String): Either[Api.Error, DomainRun.Id] =
    DomainRun.Id
      .either(raw)
      .left
      .map(_ =>
        Api.Error(
          Problem.NotFound.Entity(Problem.TypeName.of(DomainRun.Id), Problem.Raw(s"$raw")),
          Some(Api.Error.Code(Write.CodeNotFound))
        )
      )

  /** The run ids a request names (comma-separated ones too). */
  def runIds(raw: List[String]): Either[Api.Error, List[DomainRun.Id]] =
    raw
      .flatMap(_.split(','))
      .map(_.trim)
      .filter(_.nonEmpty)
      .foldLeft[Either[Api.Error, List[DomainRun.Id]]](Right(Nil))((acc, id) =>
        acc.flatMap(xs => runId(id).map(xs :+ _))
      )

  /** A goal slug a request names: one that is not a slug names no goal. */
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  def goalSlug(raw: String): Either[Api.Error, DomainGoal.Slug] =
    DomainGoal.Slug
      .either(raw)
      .left
      .map(_ =>
        Api.Error(
          Problem.NotFound.Entity(Problem.TypeName.of(Goal.Slug), Problem.Raw(s"$raw")),
          Some(Api.Error.Code(Write.CodeNotFound))
        )
      )

  /** The server's providers over one [[CliRuntime]]. */

  def serverWiring(site: EngineSite): (LlmClient.Factory, CliRuntime) =
    val rt =
      CliRuntime(site.config, site.roster, site.userPaths)(using site.stores, site.resources, site.clock, site.jvmHome)
    (LlmClient.factory(rt, site.aiProviders), rt)

  /** [[attempt]], telling the plan's own usage limit (a model to pass over, [[ModelLimitReached]]) apart from a broken
    * provider.
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def call[A](model: ModelRef)(a: => A): Either[Either[ModelLimitReached, Api.Error], A] =
    try Right(a)
    catch
      case e: ModelLimitReached =>
        scribe.warn(s"agent call to ${model.wire}: ${e.getMessage}")
        Left(Left(e))
      case e: InterruptedException => throw e
      case e: Exception            => attempt(model)(throw e).left.map(Api.Error(_)).left.map(Right(_))

  /** A provider call that threw (unreachable host, an API error, a malformed response) → a value, logged with the model
    * but never with the request (which can carry an API key header).
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def attempt[A](model: ModelRef)(a: => A): Either[Problems, A] =
    try Right(a)
    catch
      case e: InterruptedException => throw e
      case e: Exception            =>
        val logged = e match
          case v: VerbatimFailure => v.description.sentence
          case _                  => s"${e.getClass.getSimpleName}: ${e.getMessage}"
        scribe.warn(s"agent call to ${model.wire} failed: $logged")
        Left(VerbatimFailure.describe(Problem.Upstream.Name.of(model.wire), e))
