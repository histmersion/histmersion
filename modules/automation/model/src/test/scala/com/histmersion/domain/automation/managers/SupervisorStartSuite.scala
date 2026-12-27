package com.histmersion
package domain.automation.managers

import domain.automation.agents.{
  Engine,
  Lease,
  LeaseService,
  RunErrors,
  RunService,
  RunState,
  RunSteps,
  RunWatchdog,
  StepAttempt,
  StepJournal
}
import domain.automation.focus.FocusService
import domain.automation.models.{Budgets, Usage}
import domain.automation.scheduler.{Pass, Ranking, SchedulerService, Snapshot}
import domain.automation.subjects.Goal
import domain.automation.workflows.{ManagerKindDefinition, ObjectiveProgress, WorkflowDefinition}
import domain.kernel.creator.Creator
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.principal.{Principal, SystemRole}
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.database.{SharedMemory, SharedState}
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}

import scala.caps.SharedCapability

final class SupervisorStartSuite extends FunSuite:
  import SupervisorStartSuite.*

  private given Creator = Creator.unrecorded

  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  test("H1: a manager's run starts through the engine: validated, specified, versioned and budgeted"):
    val world = World()
    world.manager(None, None)
    val first = world.item("source-a")
    val report = ok(world.supervisor.tick(world.lease))
    assertEquals(report.started, Vector(first.id))
    val started = ok(world.managers.item(first.id))
    val run = ok(world.runs.found(started.run.getOrElse(fail("no run"))))
    assertEquals(run.state, RunState.Queued)
    assertEquals(run.row.specification.version, Some(RunJobs.Version(3)))
    assertEquals(run.row.specification.targetKind, Some(RunJobs.TargetKind("source")))
    assertEquals(run.row.specification.budgetTokens, Some(RunJobs.BudgetTokens(400L)))
    assertEquals(run.row.specification.budgetUsd, Some(Manager.Config.Usd.budget(Manager.Config.Usd(0.5))))
    assertEquals(run.row.specification.manager, Some(RunJobs.Manager("scripted")))
    assertEquals(run.row.starter, Some(Principal.System(SystemRole.ResearchKinds)))
    assertEquals(world.admitted.get(), Vector(run.row.id))

  test("H1: a start the workflow refuses backs the item off and records it; the round goes on with the rest"):
    val world = World()
    world.manager(None, None)
    val refused = world.item("refused")
    val next = world.item("source-b")
    val report = ok(world.supervisor.tick(world.lease))
    assertEquals(report.failures, Vector.empty)
    assertEquals(report.started, Vector(next.id))
    val backedOff = ok(world.managers.item(refused.id))
    assertEquals(
      (backedOff.status, backedOff.failures, backedOff.run),
      (Manager.Item.Status.Pending, Manager.Item.Failures(1), None)
    )
    assert(backedOff.notBefore.isDefined)
    assertEquals(ok(world.runs.listed).map(_.row.target), Vector(RunJobs.Target("source-b")))

  test("H1: when the manager's bookkeeping after the start fails, the run and its admission are rolled back"):
    val world = World()
    val admitted = ok(world.engine.admit(world.request("source-a")))
    val failed = world.engine.started(world.lease, admitted)(_ => Left(NonEmptyVector.one(Scripted.Refused)))
    assertEquals(failed, Left(NonEmptyVector.one(Scripted.Refused)))
    assertEquals(ok(world.runs.listed), Vector.empty)
    assertEquals(world.admitted.get(), Vector.empty)
    assertEquals(world.released.get().size, 1)

  test("M4: with the lease lost, a due cron neither fires nor reschedules and the supervisor writes nothing"):
    val world = World()
    world.manager(Some(Cron.Text("@daily")), Some(Timed.firing(Instant.parse("2026-11-01T00:00:00Z"))))
    val _ = ok(world.leases.takeOver(Lease.Name.agents, Lease.Owner("someone-else"), Lease.Ttl(300L)))
    val report = ok(world.supervisor.tick(world.lease))
    assertEquals(report.fired, Vector.empty)
    assert(report.failures.nonEmpty)
    val after = ok(world.managers.found(Manager.Id("scripted")))
    assertEquals(after.nextTick, Some(Timed.firing(Instant.parse("2026-11-01T00:00:00Z"))))
    assertEquals(ok(world.managers.events(Manager.Id("scripted"), None, Manager.Event.Limit(5))), Vector.empty)

  test("M4: a cron fire whose items cannot be added rolls back whole: no schedule move, no event, fired again later"):
    val world = World(failingFire = true)
    world.manager(Some(Cron.Text("@daily")), Some(Timed.firing(Instant.parse("2026-11-01T00:00:00Z"))))
    val report = ok(world.supervisor.tick(world.lease))
    assertEquals(report.fired, Vector.empty)
    assertEquals(report.failures.flatMap(_.manager), Vector(Manager.Id("scripted")))
    val after = ok(world.managers.found(Manager.Id("scripted")))
    assertEquals(after.nextTick, Some(Timed.firing(Instant.parse("2026-11-01T00:00:00Z"))))
    assertEquals(ok(world.managers.events(Manager.Id("scripted"), None, Manager.Event.Limit(5))), Vector.empty)

  test("M4: a due cron fires once: the schedule moves with its event, and the next tick does not fire again"):
    val world = World()
    world.manager(Some(Cron.Text("@daily")), Some(Timed.firing(Instant.parse("2026-11-01T00:00:00Z"))))
    assertEquals(ok(world.supervisor.tick(world.lease)).fired, Vector(Manager.Id("scripted")))
    assertEquals(ok(world.supervisor.tick(world.lease)).fired, Vector.empty)
    assertEquals(
      ok(world.managers.events(Manager.Id("scripted"), None, Manager.Event.Limit(5))).map(_.kind),
      Vector(Manager.Event.Kind.Fired)
    )

  test(
    "a pending item whose run master finished and evaluated is queued work: never settled from that run, started anew"
  ):
    val world = World()
    world.manager(None, None)
    val item = world.item("propose-a")
    val _ = ok(world.supervisor.tick(world.lease))
    val finished = ok(world.managers.item(item.id)).run.getOrElse(fail("no run"))
    val _ = ok(world.runs.transition(world.lease, finished, expected = RunState.Queued, to = RunState.Running))
    val _ = ok(world.runs.transition(world.lease, finished, expected = RunState.Running, to = RunState.Done))
    val carried = ok(
      world.managers.transition(
        item.id,
        Manager.Item.Status.Active,
        Manager.Item.Change
          .of(ok(world.managers.item(item.id)))
          .modify(_.status)
          .setTo(Manager.Item.Status.Pending)
          .modify(_.evaluated)
          .setTo(Some(finished)),
        Manager.Item.Status.Move.Proceed
      )
    )
    assertEquals(
      (carried.status, carried.run, carried.evaluated),
      (Manager.Item.Status.Pending, Some(finished), Some(finished))
    )
    val report = ok(world.supervisor.tick(world.lease))
    assertEquals(report.evaluated, Vector.empty)
    assertEquals(report.started, Vector(item.id))
    val after = ok(world.managers.item(item.id))
    assertEquals(after.status, Manager.Item.Status.Active)
    assert(after.run.exists(_ != finished), after.run)
    assertEquals(after.evaluated, Some(finished))
    assertEquals(after.outcome, carried.outcome)
    assertEquals(ok(world.runs.found(finished)).state, RunState.Done)
    assertEquals(
      ok(world.managers.events(Manager.Id("scripted"), None, Manager.Event.Limit(10))).map(_.kind),
      Vector(Manager.Event.Kind.Started, Manager.Event.Kind.Started)
    )

object SupervisorStartSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC)

  object Amounts extends Newtype[BigDecimal, Pure]:
    def usd(raw: BigDecimal): Budgets.Usd = Budgets.Usd.lift.carried(carry(raw))

  object Timed extends Newtype[Instant, Pure]:
    def firing(raw: Instant): Cron.Time = Cron.Time.lift.carried(carry(raw))

  final class World(failingFire: Boolean = false)(using Creator) extends SharedCapability:
    val memory: SharedMemory = SharedMemory()
    val leases: LeaseService = LeaseService.InMemory(memory.cell(Map.empty), clock)
    val lease: Lease =
      leases
        .takeOver(Lease.Name.agents, Lease.Owner("holder:1"), Lease.Ttl(300L))
        .fold(p => throw Problem.Raised(p), identity)
    val runs: RunService = RunService.InMemory(
      RunJobs.InMemory(memory.cell(Map.empty)),
      leases,
      clock,
      IdSource.counting(clock.instant()),
      documents
    )
    val managers: ManagerService = ManagerService.InMemory(memory.cell(ManagerState.empty), _ => Right(false), clock)
    val admitted: SharedState[Vector[Id[RunJobs.Row]]] = memory.cell(Vector.empty)
    val released: SharedState[Vector[Id[RunJobs.Row]]] = memory.cell(Vector.empty)
    private val journal =
      StepJournal.InMemory(memory.cell(Vector.empty), runs, failures = failureDocuments, leases = leases)
    private val workflows = new Engine.Workflows:
      def pipelines: Set[RunJobs.Pipeline] = Set(RunJobs.Pipeline("scripted"))
      override def validate(request: RunService.Request): Either[Problems, RunService.Request] =
        if request.target == RunJobs.Target("refused") then Left(NonEmptyVector.one(Scripted.Refused))
        else Right(request)
      override def specification(request: RunService.Request): RunJobs.Specification =
        request.specification.modify(_.targetKind).setTo(Some(RunJobs.TargetKind("source")))
      override def version(pipeline: RunJobs.Pipeline): Option[RunJobs.Version] = Some(RunJobs.Version(3))
      override def queued(record: RunService.Record): Either[Problems, Option[Engine.Admission]] =
        val _ = admitted.updateAndGet(_ :+ record.row.id)
        Right(None)
      override def released(record: RunService.Record, receipt: Option[Engine.Admission]): Unit =
        val _ = World.this.released.updateAndGet(_ :+ record.row.id)
      def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] = Right(())
    val engine: Engine = Engine(runs, journal, leases, workflows, clock, memory, errors, supervision)
    private val kind = Scripted(failingFire)
    private val scheduler = SchedulerService.InMemory(
      memory.cell(Option.empty[SchedulerService.Chosen]),
      Snapshots(managers, runs, Vector(kind)),
      settings,
      clock
    )
    val supervisor: Supervisor = Supervisor(
      managers,
      runs,
      engine,
      leases,
      ScheduleService.InMemory(memory.cell(Vector.empty), memory, managers, clock),
      Vector(kind),
      _ => Right(ManagerKindDefinition.Decided.Open),
      _ => Right(()),
      scheduler,
      Supervisor.Settings(
        Manager.Retries(
          base = Manager.Config.Minutes(5),
          cap = Manager.Config.Minutes(60),
          maxFailures = Manager.Config.Count(3)
        ),
        keepEvents = Duration.ofDays(30)
      ),
      new Supervisor.Caps:
        def run: Either[Problems, Budgets.PerRun] =
          Right(Budgets.PerRun(Amounts.usd(BigDecimal(2)), Usage.Tokens(400L)))
      ,
      clock,
      Supervisor.Sources.none
    )

    def manager(cron: Option[Cron.Text], nextTick: Option[Cron.Time]): Unit =
      val _ = managers
        .create(
          ManagerService.Created(
            Manager.Id("scripted"),
            Scripted.kind,
            Option.empty[Goal.Slug],
            Manager.State.Active,
            Manager.PauseRuns(literal = false),
            Manager.Config.empty,
            cron,
            nextTick
          )
        )
        .fold(p => throw Problem.Raised(p), identity)

    def item(target: String): Manager.Item =
      managers
        .add(Scripted.added(Manager.Id("scripted"), Named.target(target)))
        .fold(p => throw Problem.Raised(p), identity)

    def request(target: String): RunService.Request =
      RunService.Request(
        RunJobs.Pipeline("scripted"),
        RunJobs.Target.lift.carried(Named.target(target)),
        RunJobs.Document("{}"),
        RunJobs.Dry.No
      )

  object Named extends Newtype[String, Pure]:
    def target(raw: String): Manager.Item.Target = Manager.Item.Target.lift.carried(carry(raw))

  final class Scripted(failingFire: Boolean) extends ManagerKindDefinition:
    def kind: ManagerKindDefinition.Kind = Scripted.kind
    def items: Vector[ManagerKindDefinition.ItemKind] = Vector(
      ManagerKindDefinition.ItemKind(
        Scripted.item,
        ManagerKindDefinition.Work.Pipeline(WorkflowDefinition.Id("scripted")),
        Scripted.job,
        ManagerKindDefinition.ItemKind.Model.NoModel,
        Vector.empty,
        Vector.empty
      )
    )
    def settingsKeys: Vector[ManagerKindDefinition.SettingKey] = Vector.empty
    def creator: Creator = Creator.unrecorded
    def actsAs: SystemRole = SystemRole.ResearchKinds
    def cron: Option[Cron.Text] = None
    def defaults: Manager.Config = Manager.Config.empty
    def target(item: ManagerKindDefinition.Item, asked: Manager.Item.Target): Either[Problems, Manager.Item.Target] =
      Right(asked)
    def expand(
        manager: Manager,
        item: ManagerKindDefinition.Item,
        asked: Vector[Manager.Item.Target],
        site: ManagerKindDefinition.Site
    ): Either[Problems, ManagerKindDefinition.Expansion] =
      Right(ManagerKindDefinition.Expansion(Vector.empty, Vector.empty))
    def added(manager: Manager, item: Manager.Item, site: ManagerKindDefinition.Site): Either[Problems, Unit] =
      Right(())
    def refill(manager: Manager, site: ManagerKindDefinition.Site): Either[Problems, Vector[Manager.Item.Added]] =
      Right(Vector.empty)
    def evaluate(
        manager: Manager,
        item: Manager.Item,
        settled: ManagerKindDefinition.Settled,
        site: ManagerKindDefinition.Site
    ): Either[Problems, ManagerKindDefinition.Verdict] =
      Right(ManagerKindDefinition.Verdict.Finished(Manager.Item.Outcome("done"), item.state))
    def afterDone(manager: Manager, item: Manager.Item, site: ManagerKindDefinition.Site): Either[Problems, Unit] =
      Right(())
    def marks(item: Manager.Item): Vector[ManagerKindDefinition.Mark] = Vector.empty
    def fire(
        manager: Manager,
        site: ManagerKindDefinition.Site
    ): Either[Problems, Vector[Manager.Item.Added]] =
      Right(
        if failingFire then
          Vector(
            Scripted.added(manager.id, Named.target("fired")),
            Scripted.added(Manager.Id("missing"), Named.target("fired"))
          )
        else Vector.empty
      )
    def dispatch(
        manager: Manager,
        item: Manager.Item,
        site: ManagerKindDefinition.Site
    ): Either[Problems, ManagerKindDefinition.Dispatch] =
      Right(
        ManagerKindDefinition.Dispatch.Start(
          WorkflowDefinition.Id("scripted"),
          item.state,
          RunJobs.Document("{}"),
          Some(Manager.Config.Usd.budget(Manager.Config.Usd(0.5)))
        )
      )

  object Scripted:
    def kind: ManagerKindDefinition.Kind = ManagerKindDefinition.Kind("scripted")
    def item: ManagerKindDefinition.Item = ManagerKindDefinition.Item("scripted-item")
    def job: ManagerKindDefinition.JobType = ManagerKindDefinition.JobType(
      ManagerKindDefinition.JobType.Wire("scripted"),
      ManagerKindDefinition.JobType.Label("scripted"),
      ManagerKindDefinition.JobType.Priority(1),
      ManagerKindDefinition.JobType.Weight(1)
    )
    def added(manager: Manager.Id, target: Manager.Item.Target): Manager.Item.Added = Manager.Item.Added(
      Manager.Item.Key(manager, item, target),
      Manager.Item.Priority(0),
      None,
      Manager.Item.State.empty,
      Manager.Item.Origin.Selection
    )

    case object Refused extends Problem:
      def outcome: Outcome = Outcome.Usage

  final private class Snapshots(managers: ManagerService, runs: RunService, kinds: Vector[ManagerKindDefinition])
      extends SchedulerService.Snapshots:
    def read(window: Ranking.Slots): Either[Problems, Snapshot.Read] =
      for
        listed <- managers.listed
        items <- managers.unsettled
        settled <- managers.settled(
          kinds.flatMap(_.items).map(_.name).toSet,
          SettledItems.Window.lift.rewrapped(window)
        )
        records <- runs.listed
      yield Snapshot.Read(
        managers = listed,
        items = items,
        runs = records,
        kinds = kinds,
        focus = FocusService.State.empty,
        goals = Vector.empty,
        facts = Map.empty[Goal.Slug, ObjectiveProgress.Facts],
        drain = Pass.Drain.Working,
        settled = settled
      )
    def item(id: Manager.Item.Id): Either[Problems, Manager.Item] = managers.item(id)
    def manager(id: Manager.Id): Either[Problems, Manager] = managers.found(id)
    def run(item: Manager.Item): Either[Problems, Option[RunService.Record]] =
      item.run.fold[Either[Problems, Option[RunService.Record]]](Right(None))(id => runs.found(id).map(Some(_)))

  private def settings: SchedulerService.Settings =
    SchedulerService.Settings(
      ranking = Ranking.Settings(
        strategy = Ranking.Strategy.TypeBalanced,
        agingHours = Ranking.Hours(24),
        maxWaitHours = Ranking.Hours(72),
        minShare = Ranking.Permille(0),
        gatheringSlots = Ranking.Slots.none,
        priorities = Map.empty,
        weights = Map.empty
      ),
      maxRuns = Pass.Places(5),
      overcommit = Pass.Percent(200),
      limits = Snapshot.Limits(
        managerRuns = Pass.Places(5),
        minSources = ObjectiveProgress.Count(1),
        shareWindow = Ranking.Slots(100)
      )
    )

  private def documents: RunService.Documents = new RunService.Documents:
    def canonical(document: RunJobs.Document): Either[Problems, RunJobs.Document] = Right(document)

  private def failureDocuments: StepJournal.Failures = new StepJournal.Failures:
    def written(error: StepAttempt.Error): RunJobs.Entries = RunJobs.Entries.lift.carried(error)
    def read(document: RunJobs.Entries): Option[StepAttempt.Error] = Some(StepAttempt.Error.lift.carried(document))

  private def supervision: Live[RunWatchdog.Settings] = Live.fixed(
    RunWatchdog.Settings(
      stall = Duration.ofDays(1),
      resume = Duration.ofMinutes(1),
      maximum = RunWatchdog.Maximum(3),
      heartbeat = Duration.ofSeconds(30),
      interruptedResume = Duration.ofMinutes(1)
    )
  )

  private def errors: RunErrors = new RunErrors:
    def failed(problems: Problems): StepAttempt.Error = StepAttempt.Error("the code step failed")
    def entries(problems: Problems): RunJobs.Entries =
      RunJobs.Entries.lift.carried(StepAttempt.Error("the code step failed"))
    def unexpected(failure: Throwable): Problems = throw failure
    def interrupted: RunJobs.Entries = RunJobs.Entries("[]")
    def halted(halt: RunSteps.Halt): RunJobs.Entries = RunJobs.Entries("[]")
