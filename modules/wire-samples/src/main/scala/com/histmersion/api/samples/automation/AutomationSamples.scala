package com.histmersion
package api.samples.automation

import api.automation.agents.RunInfo
import api.automation.approvals.Approval
import api.automation.autopilot.AutopilotInfo
import api.automation.floor.FloorView
import api.automation.goals.Goal
import api.automation.managers.ManagerInfo
import api.automation.models.{ModelsInfo, ProbeInfo}
import api.automation.scheduler.SchedulerInfo
import api.kernel.contribution.PluginStanding
import api.kernel.creator.Creation
import api.samples.WireSample
import kernel.boundary.json.NewtypeJson.given

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonValueCodec}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.optics.syntax.*

object AutomationSamples:
  private def decoded[T](json: String)(using codec: JsonValueCodec[T]): T = readFromString[T](json)

  def creation: Creation =
    Creation(kind = Creation.Kind.Manual, surface = None, plugin = None, workflow = None, agent = None, job = None)

  def usage: ProbeInfo.Usage =
    ProbeInfo.Usage(
      input = ProbeInfo.Tokens(10L),
      output = ProbeInfo.Tokens(5L),
      cacheRead = ProbeInfo.Tokens(0L),
      cacheWrite = ProbeInfo.Tokens(0L)
    )

  def runId: RunInfo.Id = decoded[RunInfo.Id]("\"6f1c2b0a-1d2e-4f3a-9b8c-7d6e5f4a3b2c\"")

  def run: RunInfo =
    RunInfo(
      id = runId,
      pipeline = RunInfo.Pipeline("enrich-source"),
      target = RunInfo.Target("smith2020"),
      status = RunInfo.Status("running"),
      params = RunInfo.Document("{}"),
      dryRun = RunInfo.Dry(literal = false),
      context = RunInfo.Context(
        version = None,
        targetKind = None,
        citekey = None,
        model = Some(RunInfo.Model("model-a")),
        budgetUsd = None,
        budgetTokens = None,
        acquireItem = None,
        goal = Some(RunInfo.Goal("bronze-age")),
        parent = None,
        origin = None,
        manager = Some(RunInfo.Manager("enrich")),
        managerItem = None
      ),
      observed = RunInfo.Observed(
        progress = Some(RunInfo.Progress("reading the source")),
        error = None,
        warnings = Vector.empty,
        result = None,
        resumeAt = None,
        heartbeat = None
      ),
      usage = usage,
      costUsd = decoded[ProbeInfo.Usd]("0.25"),
      creator = creation,
      createdAt = decoded[RunInfo.At]("\"2026-12-20T12:00:00Z\""),
      updatedAt = decoded[RunInfo.At]("\"2026-12-20T12:05:00Z\"")
    )

  def runIn(status: RunInfo.Status): RunInfo = run.modify(_.status).setTo(status)

  def runFor(goal: Option[RunInfo.Goal]): RunInfo = run.modify(_.context.goal).setTo(goal)

  def listed: RunInfo.Listed =
    RunInfo.Listed(
      runs = Vector(run),
      page = RunInfo.Paging(
        total = RunInfo.Count(1),
        next = None,
        states = Vector(RunInfo.StateCount(status = RunInfo.Status("running"), count = RunInfo.Count(1))),
        facets = Vector(
          RunInfo.Facet(
            dimension = RunInfo.Dimension.Pipeline,
            values = Vector(RunInfo.ValueCount(value = RunInfo.Value("enrich-source"), count = RunInfo.Count(1)))
          )
        )
      )
    )

  def listedOf(runs: Vector[RunInfo], total: RunInfo.Count): RunInfo.Listed =
    listed.modify(_.runs).setTo(runs).modify(_.page.total).setTo(total)

  def step: RunInfo.Step =
    RunInfo.Step(
      seq = RunInfo.Seq(1),
      name = RunInfo.Name("read"),
      status = RunInfo.Status("done"),
      output = RunInfo.Document("{}"),
      attempt = RunInfo.Attempt(1),
      kind = RunInfo.Kind("agent"),
      model = Some(RunInfo.Model("model-a")),
      actualModel = None,
      usage = usage,
      costUsd = decoded[ProbeInfo.Usd]("0.1"),
      error = None,
      started = decoded[RunInfo.At]("\"2026-12-20T12:00:00Z\""),
      finished = decoded[RunInfo.At]("\"2026-12-20T12:01:00Z\""),
      wouldWrite = None,
      firstCallTokens = None,
      turns = None,
      trace = Vector(
        RunInfo.Message(
          n = RunInfo.Number(1),
          role = RunInfo.Role("assistant"),
          content = Some(RunInfo.Text("<b>not markup</b>")),
          tool = None,
          input = None,
          result = None,
          latency = None
        )
      ),
      promptHash = None,
      errorEntries = None
    )

  def detail: RunInfo.Detail = RunInfo.Detail(run = runIn(RunInfo.Status("done")), steps = Vector(step))

  def autopilot: AutopilotInfo =
    AutopilotInfo(
      mode = AutopilotInfo.Mode("working"),
      changedBy = None,
      changedAt = None,
      drainSince = None,
      drainedAt = None,
      paused = Vector.empty,
      cadences = Vector.empty,
      decisions = Vector.empty,
      goalPlans = AutopilotInfo.Text("manual"),
      digestHour = AutopilotInfo.Count(8),
      goals = Vector.empty,
      ingests = AutopilotInfo.Ingests(AutopilotInfo.Count(3), AutopilotInfo.Count(20), AutopilotInfo.Count(12))
    )

  def autopilotIn(mode: AutopilotInfo.Mode): AutopilotInfo = autopilot.modify(_.mode).setTo(mode)

  def autopilotPaused: AutopilotInfo = autopilotIn(AutopilotInfo.Mode("pause"))

  def approval: Approval =
    Approval(
      id = Approval.Id(1L),
      runId = Some(Approval.Run("6f1c2b0a-1d2e-4f3a-9b8c-7d6e5f4a3b2c")),
      seq = None,
      kind = Approval.Word("status-change"),
      subject = Some(Approval.Word("smith2020")),
      state = Approval.Word("open"),
      citekey = Some(Approval.Word("smith2020")),
      status = Some(Approval.Word("superseded")),
      current = Some(Approval.Word("current")),
      edgeKind = None,
      target = Some(Approval.Word("jones2021")),
      evidence = Some(Approval.Word("A newer survey replaces it.")),
      quote = None,
      proposal = Json.obj(),
      note = None,
      result = None,
      createdAt = decoded[Approval.At]("\"2026-12-01T00:00:00Z\""),
      decidedAt = None,
      creator = creation,
      decidedBy = None,
      actor = Approval.Word("person"),
      decideBy = None
    )

  def approvalOf(id: Approval.Id, kind: Approval.Word, createdAt: Approval.At, state: Approval.Word): Approval =
    approval
      .modify(_.id)
      .setTo(id)
      .modify(_.kind)
      .setTo(kind)
      .modify(_.createdAt)
      .setTo(createdAt)
      .modify(_.state)
      .setTo(state)

  def approvals: Approval.Page =
    Approval.Page(
      approvals =
        Vector(approval, approval.modify(_.id).setTo(Approval.Id(2L)).modify(_.kind).setTo(Approval.Word("edge"))),
      next = None,
      states = Vector.empty,
      kinds = Vector.empty,
      decidedBy = Vector.empty
    )

  def digest: Approval.Digest =
    Approval.Digest(
      at = decoded[Approval.At]("\"2026-12-20T12:00:00Z\""),
      total = Approval.Count(2),
      kinds = Vector.empty,
      heldForPerson = Approval.Count(1),
      lastWritten = Some(decoded[Approval.At]("\"2026-12-20T07:00:00Z\"")),
      goalPlansWait = Some(Approval.Word("waiting: 6 goals with an approved plan are unfinished (the limit is 5)"))
    )

  def manager: ManagerInfo =
    ManagerInfo(
      id = ManagerInfo.Id("seed:bronze-age"),
      kind = ManagerInfo.Kind("seed"),
      goal = Some(Goal.Slug("bronze-age")),
      state = ManagerInfo.State("active"),
      pauseRuns = ManagerInfo.Flag(literal = false),
      settings = Vector.empty,
      effective = Vector(ManagerInfo.Spec("max-runs=2")),
      status = None,
      cron = None,
      nextTick = None,
      createdAt = decoded[ManagerInfo.At]("\"2026-12-20T12:00:00Z\""),
      updatedAt = decoded[ManagerInfo.At]("\"2026-12-20T12:00:00Z\""),
      creator = creation,
      counts = ManagerInfo.Counts(
        byStatus = Vector(ManagerInfo.Tally(status = ManagerInfo.Status("done"), count = ManagerInfo.Count(1))),
        byKind = Vector.empty,
        total = ManagerInfo.Count(4),
        inFlight = ManagerInfo.Count(0)
      ),
      lastEvent = None,
      spentTodayUsd = decoded[ManagerInfo.Spent]("1.25"),
      tokensToday = decoded[ManagerInfo.Tokens]("70800000"),
      backlog = Some(ManagerInfo.Backlog(waiting = ManagerInfo.Count(3), days = Some(ManagerInfo.Count(2))))
    )

  def managerOf(
      id: ManagerInfo.Id,
      state: ManagerInfo.State,
      goal: Option[Goal.Slug],
      done: ManagerInfo.Count,
      total: ManagerInfo.Count
  ): ManagerInfo =
    manager
      .modify(_.id)
      .setTo(id)
      .modify(_.state)
      .setTo(state)
      .modify(_.goal)
      .setTo(goal)
      .modify(_.counts.byStatus)
      .setTo(Vector(ManagerInfo.Tally(status = ManagerInfo.Status("done"), count = done)))
      .modify(_.counts.total)
      .setTo(total)

  def managers: ManagerInfo.List = ManagerInfo.List(Vector(manager))

  def managerDetail: ManagerInfo.Detail =
    ManagerInfo.Detail(manager = manager, current = Vector.empty, hints = Vector.empty, events = Vector.empty)

  def scheduler: SchedulerInfo =
    SchedulerInfo(
      strategy = SchedulerInfo.Strategy("fair"),
      from = SchedulerInfo.Text("config"),
      changedBy = None,
      mode = SchedulerInfo.Text("live"),
      maxRuns = SchedulerInfo.Count(2),
      occupied = SchedulerInfo.Count(1),
      types = Vector.empty,
      started = Vector.empty,
      waiting = Vector.empty,
      waitingTotal = SchedulerInfo.Count(3),
      draining = SchedulerInfo.Flag(literal = false),
      settings = Vector.empty,
      changes = Vector.empty,
      strategies = Vector(
        SchedulerInfo.Offered(SchedulerInfo.Strategy("fair"), SchedulerInfo.Text("each job type its share"))
      ),
      pools = Vector(
        SchedulerInfo.PoolUse(SchedulerInfo.Text("claude-plan"), SchedulerInfo.Count(1), Some(SchedulerInfo.Count(2)))
      ),
      forPerson = SchedulerInfo.Count(1)
    )

  def floorNode(
      id: FloorView.Id,
      label: FloorView.Text,
      building: FloorView.Building,
      status: FloorView.Status
  ): FloorView.Node =
    FloorView.Node(
      id = id,
      label = label,
      family = FloorView.Family.Agent,
      building = building,
      models = FloorView.Flag(literal = true),
      decider = None,
      status = status,
      reason = None,
      queued = FloorView.Count(0),
      running = FloorView.Count(0),
      cards = Vector.empty,
      sign = FloorView.Text("idle"),
      opens = FloorView.Opens.Runs
    )

  def floorCard(label: FloorView.Text, reason: FloorView.Text): FloorView.Card =
    FloorView.Card(label = label, reason = reason, waitedMinutes = Some(FloorView.Minutes(95L)))

  def floor: FloorView =
    val starved = FloorView.Text("no usable model serves its role")
    val autopilot = FloorView.Text("the autopilot decides")
    FloorView(
      mode = FloorView.Text("live"),
      draining = FloorView.Flag(literal = false),
      nodes = Vector(
        floorNode(
          FloorView.Id("scheduler"),
          FloorView.Text("scheduler"),
          FloorView.Building.Tower,
          FloorView.Status.Working
        )
          .modify(_.family)
          .setTo(FloorView.Family.Control)
          .modify(_.models)
          .setTo(FloorView.Flag(literal = false))
          .modify(_.running)
          .setTo(FloorView.Count(1))
          .modify(_.sign)
          .setTo(FloorView.Text("last pass · 1 of 2 places"))
          .modify(_.opens)
          .setTo(FloorView.Opens.Scheduler),
        floorNode(
          FloorView.Id("item:acquisition-sweep"),
          FloorView.Text("acquisition-sweep"),
          FloorView.Building.Radar,
          FloorView.Status.Working
        ).modify(_.running)
          .setTo(FloorView.Count(1))
          .modify(_.queued)
          .setTo(FloorView.Count(2))
          .modify(_.cards)
          .setTo(Vector(floorCard(label = FloorView.Text("dumuzi-death"), reason = FloorView.Text("no place is free"))))
          .modify(_.sign)
          .setTo(FloorView.Text("1 running · 2 waiting")),
        floorNode(
          FloorView.Id("item:oa-ingest"),
          FloorView.Text("oa-ingest"),
          FloorView.Building.Shed,
          FloorView.Status.Idle
        )
          .modify(_.family)
          .setTo(FloorView.Family.Buffer)
          .modify(_.models)
          .setTo(FloorView.Flag(literal = false))
          .modify(_.opens)
          .setTo(FloorView.Opens.Managers),
        floorNode(
          FloorView.Id("item:plan-goal"),
          FloorView.Text("plan-goal"),
          FloorView.Building.Drafting,
          FloorView.Status.Idle
        ),
        floorNode(
          FloorView.Id("decision:goal-plan"),
          FloorView.Text("goal-plan approval"),
          FloorView.Building.Booth,
          FloorView.Status.Scheduled
        ).modify(_.family)
          .setTo(FloorView.Family.Person)
          .modify(_.models)
          .setTo(FloorView.Flag(literal = false))
          .modify(_.decider)
          .setTo(Some(FloorView.Decider.Autopilot))
          .modify(_.reason)
          .setTo(Some(autopilot))
          .modify(_.queued)
          .setTo(FloorView.Count(1))
          .modify(_.cards)
          .setTo(Vector(floorCard(label = FloorView.Text("baltic-regional-gods"), reason = autopilot)))
          .modify(_.sign)
          .setTo(FloorView.Text("autopilot · 1 waiting"))
          .modify(_.opens)
          .setTo(FloorView.Opens.Approvals),
        floorNode(
          FloorView.Id("item:propose-articles"),
          FloorView.Text("propose-articles"),
          FloorView.Building.Board,
          FloorView.Status.Issue
        ).modify(_.reason)
          .setTo(Some(starved))
          .modify(_.queued)
          .setTo(FloorView.Count(5))
          .modify(_.cards)
          .setTo(
            Vector(
              floorCard(label = FloorView.Text("mycenaean-cult-documents"), reason = starved),
              floorCard(label = FloorView.Text("heracles-perseus-cults"), reason = starved),
              floorCard(label = FloorView.Text("theseus-athenian-cult"), reason = starved),
              floorCard(label = FloorView.Text("dumuzi-death"), reason = starved),
              floorCard(label = FloorView.Text("anatolian-religion"), reason = starved)
            )
          )
          .modify(_.sign)
          .setTo(FloorView.Text("5 waiting"))
      ),
      lines = Vector(
        FloorView.Line(
          from = FloorView.Id("item:acquisition-sweep"),
          to = FloorView.Id("item:oa-ingest"),
          status = FloorView.Status.Idle,
          reason = None,
          handler = FloorView.Text("nobody: nothing upstream"),
          count = FloorView.Count(0)
        ),
        FloorView.Line(
          from = FloorView.Id("item:plan-goal"),
          to = FloorView.Id("decision:goal-plan"),
          status = FloorView.Status.Scheduled,
          reason = Some(autopilot),
          handler = FloorView.Text("the autopilot"),
          count = FloorView.Count(1)
        ),
        FloorView.Line(
          from = FloorView.Id("decision:goal-plan"),
          to = FloorView.Id("item:propose-articles"),
          status = FloorView.Status.Issue,
          reason = Some(starved),
          handler = FloorView.Text("you: a model provider"),
          count = FloorView.Count(5)
        ),
        FloorView.Line(
          from = FloorView.Id("decision:goal-plan"),
          to = FloorView.Id("item:acquisition-sweep"),
          status = FloorView.Status.Working,
          reason = None,
          handler = FloorView.Text("automatic"),
          count = FloorView.Count(2)
        )
      )
    )

  def focus: SchedulerInfo.Focus =
    SchedulerInfo.Focus(
      max = Some(SchedulerInfo.Count(2)),
      from = SchedulerInfo.Text("person"),
      active = Vector(
        SchedulerInfo.Focused(
          goal = Goal.Slug("bronze-age"),
          stage = SchedulerInfo.Code("seeding"),
          why = SchedulerInfo.Text("pinned by a person"),
          pinned = SchedulerInfo.Flag(literal = true),
          priority = SchedulerInfo.Level(0)
        )
      ),
      queued = Vector(
        SchedulerInfo.Focused(
          goal = Goal.Slug("iron-age"),
          stage = SchedulerInfo.Code("planned"),
          why = SchedulerInfo.Text("next by priority"),
          pinned = SchedulerInfo.Flag(literal = false),
          priority = SchedulerInfo.Level(1)
        )
      ),
      queuedTotal = SchedulerInfo.Count(1),
      inForce = SchedulerInfo.Flag(literal = true)
    )

  def goal: Goal =
    Goal(
      slug = Goal.Slug("bronze-age"),
      title = Goal.Title("The Bronze Age"),
      status = Goal.Status("seeding"),
      notes = None,
      tags = Vector.empty,
      regions = Vector.empty,
      periodStart = None,
      periodEnd = None,
      parentSlug = None,
      updatedAt = decoded[Goal.At]("\"2026-12-20T12:00:00Z\""),
      creator = creation,
      createdAt = decoded[Goal.At]("\"2026-12-20T12:00:00Z\"")
    )

  def goals: Goal.List = Goal.List(total = Goal.Count(1), goals = Vector(goal), offset = Goal.Count(0), next = None)

  def chainEntry: ModelsInfo.ChainEntry =
    ModelsInfo.ChainEntry(
      model = ModelsInfo.Model("claude-x"),
      standing = ModelsInfo.Standing.Usable,
      why = Vector.empty,
      freesAt = None,
      plugin = PluginStanding.Installed(PluginStanding.Plugin("ai-anthropic"))
    )

  def chainEntryFor(model: ModelsInfo.Model): ModelsInfo.ChainEntry = chainEntry.modify(_.model).setTo(model)

  def roleChain: ModelsInfo.RoleChain =
    ModelsInfo.RoleChain(
      role = ModelsInfo.Role("writer"),
      source = ModelsInfo.Source.Saved,
      models = Vector(chainEntry),
      active = None,
      fallthrough = ModelsInfo.Fallthrough.Refused,
      fallthroughSource = ModelsInfo.Source.Config,
      problems = Vector.empty
    )

  def roleChainOf(models: Vector[ModelsInfo.Model]): ModelsInfo.RoleChain =
    roleChain.modify(_.models).setTo(models.map(chainEntryFor))

  def limitUse: ModelsInfo.LimitUse =
    ModelsInfo.LimitUse(
      limit = ModelsInfo.Limit("2000000 tokens/day"),
      used = decoded[ModelsInfo.Amount]("1500000"),
      remaining = decoded[ModelsInfo.Amount]("500000"),
      reserve = decoded[ModelsInfo.Amount]("200000"),
      usable = ModelsInfo.Usability.Usable,
      freesAt = Some(decoded[ModelsInfo.At]("\"2026-12-21T00:00:00Z\""))
    )

  def allowance: ModelsInfo.AllowanceStatus =
    ModelsInfo.AllowanceStatus(
      target = ModelsInfo.Target("claude-code:*"),
      source = ModelsInfo.Source.Saved,
      limits = Vector(limitUse.limit),
      reservePct = decoded[ModelsInfo.Reserve]("10"),
      readable = ModelsInfo.Readable.Readable,
      usage = Vector(limitUse),
      usable = Some(ModelsInfo.Usability.Usable),
      freesAt = None
    )

  def exported: Vector[WireSample] = Vector(
    WireSample.of(WireSample.File("automation/runs"), listed),
    WireSample.of(WireSample.File("automation/run-detail"), detail),
    WireSample.of(WireSample.File("automation/autopilot"), autopilot),
    WireSample.of(WireSample.File("automation/approvals"), approvals),
    WireSample.of(WireSample.File("automation/approvals-digest"), digest),
    WireSample.of(WireSample.File("automation/managers"), managers),
    WireSample.of(WireSample.File("automation/scheduler"), scheduler),
    WireSample.of(WireSample.File("automation/focus"), focus),
    WireSample.of(WireSample.File("automation/floor"), floor),
    WireSample.of(WireSample.File("automation/goals"), goals)
  )
