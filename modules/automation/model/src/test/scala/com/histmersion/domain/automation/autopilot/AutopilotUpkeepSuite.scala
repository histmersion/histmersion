package com.histmersion
package domain.automation.autopilot

import domain.automation.goals.{GoalRecordService, GoalService}
import domain.automation.managers.{Cron, Manager, ManagerService, ManagerState}
import domain.automation.subjects.{Goal, Subject}
import domain.automation.workflows.{Housework, ObjectiveProgress}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.data.exchange.Carried
import util.database.SharedMemory
import util.identity.{IdentityExchange, Ids, Origin}
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.util.Random

final class AutopilotUpkeepSuite extends FunSuite:
  private val clock = Clock.fixed(Instant.parse("2026-12-23T10:00:00Z"), ZoneOffset.UTC)
  private val walls = Goal.Slug("zq-walls")

  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private val settings = AutopilotUpkeep.Settings(
    ensureMinutes = AutopilotPolicy.Minutes(5),
    policy = AutopilotPolicy.Settings(
      watchCron = Cron.Text("@weekly"),
      seedCron = Cron.Text("@weekly"),
      finishedWatchCron = Cron.Text("@monthly"),
      watchIngestPerDay = AutopilotPolicy.Count(5),
      extendMinNew = AutopilotPolicy.Count(3)
    ),
    nextArticleHours = AutopilotPolicy.Hours(24)
  )

  final private class World(progress: Map[Goal.Slug, ObjectiveProgress.Facts], paused: Vector[Manager.Id]):
    private val memory = SharedMemory()
    private val goalState = memory.cell(GoalService.State.empty)
    private val identity = IdentityExchange.InMemory(memory.cell(IdentityExchange.State.empty))
    private val site = Carried.Site(
      clock,
      Ids(clock, Random(61)),
      Id.v7[Origin](Instant.parse("2026-12-05T10:00:00Z"), Id.Random(high = 1L, low = 2L))
    )
    val goals: GoalService = GoalService.InMemory(goalState, identity, site)
    val records: GoalRecordService = GoalRecordService.InMemory(goalState, identity, site)
    val managers: ManagerService =
      ManagerService.InMemory(memory.cell(ManagerState.empty), ManagerService.Goals.over(goals), clock)
    val autopilot: AutopilotService =
      AutopilotService.InMemory(
        memory.cell(
          AutopilotService.Record.off
            .modify(_.switch)
            .setTo(AutopilotService.Switch.On)
            .modify(_.paused)
            .setTo(paused)
        ),
        clock
      )
    private val objective = new ObjectiveProgress:
      def objective: ObjectiveProgress.Objective = ObjectiveProgress.Objective("test")
      def linked: Either[Problems, Map[Goal.Slug, Vector[Subject]]] = Right(Map.empty)
      def finished(subjects: Set[Subject]): Either[Problems, Set[Subject]] = Right(Set.empty)
      def facts(goals: Set[Goal.Slug]): Either[Problems, Map[Goal.Slug, ObjectiveProgress.Facts]] =
        Right(progress.filter((goal, _) => goals.contains(goal)))
    val upkeep: AutopilotUpkeep =
      AutopilotUpkeep(managers, goals, records, Vector(objective), autopilot, Live.fixed(settings))

    def goal(slug: Goal.Slug, status: Goal.Status): Unit =
      val _ = ok(
        records.put(
          slug,
          GoalRecordService.Put(
            Goal.Title("Walls"),
            status,
            None,
            Vector.empty,
            Vector.empty,
            start = None,
            end = None,
            None
          )
        )(using Creator.unrecorded)
      )

    def status(slug: Goal.Slug): Goal.Status =
      ok(goals.snapshot).goals.find(_.goal.slug == slug).fold(fail("no goal"))(_.goal.status)

    def items(id: Manager.Id): Vector[Manager.Item] = ok(managers.items(id, Set.empty))

    def run: Housework.Done = ok(upkeep.run(facts(None)))

  private def facts(last: Option[AutopilotService.At]): Housework.Facts = Housework.Facts(
    now = AutopilotService.At.now(clock),
    last = last,
    switch = AutopilotService.Switch.On,
    drainage = AutoDecisions.Drainage.Working,
    quiet = Housework.Quiet.Idle
  )

  private def none: Map[Goal.Slug, ObjectiveProgress.Facts] = Map.empty

  test(
    "ensure gives an unplanned goal its seeding manager with a plan-goal item and a legal auto-ingest watcher, once"
  ):
    val world = World(none, Vector.empty)
    world.goal(walls, Goal.Status.Planned)
    val _ = world.run
    val seed = ok(world.managers.found(AutopilotPolicy.seedOf(walls)))
    val watch = ok(world.managers.found(AutopilotPolicy.watchOf(walls)))
    assertEquals(seed.state, Manager.State.Active)
    assertEquals(seed.cron, Some(AutopilotPolicy.stagger(Cron.Text("@weekly"), seed.id)))
    assertEquals(world.items(seed.id).map(_.kind), Vector(AutopilotUpkeep.planGoal))
    assertEquals(watch.config.autoIngest, Some(Manager.Config.Flag(literal = true)))
    assertEquals(watch.config.autoIngestPerDay, Some(Manager.Config.Count(5)))
    val managers = ok(world.managers.listed)
    val _ = world.run
    assertEquals(ok(world.managers.listed), managers)
    assertEquals(world.items(seed.id).size, 1)

  test("advance moves a managed goal to seeding, then to reviewed from its facts, and never back"):
    val reviewed = Map(
      walls -> ObjectiveProgress.Facts(
        sources = ObjectiveProgress.Count(4),
        articles = ObjectiveProgress.Count(2),
        unreviewed = ObjectiveProgress.Count(0),
        compileOpen = ObjectiveProgress.Count(0)
      )
    )
    val seeding = World(none, Vector.empty)
    seeding.goal(walls, Goal.Status.Planned)
    val _ = seeding.run
    assertEquals(seeding.status(walls), Goal.Status.Seeding)
    val done = World(reviewed, Vector.empty)
    done.goal(walls, Goal.Status.Seeding)
    val _ = done.run
    assertEquals(done.status(walls), Goal.Status.Reviewed)
    val kept = World(none, Vector.empty)
    kept.goal(walls, Goal.Status.Reviewed)
    val _ = kept.run
    assertEquals(kept.status(walls), Goal.Status.Reviewed)

  test("a goal whose articles are all compiled and reviewed gets its next proposal once, while it is open"):
    val finished = Map(
      walls -> ObjectiveProgress.Facts(
        sources = ObjectiveProgress.Count(4),
        articles = ObjectiveProgress.Count(1),
        unreviewed = ObjectiveProgress.Count(0),
        compileOpen = ObjectiveProgress.Count(0)
      )
    )
    val world = World(finished, Vector.empty)
    world.goal(walls, Goal.Status.Compiled)
    val _ = world.run
    val proposals = world.items(AutopilotPolicy.seedOf(walls)).filter(_.kind == AutopilotUpkeep.propose)
    assertEquals(proposals.map(_.status), Vector(Manager.Item.Status.Pending))
    val _ = world.run
    assertEquals(world.items(AutopilotPolicy.seedOf(walls)).count(_.kind == AutopilotUpkeep.propose), 1)

  test("only the managers the autopilot paused are resumed; a person's pause is kept"):
    val world = World(none, Vector(AutopilotPolicy.watchOf(walls)))
    world.goal(walls, Goal.Status.Planned)
    val _ = world.run
    val seed = AutopilotPolicy.seedOf(walls)
    val watch = AutopilotPolicy.watchOf(walls)
    for id <- Vector(seed, watch) do
      val _ = ok(
        world.managers.moved(
          id,
          expected = Manager.State.Active,
          to = Manager.State.Paused,
          pauseRuns = Manager.PauseRuns(literal = false)
        )
      )
    val _ = world.run
    assertEquals(ok(world.managers.found(watch)).state, Manager.State.Active)
    assertEquals(ok(world.managers.found(seed)).state, Manager.State.Paused)

  test("ensure is due every ensure-minutes while the autopilot works, never while off or draining"):
    val world = World(none, Vector.empty)
    val now = AutopilotService.At.now(clock)
    assertEquals(world.upkeep.due(facts(None)), Housework.Due.Now)
    assertEquals(world.upkeep.due(facts(Some(now))), Housework.Due.Later)
    val earlier = AutopilotService.At.now(Clock.offset(clock, Duration.ofMinutes(-5)))
    assertEquals(world.upkeep.due(facts(Some(earlier))), Housework.Due.Now)
    assertEquals(
      world.upkeep.due(facts(None).modify(_.switch).setTo(AutopilotService.Switch.Off)),
      Housework.Due.Later
    )
    assertEquals(
      world.upkeep.due(facts(None).modify(_.drainage).setTo(AutoDecisions.Drainage.Draining)),
      Housework.Due.Later
    )
