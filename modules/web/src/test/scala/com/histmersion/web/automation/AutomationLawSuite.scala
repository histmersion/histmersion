package com.histmersion
package web.automation

import api.automation.agents.RunInfo
import api.automation.approvals.Approval
import api.automation.autopilot.AutopilotInfo
import api.automation.goals.Goal
import api.automation.managers.ManagerInfo
import api.automation.models.{ModelsInfo, ProvidersInfo, QuotaInfo}
import api.automation.scheduler.SchedulerInfo
import api.kernel.style.Class
import api.samples.automation.AutomationSamples
import web.activity.{Activity, ActivitySuite}
import web.automation.AutomationFixtures.read
import web.kernel.request.Loaded
import web.kernel.route.{Addressed, Hashed}
import web.shell.Route
import web.windows.{UiState, WindowKey}

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import hearth.kindlings.optics.syntax.*
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.time.Duration

final class AutomationLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private val text = Gen.oneOf("running", "enrich-source", "a b&c=+%/#?", "Ḫattuša", "seed:bronze-age", "日誌")

  private val selection = for
    status <- Gen.option(text)
    pipeline <- Gen.option(text)
  yield RunSelection(status = status.map(read[RunInfo.Status]), pipeline = pipeline.map(read[RunInfo.Pipeline]))

  private val uuid = Gen.uuid.map(found => read[RunInfo.Id](found.toString))

  test("the agents card says today's ingests, the shared cap only when there is one, and the waiting backlog"):
    holds(Prop.forAll(Gen.choose(0, 500), Gen.choose(0, 500), Gen.choose(0, 500)) { (today, cap, backlog) =>
      val line = OverviewView.ingestsLine(
        AutopilotInfo.Ingests(
          read[AutopilotInfo.Count](today.toString),
          read[AutopilotInfo.Count](cap.toString),
          read[AutopilotInfo.Count](backlog.toString)
        )
      )
      line.startsWith(s"ingests today $today") && line.contains(s" of $cap") == (cap > 0) &&
      line.contains(s"$backlog waiting") == (backlog > 0)
    })
    assertEquals(
      OverviewView.ingestsLine(AutomationSamples.autopilot.ingests),
      "ingests today 3 of 20 · 12 waiting to be ingested"
    )

  test("the scheduler's headline names each plan pool's use and what waits for a person, as master's did"):
    val headline = SchedulerView.headline(AutomationSamples.scheduler)
    assert(headline.contains("claude-plan 1/2"), headline)
    assert(headline.contains("1 wait for a person"), headline)
    assertEquals(SchedulerView.strategyLine(AutomationSamples.scheduler), "fair (in effect): each job type its share")
    val bare = AutomationSamples.scheduler
      .modify(_.pools)
      .setTo(Vector.empty)
      .modify(_.forPerson)
      .setTo(read[SchedulerInfo.Count]("0"))
    assert(!SchedulerView.headline(bare).contains("person"), SchedulerView.headline(bare))

  test("#129: the headline and the schedule name the last pass and its age; a goal's row its next firing"):
    assert(
      SchedulerView
        .headline(AutomationSamples.scheduler)
        .startsWith("last pass 12 s ago (live, at 2026-12-20T11:59:48Z)"),
      SchedulerView.headline(AutomationSamples.scheduler)
    )
    val dry = AutomationSamples.schedule.modify(_.lastPass).setTo(None).modify(_.lastPassSeconds).setTo(None)
    assertEquals(SchedulerView.scheduleLine(dry), "no pass since the restart: dry pass, nothing was started")
    val row = AutomationSamples.schedule.goals.head
    assertEquals(SchedulerView.nextLine(row), "2026-12-21T06:00:00Z")
    assertEquals(SchedulerView.nextLine(row.modify(_.due).setTo(read[SchedulerInfo.Flag]("true"))), "due now")
    assertEquals(
      SchedulerView.firingLine(row.firings.head),
      "watch-bronze-age: 0 6 * * * · at 2026-12-21T06:00:00Z"
    )

  test(
    "#116: the last provider on asks before it goes off; a switch flips the provider; the banner follows noneUsable"
  ):
    val local = ProvidersInfo.Provider(
      ProvidersInfo.Name("local"),
      ProvidersInfo.Name("ai-local"),
      ProvidersInfo.Text("Local models"),
      ProvidersInfo.State.On
    )
    val codex = ProvidersInfo.Provider(
      ProvidersInfo.Name("codex"),
      ProvidersInfo.Name("ai-codex"),
      ProvidersInfo.Text("Codex"),
      ProvidersInfo.State.Off
    )
    val info =
      ProvidersInfo(ProvidersInfo.NoneUsable(literal = false), Vector(local, codex), Vector.empty, Vector.empty)
    assert(ModelsView.lastOn(info, local))
    assert(!ModelsView.lastOn(info, codex))
    assert(!ModelsView.lastOn(info.modify(_.providers).setTo(Vector(local, local)), local))
    assertEquals(
      ModelsView.switched(local),
      ProvidersInfo.Name("local") -> ProvidersInfo.Switch(ProvidersInfo.On(literal = false))
    )
    assertEquals(
      ModelsView.switched(codex),
      ProvidersInfo.Name("codex") -> ProvidersInfo.Switch(ProvidersInfo.On(literal = true))
    )
    assert(!ProviderBanner.noneUsable(Loaded.Ready(info)))
    assert(
      ProviderBanner.noneUsable(Loaded.Ready(info.modify(_.noneUsable).setTo(ProvidersInfo.NoneUsable(literal = true))))
    )
    assert(!ProviderBanner.noneUsable(Loaded.Idle))

  test("run filters round-trip in the shared hash beside the open windows and the log filters"):
    val hashed = summon[Hashed[UiState]]
    holds(Prop.forAll(selection, uuid) { (chosen, id) =>
      val state = UiState.none.showing(Vector(WindowKey.Runs, WindowKey.Run(id))).selectingRuns(chosen)
      hashed.state(Hashed.entries(Hashed.fragment(hashed.entries(state)))) == state
    })

  test("writing the run filters is deterministic, idempotent, and the last entry of a key wins"):
    val hashed = summon[Hashed[RunSelection]]
    holds(Prop.forAll(selection) { chosen =>
      val entries = hashed.entries(chosen)
      hashed.entries(hashed.state(entries)) == entries
    })
    assertEquals(
      hashed.state(Hashed.entries("runStatus=queued&runStatus=failed&runPipeline=&x=y")),
      RunSelection(status = Some(RunInfo.Status("failed")), pipeline = None)
    )

  test("run and manager windows and pages round-trip, manager ids keep their colons"):
    val addressed = summon[Addressed[Route]]
    holds(Prop.forAll(uuid, text) { (id, name) =>
      val manager = read[ManagerInfo.Id](name)
      val keys = Vector(WindowKey.Run(id), WindowKey.Manager(manager))
      val routes = Vector(Route.RunPage(id), Route.ManagerPage(manager))
      keys.forall(key => WindowKey.parse(key.wire).contains(key)) &&
      routes.forall(route =>
        addressed.route(Addressed.segments(Addressed.pathname(addressed.path(route)))).contains(route)
      )
    })
    assertEquals(WindowKey.parse("manager:seed:bronze-age"), Some(WindowKey.Manager(ManagerInfo.Id("seed:bronze-age"))))
    assertEquals(WindowKey.parse("run:not-a-uuid"), None)
    assertEquals(addressed.route(Vector("run", "nope")), None)

  test("every run state has a label and a look; only live runs poll; each state offers only its actions"):
    RunsView.states.foreach(status => assert(RunsView.statusLabel(status).nonEmpty))
    assertEquals(RunsView.states.filter(RunsView.live), Vector(RunInfo.Status("queued"), RunInfo.Status("running")))
    assertEquals(RunsView.actions(RunInfo.Status("running")), Vector(RunsView.Action.Pause, RunsView.Action.Cancel))
    assertEquals(RunsView.actions(RunInfo.Status("paused")), Vector(RunsView.Action.Resume, RunsView.Action.Cancel))
    assertEquals(RunsView.actions(RunInfo.Status("waiting")), Vector(RunsView.Action.Cancel))
    Vector("done", "failed", "cancelled", "future").foreach(status =>
      assertEquals(RunsView.actions(read[RunInfo.Status](status)), Vector.empty)
    )
    assertEquals(RunsView.statusLabel(RunInfo.Status("future")), "future")

  test("each scope asks for its own runs, a page of the configured size, after the given cursor"):
    holds(Prop.forAll(selection, Gen.option(uuid)) { (chosen, before) =>
      val every = RunsView.query(RunsView.Scope.Every, chosen, ActivitySuite.config, before = before)
      val running = RunsView.query(RunsView.Scope.Running, chosen, ActivitySuite.config, before = before)
      val yours = RunsView.query(RunsView.Scope.Yours, chosen, ActivitySuite.config, before = before)
      val agents = RunsView.query(RunsView.Scope.Agents, chosen, ActivitySuite.config, before = before)
      every.status == chosen.status.map(Vector(_)) && every.pipeline == chosen.pipeline.map(Vector(_)) &&
      running.status.exists(_.forall(RunsView.actions(_).contains(RunsView.Action.Cancel))) &&
      running.pipeline.isEmpty && yours.origin.contains(Vector(RunInfo.Origin("person"))) &&
      agents.status.isEmpty && agents.origin.isEmpty &&
      Vector(every, running, yours, agents).forall(asked =>
        asked.before == before && asked.limit == Some(RunInfo.Count.lift.rewrapped(ActivitySuite.config.pageSize))
      )
    })

  test("Activity's agent tabs map to run scopes and the other tabs to none"):
    assertEquals(Automation.scope(Activity.Tab.Runs), Some(RunsView.Scope.Every))
    assertEquals(Automation.scope(Activity.Tab.Running), Some(RunsView.Scope.Running))
    assertEquals(Automation.scope(Activity.Tab.Agents), Some(RunsView.Scope.Agents))
    assertEquals(Automation.scope(Activity.Tab.Yours), Some(RunsView.Scope.Yours))
    Vector(
      Activity.Tab.Everything,
      Activity.Tab.Jobs,
      Activity.Tab.JobList,
      Activity.Tab.Problems,
      Activity.Tab.Worklog
    )
      .foreach(tab => assertEquals(Automation.scope(tab), None))

  test("a filter's choices keep the chosen one, list each once with its count, sorted, after 'every'"):
    val offered = Vector("b" -> RunInfo.Count(2), "a" -> RunInfo.Count(1))
    assertEquals(
      RunsView.choices(offered, Some("c")),
      Vector(
        (None, None),
        (Some("a"), Some(RunInfo.Count(1))),
        (Some("b"), Some(RunInfo.Count(2))),
        (Some("c"), None)
      )
    )
    assertEquals(
      RunsView
        .offered(AutomationSamples.listedOf(Vector.empty, RunInfo.Count(0)), RunInfo.Dimension.Pipeline)
        .map(_._1),
      Vector("enrich-source")
    )
    assertEquals(RunsView.facetLabel(RunInfo.Dimension.Origin, "scheduler"), "by a goal's schedule")
    assertEquals(RunsView.facetLabel(RunInfo.Dimension.Model, "anthropic:claude"), "anthropic:claude")
    assert(RunsView.stateMeaning(Some(RunInfo.Status("waiting"))).startsWith("Waits for a person"))

  test("the managers' autopilot status: since when, the goals by stage, today's ingests, approvals, each goal's pace"):
    val info = AutomationSamples.autopilot
    val goal = AutopilotInfo.GoalProgress(
      slug = AutopilotInfo.Text("bronze-age"),
      title = AutopilotInfo.Text(""),
      stage = AutopilotInfo.Text("seeding"),
      parent = None,
      managers = Vector.empty,
      sources = AutopilotInfo.Count(1),
      articles = AutopilotInfo.Count(3),
      openApprovals = AutopilotInfo.Count(0),
      lastActivity = None,
      doneLastWeek = AutopilotInfo.Count(2),
      open = AutopilotInfo.Count(4),
      etaDays = Some(AutopilotInfo.Count(5))
    )
    assertEquals(ManagersView.goalLine(goal), "1 source · 3 articles · 2 done in 7 days, 4 open (~5 d)")
    assertEquals(ManagersView.goalTitle(goal), "Bronze age")
    assertEquals(
      ManagersView.stages(Vector(goal, goal.modify(_.stage).setTo(AutopilotInfo.Text("planned")))),
      "1 planned · 1 seeding"
    )
    assert(ManagersView.statusLine(info).contains("ingests today"), ManagersView.statusLine(info))
    assertEquals(
      ManagersView.backlogLine(
        AutopilotInfo.Ingests(AutopilotInfo.Count(0), AutopilotInfo.Count(0), AutopilotInfo.Count(1))
      ),
      "1 legal open-access work waiting to be ingested"
    )

  test("a watcher's sweeps: its cron and ingest in a line, and only its settled sweeps and ingests"):
    val watcher = AutomationSamples.managerDetail.manager
      .modify(_.kind)
      .setTo(ManagerInfo.Kind("watch"))
      .modify(_.cron)
      .setTo(Some(ManagerInfo.Cron("@weekly")))
      .modify(_.state)
      .setTo(ManagerInfo.State("paused"))
      .modify(_.effective)
      .setTo(Vector(ManagerInfo.Spec("autoIngest=true"), ManagerInfo.Spec("autoIngestPerDay=3")))
    assertEquals(
      ManagerPage.sweepsLine(watcher),
      "Cron `@weekly` (UTC) — fires once it is resumed. Legal open-access picks are ingested, at most 3 a day " +
        "(legal open access only)."
    )
    assertEquals(
      ManagerPage.sweepsLine(watcher.modify(_.cron).setTo(None)),
      "No cron: its sweeps run only when re-opened by hand."
    )
    def event(kind: String): ManagerInfo.Event =
      readFromString[ManagerInfo.Event](
        s"""{"id":1,"item":null,"run":null,"at":"2026-12-20T12:00:00Z","kind":"$kind","text":"t"}"""
      )
    assertEquals(
      ManagerPage.sweepEvents(Vector(event("swept"), event("created"), event("ingested"))).map(_.kind),
      Vector(ManagerInfo.Text("swept"), ManagerInfo.Text("ingested"))
    )

  test("each run filter is kept in the hash and read back, and changing one keeps the others"):
    val chosen = RunSelection.none
      .withStatus(Some(RunInfo.Status("failed")))
      .withOrigin(Some(RunInfo.Origin("manager")))
      .withManager(Some(RunInfo.Manager("seed:rome")))
      .withProvider(Some(RunInfo.Provider("anthropic")))
      .withModel(Some(RunInfo.Model("anthropic:claude")))
      .withGoal(Some(RunInfo.Goal("rome")))
      .withSubject(Some(RunInfo.Subject("smith2020")))
      .withSince(Some(RunInfo.TimeBound("2026-12-01")))
      .withUntil(Some(RunInfo.TimeBound("2026-12-20")))
    assertEquals(
      RunsView.query(RunsView.Scope.Every, chosen, ActivitySuite.config, before = None).since,
      Some(RunInfo.TimeBound("2026-12-01"))
    )
    assertEquals(
      RunsView.query(RunsView.Scope.Every, chosen, ActivitySuite.config, before = None).subject,
      Some(RunInfo.Subject("smith2020"))
    )
    assertEquals(RunsView.query(RunsView.Scope.Every, chosen, ActivitySuite.config, before = None).goal, chosen.goal)
    assertEquals(RunsView.query(RunsView.Scope.Agents, chosen, ActivitySuite.config, before = None).goal, None)
    assert(RunSelection.none.withUntil(Some(RunInfo.TimeBound("2026-12-20"))).filtered)
    val hashed = summon[Hashed[RunSelection]]
    assertEquals(hashed.state(hashed.entries(chosen)), chosen)
    assertEquals(RunsView.Picker.Origin.choose(chosen, "person").origin, Some(RunInfo.Origin("person")))
    assertEquals(RunsView.Picker.Model.choose(chosen, "").model, None)
    assertEquals(RunsView.Picker.Model.choose(chosen, "").manager, chosen.manager)
    val asked = RunsView.query(RunsView.Scope.Every, chosen, ActivitySuite.config, before = None)
    assertEquals(asked.manager, Some(Vector(RunInfo.Manager("seed:rome"))))
    assertEquals(asked.provider, Some(Vector(RunInfo.Provider("anthropic"))))
    assertEquals(RunsView.query(RunsView.Scope.Running, chosen, ActivitySuite.config, before = None).manager, None)

  test("a goal's progress is its managers' done items of all, bounded to 0..100"):
    holds(Prop.forAll(Gen.choose(0, 50), Gen.choose(0, 50), Gen.choose(0, 50)) { (done, more, other) =>
      val goal = Goal.Slug("bronze-age")
      val managers = Vector(
        AutomationSamples.managerOf(
          id = ManagerInfo.Id("seed:bronze-age"),
          state = ManagerInfo.State("active"),
          goal = Some(goal),
          done = read[ManagerInfo.Count](done.toString),
          total = read[ManagerInfo.Count]((done + more).toString)
        ),
        AutomationSamples.managerOf(
          id = ManagerInfo.Id("watch:other"),
          state = ManagerInfo.State("active"),
          goal = Some(Goal.Slug("other")),
          done = read[ManagerInfo.Count](other.toString),
          total = read[ManagerInfo.Count](other.toString)
        )
      )
      val progress = ManagersView.goalProgress(goal, managers)
      val expected = if done + more == 0 then 0 else done * 100 / (done + more)
      AutomationFixtures.read[ManagersView.Steps](expected.toString) == progress.share &&
      progress.words == (if done + more == 0 then "no steps yet" else s"$done of ${done + more} steps")
    })

  test("managers offer the actions their state allows"):
    assertEquals(
      ManagersView.actions(ManagerInfo.State("active")),
      Vector(ManagersView.Action.Pause, ManagersView.Action.Stop)
    )
    assertEquals(
      ManagersView.actions(ManagerInfo.State("paused")),
      Vector(ManagersView.Action.Resume, ManagersView.Action.Stop)
    )
    assertEquals(ManagersView.actions(ManagerInfo.State("stopped")), Vector(ManagersView.Action.Resume))
    assertEquals(ManagersView.actions(ManagerInfo.State("future")), Vector.empty)

  test("decisions are shown oldest first, open ones only, ties by id"):
    val created = Gen.oneOf("2026-12-01T00:00:00Z", "2026-12-02T00:00:00Z", "2026-12-03T00:00:00Z")
    val one = for
      id <- Gen.choose(1L, 1000L)
      at <- created
      state <- Gen.oneOf("open", "approved")
    yield AutomationSamples.approvalOf(
      id = read[Approval.Id](id.toString),
      kind = Approval.Word("status-change"),
      createdAt = read[Approval.At](at),
      state = read[Approval.Word](state)
    )
    holds(Prop.forAll(Gen.listOf(one)) { approvals =>
      val ordered = DecisionsView.oldestFirst(approvals.toVector.distinctBy(_.id))
      ordered.forall(_.state == Approval.Word.open) &&
      ordered.map(approval => (DecisionsView.written(approval.createdAt), DecisionsView.written(approval.id).toLong)) ==
        ordered
          .map(approval => (DecisionsView.written(approval.createdAt), DecisionsView.written(approval.id).toLong))
          .sorted
    })

  test("a decision asks its question and points at what to read first"):
    val status = AutomationSamples.approval
    assertEquals(DecisionsView.question(status), "Status of smith2020: current → superseded?")
    assertEquals(
      DecisionsView.evidence(status),
      Vector(DecisionsView.Evidence.Page(label = "See the evidence", address = "/source/smith2020"))
    )
    val edge = status.modify(_.id).setTo(Approval.Id(2L)).modify(_.kind).setTo(Approval.Word("edge"))
    assertEquals(DecisionsView.evidence(edge).size, 2)
    val plan = status.modify(_.id).setTo(Approval.Id(3L)).modify(_.kind).setTo(Approval.Word("goal-plan"))
    assertEquals(
      DecisionsView.evidence(plan),
      Vector(DecisionsView.Evidence.Inside("Read the plan first", Route.GoalPage(Goal.Slug("smith2020"))))
    )
    assertEquals(DecisionsView.run(Approval.Run("not a run")), None)
    assert(DecisionsView.run(Approval.Run("6f1c2b0a-1d2e-4f3a-9b8c-7d6e5f4a3b2c")).isDefined)

  test("a model chain typed as text round-trips through the chain line"):
    val model = Gen.oneOf("claude-x", "gpt-y", "local/llama:8b", "a.b-c")
    holds(Prop.forAll(Gen.listOf(model)) { names =>
      val models = names.toVector.map(read[ModelsInfo.Model])
      ModelsView.chainInput(ModelsView.chainText(AutomationSamples.roleChainOf(models))) == models
    })
    assertEquals(ModelsView.chainInput(" a , b>c ,, "), Vector("a", "b", "c").map(read[ModelsInfo.Model]))

  test("a plan window is named in words as master names it, whatever spelling the provider reports"):
    assertEquals(ModelsView.windowWord("five_hour"), "5-hour limit")
    assertEquals(ModelsView.windowWord("seven_day"), "This week's limit")
    assertEquals(ModelsView.windowWord("10080m"), "This week's limit")
    assertEquals(ModelsView.windowWord("300m"), "5-hour limit")
    assertEquals(ModelsView.windowWord("1440m"), "Today's limit")
    assertEquals(ModelsView.windowWord("2d"), "2-day limit")
    assertEquals(ModelsView.windowWord("45m"), "45-minute limit")
    assertEquals(ModelsView.windowWord("claude/seven_day_opus"), "This week's limit (Opus)")
    assertEquals(ModelsView.windowWord("weird_kind"), "Weird kind")
    holds(Prop.forAll(Gen.choose(1L, 100000L))(minutes => ModelsView.windowWord(s"${minutes}m").endsWith("limit")))
    holds(Prop.forAll(Gen.choose(1L, 1000L)) { hours =>
      ModelsView.windowWord(s"${hours}h") == ModelsView.windowWord(s"${hours * 60}m") &&
      ModelsView.windowWord(s"${hours}d") == ModelsView.windowWord(s"${hours * 24}h")
    })

  test("the run page names its pipeline and state as master does and reads its parameters"):
    assertEquals(RunPage.pipelineLabel(RunInfo.Pipeline("compile-article")), "Write an article")
    assertEquals(RunPage.pipelineLabel(RunInfo.Pipeline("brand-new")), "Brand new")
    assertEquals(RunPage.stateLabel(RunInfo.Status("waiting")), "Waiting for a decision")
    assertEquals(RunPage.title(None), "Agent run")
    assertEquals(RunPage.usd("0.000000"), "0.0000")
    assertEquals(RunPage.usd("2"), "2.0000")
    assertEquals(RunPage.moment("2026-12-28T02:55:34.665230Z"), "2026-12-28 02:55")
    assertEquals(RunPage.moment("soon"), "soon")
    assertEquals(RunPage.parameters("""{"query":"a b","rounds":2}""").keySet, Set("query", "rounds"))
    assertEquals(RunPage.parameters("not json"), Map.empty)
    assertEquals(RunPage.parameters("[1]"), Map.empty)
    holds(Prop.forAll(Gen.choose(0L, 1000000L)) { cents =>
      val shown = RunPage.usd(BigDecimal(cents, 2).toString)
      shown.split('.').lift(1).exists(_.length == 4)
    })

  test("a proposal is read as master shows a plan and a draft, whatever extra fields it carries"):
    val draft = DecisionsView.fields(
      readFromString[Json](
        """{"kind":"concept","title":"T","section":"## S","cited":["a","b"],"filter":"search {q}",
          |"problems":["too long"],"notUsed":["x: off topic",{"citekey":"y","reason":"no claim"}],
          |"text":"## Body","extra":{"deep":[1,2]}}""".stripMargin
      )(using JsonCodec.jsonValueCodec)
    )
    assertEquals(DecisionsView.draftLine(draft), "concept · \"T\" · under ## S · cites 2 sources · search {q}")
    assertEquals(DecisionsView.lines(draft, "problems"), Vector("too long"))
    assertEquals(DecisionsView.lines(draft, "notUsed"), Vector("x: off topic", "y: no claim"))
    assertEquals(DecisionsView.text(draft, "text"), Some("## Body"))
    assertEquals(DecisionsView.text(draft, "missing"), None)
    val plan = DecisionsView.fields(
      readFromString[Json](
        """{"works":[{"doi":"10.1/x","year":2017,"inCorpus":true,"isOa":false}],"queries":["q"],"subGoals":[]}"""
      )(using JsonCodec.jsonValueCodec)
    )
    val work = DecisionsView.objects(plan, "works").head
    assertEquals(DecisionsView.text(work, "year"), Some("2017"))
    assert(DecisionsView.flag(work, "inCorpus") && !DecisionsView.flag(work, "isOa"))
    assertEquals(DecisionsView.objects(plan, "subGoals"), Vector.empty)
    assertEquals(DecisionsView.fields(readFromString[Json]("[1]")(using JsonCodec.jsonValueCodec)), Map.empty)
    assertEquals(DecisionsView.selfCheck(0), "The code self-check found nothing.")
    assert(DecisionsView.selfCheck(1).contains("1 problem after"))
    assert(DecisionsView.selfCheck(3).contains("3 problems after"))
    holds(Prop.forAll(Gen.listOf(Gen.alphaNumStr)) { texts =>
      val array = Json.Arr(texts.toVector.map(Json.Str(_)))
      DecisionsView.lines(Map("items" -> array), "items") == texts.toVector
    })

  test("a manager page names its manager, counts and settings in master's words"):
    assertEquals(ManagerPage.title(ManagerInfo.Id("review")), "Review manager")
    assertEquals(ManagerPage.title(ManagerInfo.Id("seed:bronze-age")), "Seeding manager · Bronze age")
    assertEquals(ManagerPage.title(ManagerInfo.Id("odd")), "Odd")
    assertEquals(
      ManagerPage.describe(
        Vector(
          ManagerInfo.Spec("maxRuns=4"),
          ManagerInfo.Spec("rounds=3"),
          ManagerInfo.Spec("cooldownMinutes=30"),
          ManagerInfo.Spec("dailyUsd=0"),
          ManagerInfo.Spec("other=1")
        )
      ),
      "4 at once · 3 rounds · cooldown 30 min"
    )
    assertEquals(ManagerPage.runs("1"), "1 run")
    assertEquals(ManagerPage.runs("5"), "5 runs")
    val dated = ManagerPage.patch(ManagerPage.hold, None, " 2026-11-01 ")
    assertEquals(dated.until, Some(ManagerInfo.Text("2026-11-01")))
    assertEquals(dated.untilSource, None)
    val sourced = ManagerPage.patch(ManagerPage.hold, None, "10.1000/xyz")
    assertEquals(sourced.until, None)
    assertEquals(sourced.untilSource, Some(ManagerInfo.Text("10.1000/xyz")))
    assertEquals(ManagerPage.patch(ManagerPage.skip, None, "").untilSource, None)

  test("a plan's floors read as limits, and a role name reads as words"):
    assertEquals(
      ModelsView.floorsText(read[QuotaInfo.Floors]("five_hour=25, seven_day=40")),
      "5-hour limit 25 %, this week's limit 40 %"
    )
    assertEquals(ModelsView.floorsText(read[QuotaInfo.Floors]("")), "")
    assertEquals(ModelsView.roleName(read[ModelsInfo.Role]("cold-reader")), "Cold reader")
    assertEquals(ModelsView.humanize("claude-code:sonnet"), "Claude code: sonnet")

  test("an allowance's use reads as master's: used, left, reserve and when it frees, over a share of the limit"):
    val use = AutomationSamples.limitUse
    assertEquals(ModelsView.usedPct(use), 75)
    assertEquals(ModelsView.useLine(use), "1500k used · 500k left · reserve 200k · frees 2026-12-21T00:00:00Z")
    val spent = use
      .modify(_.remaining)
      .setTo(read[ModelsInfo.Amount]("-10"))
      .modify(_.reserve)
      .setTo(read[ModelsInfo.Amount]("0"))
      .modify(_.freesAt)
      .setTo(None)
    assertEquals(ModelsView.usedPct(spent), 100)
    assertEquals(ModelsView.useLine(spent), "1500k used · -10 left")
    val empty = spent.modify(_.used).setTo(read[ModelsInfo.Amount]("0"))
    assertEquals(ModelsView.usedPct(empty), 100)
    assertEquals(
      ModelsView.measured(read[ModelsInfo.Amount]("1.5"), read[ModelsInfo.Limit]("5 usd/day")),
      "1.5000 USD"
    )
    assertEquals(ModelsView.measured(read[ModelsInfo.Amount]("3000000"), use.limit), "3M")
    holds(Prop.forAll(Gen.choose(0L, 10000000L), Gen.choose(-1000L, 10000000L)) { (used, left) =>
      val pct = ModelsView.usedPct(
        use
          .modify(_.used)
          .setTo(read[ModelsInfo.Amount](used.toString))
          .modify(_.remaining)
          .setTo(read[ModelsInfo.Amount](left.toString))
      )
      pct >= 0 && pct <= 100
    })

  test("an allowance below its reserve says until when, or that it does not free by itself"):
    val below = AutomationSamples.allowance.modify(_.usable).setTo(Some(ModelsInfo.Usability.Unusable))
    assertEquals(ModelsView.allowanceClass(below), Some(Class.IsPaused))
    assertEquals(ModelsView.allowanceClass(AutomationSamples.allowance), Some(Class.IsUsable))
    assertEquals(ModelsView.belowReserve(below), " · below its reserve (does not free by itself)")
    assertEquals(
      ModelsView.belowReserve(below.modify(_.freesAt).setTo(AutomationSamples.limitUse.freesAt)),
      " · below its reserve until 2026-12-21T00:00:00Z"
    )

  test("the top bar's pills say what the agents do and how many decisions wait"):
    assertEquals(
      TopPills.agentsLine(Some(AutopilotInfo.Mode("pause")), Some(RunInfo.Count(0))),
      "Agents paused · 0 running"
    )
    assertEquals(
      TopPills.agentsLine(Some(AutopilotInfo.Mode("working")), Some(RunInfo.Count(3))),
      "Agents working · 3 running"
    )
    assertEquals(TopPills.agentsLine(None, None), "Agents")
    assert(TopPills.busy(Some(RunInfo.Count(2))) && !TopPills.busy(Some(RunInfo.Count(0))) && !TopPills.busy(None))
    assertEquals(TopPills.decisionsLine(Some(Approval.Count(4))), Some("4 need your decision"))
    assertEquals(TopPills.decisionsLine(Some(Approval.Count(1))), Some("1 needs your decision"))
    assertEquals(TopPills.decisionsLine(Some(Approval.Count(0))), None)
    assertEquals(TopPills.decisionsLine(None), None)
    assertEquals(TopPills.decisionsShort(Some(Approval.Count(4))), "4 need you")
    assert(TopPills.paused(Some(AutopilotInfo.Mode("pause")), Some(RunInfo.Count(2))))
    assert(TopPills.paused(Some(AutopilotInfo.Mode("finish")), Some(RunInfo.Count(0))))
    assert(!TopPills.paused(Some(AutopilotInfo.Mode("finish")), Some(RunInfo.Count(1))))
    assert(!TopPills.paused(Some(AutopilotInfo.Mode("working")), Some(RunInfo.Count(0))))

  test("the decisions page reads its counts, its waits and its bulk question as master's"):
    assertEquals(DecisionsView.grouped(3692), "3,692")
    assertEquals(DecisionsView.grouped(12), "12")
    assertEquals(DecisionsView.waited(Duration.ofMinutes(5)), "less than an hour")
    assertEquals(DecisionsView.waited(Duration.ofHours(1)), "1 hour")
    assertEquals(DecisionsView.waited(Duration.ofHours(30)), "30 hours")
    assertEquals(DecisionsView.waited(Duration.ofDays(57)), "57 days")
    val page = Approval.Page(
      approvals = Vector.empty,
      next = None,
      states = Vector(
        Approval.Facet(value = Approval.Word("open"), count = Approval.Count(264)),
        Approval.Facet(value = Approval.Word("approved"), count = Approval.Count(3695))
      ),
      kinds = Vector.empty,
      decidedBy = Vector.empty
    )
    assertEquals(DecisionsView.countOf(page, Approval.Word.open), " 264")
    assertEquals(DecisionsView.countOf(page, Approval.Word("all")), " 3,959")
    assertEquals(DecisionsView.countOf(page, Approval.Word("failed")), "")
    assertEquals(
      DecisionsView.heading(100, page, Approval.Word.open, Some(Approval.Word("edge"))),
      "Latest 100 of 264 approvals · Needs a decision · Link two sources"
    )
    val two = Vector(AutomationSamples.approval, AutomationSamples.approval.modify(_.id).setTo(Approval.Id(2L)))
    assertEquals(
      DecisionsView.confirmText(Approval.Word("approve"), two),
      "Approve 2 approvals (2 change a source's status)?"
    )
    assertEquals(DecisionsView.stateLabel(Approval.Word.open), "Needs a decision")
    assertEquals(DecisionsView.kindLabel(Approval.Word("article-publish")), "Make an article readable")
