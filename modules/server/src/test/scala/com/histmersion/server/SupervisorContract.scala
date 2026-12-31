package com.histmersion
package server

import domain.automation.agents.{
  Engine as RunEngine,
  Lease,
  LeaseService,
  RunService,
  RunState,
  RunSteps,
  StepJournal,
  StoredStepFailures
}
import domain.automation.autopilot.Housekeeper
import domain.automation.managers.{Cron, Manager, ManagerService, RaisedTasks, ScheduleService, Supervisor}
import domain.automation.models.{Budgets, Usage}
import domain.automation.scheduler.{Pass, SchedulerService}
import domain.automation.subjects.{Approval, Goal}
import domain.automation.workflows.{Housework, ManagerKindDefinition, WorkflowDefinition}
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.principal.{Principal, SystemRole}
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.database.SharedMemory
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Scope

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Duration, Instant}
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

abstract class SupervisorContract extends SchedulerServiceContract:
  import SupervisorContract.*

  private given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Cli))

  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  protected def supervisor(
      engine: Engine,
      kind: ManagerKindDefinition,
      decided: Map[Approval.Id, ManagerKindDefinition.Decided],
      present: Set[Manager.Item.Hold.Source] = Set.empty
  ): Supervisor =
    Supervisor(
      engine.managers,
      engine.runs,
      SupervisorContract.starts(engine.runs, engine.leases, Vector(kind)),
      engine.leases,
      engine.schedules,
      Vector(kind),
      id => Right(decided.getOrElse(id, ManagerKindDefinition.Decided.Open)),
      RaisedTasks(engine.queues, summon[Creator]),
      engine.strategies.service(
        SchedulerFixture.Snapshots(engine.managers, engine.runs, Vector(kind), Vector.empty, Pass.Drain.Working),
        SchedulerFixture.settings(maxRuns = Pass.Places(1), managerRuns = Pass.Places(5))
      ),
      Supervisor.Settings(
        Manager.Retries(
          base = Manager.Config.Minutes(5),
          cap = Manager.Config.Minutes(60),
          maxFailures = Manager.Config.Count(2)
        ),
        keepEvents = Duration.ofDays(30)
      ),
      SupervisorContract.caps,
      TestComposition.clock,
      held => Right(held.intersect(present))
    )

  private def active(engine: Engine, cron: Option[Cron.Text], nextTick: Option[Cron.Time]): Manager =
    val _ = ok(
      engine.managers.create(
        ManagerService.Created(
          Manager.Id("review"),
          ManagerKindDefinition.Kind("scripted"),
          Option.empty[Goal.Slug],
          Manager.State.Active,
          Manager.PauseRuns(literal = false),
          Manager.Config.empty,
          cron,
          nextTick
        )
      )
    )
    ok(engine.managers.found(Manager.Id("review")))

  private def item(engine: Engine, target: String): Manager.Item =
    ok(engine.managers.add(Scripted.added(Named.target(target))))

  private def status(engine: Engine, id: Manager.Item.Id): Manager.Item.Status = ok(engine.managers.item(id)).status

  test("the tick does the housework round once, between upkeep and dispatch, and reports its turns or failure"):
    withEngine { engine =>
      val _ = active(engine, None, None)
      val rounds = AtomicInteger(0)
      val turn = Housekeeper.Turn.Started(
        Housework.Name("backup"),
        Housework.Done.Enqueued(Housework.Note("backup started"))
      )
      val chores = new Supervisor.Chores:
        def round: Either[Problems, Vector[Housekeeper.Turn]] =
          val _ = rounds.incrementAndGet()
          Right(Vector(turn))
      val report = ok(supervisor(engine, Scripted(), Map.empty).tick(engine.lease, chores))
      assertEquals((rounds.get(), report.housework, report.failures), (1, Vector(turn), Vector.empty))
      val refusing = new Supervisor.Chores:
        def round: Either[Problems, Vector[Housekeeper.Turn]] =
          Left(NonEmptyVector.one(HouseworkContract.Refused.Scripted))
      val failed = ok(supervisor(engine, Scripted(), Map.empty).tick(engine.lease, refusing))
      assertEquals(failed.housework, Vector.empty)
      assertEquals(failed.failures.map(_.manager), Vector(None))
    }

  test("a dispatch queues the run, moves the item, uses the hints and records the event in one scope"):
    withEngine { engine =>
      val _ = active(engine, None, None)
      val first = item(engine, "a")
      val second = item(engine, "b")
      val once = ok(
        engine.managers.hinted(
          Manager.Hint.Written(
            Manager.Id("review"),
            None,
            Named.hint("look at Ostia"),
            None,
            Manager.Hint.Author("owner"),
            Manager.Hint.Standing.Once
          )
        )
      )
      val report = ok(supervisor(engine, Scripted(), Map.empty).tick(engine.lease))
      assertEquals(report.started, Vector(first.id))
      assertEquals(status(engine, second.id), Manager.Item.Status.Pending)
      val started = ok(engine.managers.item(first.id))
      val run = ok(engine.runs.found(started.run.getOrElse(fail("no run"))))
      assertEquals(run.state, RunState.Queued)
      assertEquals(run.row.starter, Some(Principal.System(SystemRole.LibraryHousework)))
      assertEquals(run.row.specification.managerItem, Some(RunJobs.ManagerItem.lift.rewrapped(first.id)))
      assertEquals(run.row.pipeline, RunJobs.Pipeline("scripted"))
      assertEquals(run.row.params, RunJobs.Document("{\"fix\": true}"))
      assertEquals(run.row.specification.budgetUsd, Some(Manager.Config.Usd.budget(Manager.Config.Usd(0.5))))
      assertEquals(started.attempts, Manager.Item.Attempts(1))
      assertEquals(ok(engine.managers.live(Manager.Id("review"), Some(first.id))).map(_.id).contains(once.id), false)
      assertEquals(
        ok(engine.managers.events(Manager.Id("review"), None, Manager.Event.Limit(5))).map(_.kind),
        Vector(Manager.Event.Kind.Started)
      )
    }

  test("a settled run is evaluated exactly once, and the freed place starts the next item"):
    withEngine { engine =>
      val _ = active(engine, None, None)
      val first = item(engine, "a")
      val second = item(engine, "b")
      val supervising = supervisor(engine, Scripted(), Map.empty)
      val _ = ok(supervising.tick(engine.lease))
      val run = ok(engine.managers.item(first.id)).run.getOrElse(fail("no run"))
      val _ = ok(engine.runs.transition(engine.lease, run, expected = RunState.Queued, to = RunState.Running))
      val _ = ok(engine.runs.transition(engine.lease, run, expected = RunState.Running, to = RunState.Done))
      val settled = ok(supervising.tick(engine.lease))
      assertEquals((settled.evaluated, settled.started), (Vector(first.id), Vector(second.id)))
      assertEquals(status(engine, first.id), Manager.Item.Status.Done)
      assertEquals(ok(engine.managers.item(first.id)).evaluated, Some(run))
      assertEquals(ok(supervising.tick(engine.lease)).evaluated, Vector.empty)
    }

  test("a failed run is retried after the backoff and stopped at max-failures; an active item with no run requeues"):
    withEngine { engine =>
      val _ = active(engine, None, None)
      val first = item(engine, "a")
      val supervising = supervisor(engine, Scripted(), Map.empty)
      def failOnce(): Unit =
        val _ = ok(supervising.tick(engine.lease))
        val run = ok(engine.managers.item(first.id)).run.getOrElse(fail("no run"))
        val _ = ok(engine.runs.transition(engine.lease, run, expected = RunState.Queued, to = RunState.Running))
        val _ = ok(engine.runs.transition(engine.lease, run, expected = RunState.Running, to = RunState.Failed))
        val _ = ok(supervising.tick(engine.lease))
      failOnce()
      val retried = ok(engine.managers.item(first.id))
      assertEquals((retried.status, retried.failures), (Manager.Item.Status.Pending, Manager.Item.Failures(1)))
      assertEquals(retried.notBefore, Some(Timed.at(TestComposition.clock.instant().plusSeconds(300))))
      val forced = ok(
        engine.managers.transition(
          first.id,
          Manager.Item.Status.Pending,
          Manager.Item.Change.of(retried).modify(_.notBefore).setTo(None),
          Manager.Item.Status.Move.Proceed
        )
      )
      assertEquals(forced.notBefore, None)
      failOnce()
      val stopped = ok(engine.managers.item(first.id))
      assertEquals((stopped.status, stopped.failures), (Manager.Item.Status.Stopped, Manager.Item.Failures(2)))
      val orphan = item(engine, "orphan")
      val _ = ok(
        engine.managers.transition(
          orphan.id,
          Manager.Item.Status.Pending,
          Manager.Item.Change.of(orphan).modify(_.status).setTo(Manager.Item.Status.Active),
          Manager.Item.Status.Move.Proceed
        )
      )
      val _ = ok(supervisor(engine, Scripted(), Map.empty).tick(engine.lease))
      assertEquals(
        ok(engine.managers.item(orphan.id)).outcome,
        Some(Manager.Item.Outcome("its run is gone; queued again"))
      )
    }

  test("holds release by date, settle by the approval's decision, and a legacy focus hold is released once"):
    withEngine { engine =>
      val _ = active(engine, None, None)
      val held = (target: String, hold: Manager.Item.Hold) =>
        val added = item(engine, target)
        ok(
          engine.managers.transition(
            added.id,
            Manager.Item.Status.Pending,
            Manager.Item.Change
              .of(added)
              .modify(_.status)
              .setTo(Manager.Item.Status.Held)
              .modify(_.hold)
              .setTo(Some(hold)),
            Manager.Item.Status.Move.Proceed
          )
        )
      val empty = Manager.Item.Hold(None, None, Manager.Item.Hold.Reason(""), None, None, None)
      val past = held("past", empty.modify(_.until).setTo(Some(Manager.Item.Hold.Until("2026-12-01"))))
      val future = held("future", empty.modify(_.until).setTo(Some(Manager.Item.Hold.Until("2027-01-01T00:00:00Z"))))
      val approved = held("approved", empty.modify(_.untilApproval).setTo(Some(Approval.Id(1L))))
      val rejected = held("rejected", empty.modify(_.untilApproval).setTo(Some(Approval.Id(2L))))
      val open = held("open", empty.modify(_.untilApproval).setTo(Some(Approval.Id(3L))))
      val focus = held("focus", empty.modify(_.focus).setTo(Some(Manager.Item.Hold.Focus("rome"))))
      val decided = Map(
        Approval.Id(1L) -> ManagerKindDefinition.Decided.Approved,
        Approval.Id(2L) -> ManagerKindDefinition.Decided.Rejected
      )
      val kind = Scripted()
      val report = ok(supervisor(engine, kind, decided).tick(engine.lease))
      assertEquals(report.released.toSet, Set(past.id, approved.id, rejected.id, focus.id))
      assertEquals(kind.followed.get(), Vector(Named.target("approved")))
      assertEquals(report.started, Vector(past.id))
      assertEquals(
        Vector(past, future, approved, rejected, open, focus).map(found => status(engine, found.id)),
        Vector(
          Manager.Item.Status.Active,
          Manager.Item.Status.Held,
          Manager.Item.Status.Done,
          Manager.Item.Status.Stopped,
          Manager.Item.Status.Held,
          Manager.Item.Status.Pending
        )
      )
    }

  test("a source hold releases once its source exists and stays held while it does not"):
    withEngine { engine =>
      val _ = active(engine, None, None)
      val held = (target: String, source: Manager.Item.Hold.Source) =>
        val added = item(engine, target)
        ok(
          engine.managers.transition(
            added.id,
            Manager.Item.Status.Pending,
            Manager.Item.Change
              .of(added)
              .modify(_.status)
              .setTo(Manager.Item.Status.Held)
              .modify(_.hold)
              .setTo(
                Some(Manager.Item.Hold(None, Some(source), Manager.Item.Hold.Reason("waits"), None, None, None))
              ),
            Manager.Item.Status.Move.Proceed
          )
        )
      val arrived = held("arrived", Manager.Item.Hold.Source("zq2001_tin"))
      val missing = held("missing", Manager.Item.Hold.Source("zq2002_lead"))
      val report = ok(
        supervisor(engine, Scripted(), Map.empty, present = Set(Manager.Item.Hold.Source("zq2001_tin")))
          .tick(engine.lease)
      )
      assertEquals(report.released, Vector(arrived.id))
      assertEquals(status(engine, missing.id), Manager.Item.Status.Held)
      assertEquals(ok(engine.managers.item(arrived.id)).hold, None)
    }

  test("a cron missed many times fires once and schedules the next firing; a paused manager neither fires nor starts"):
    withEngine { engine =>
      val _ = active(engine, Some(Cron.Text("@daily")), Some(Timed.firing(Instant.parse("2026-11-01T00:00:00Z"))))
      val kind = Scripted()
      val report = ok(supervisor(engine, kind, Map.empty).tick(engine.lease))
      assertEquals(report.fired, Vector(Manager.Id("review")))
      assertEquals(kind.fired.get(), 1)
      assertEquals(
        ok(engine.managers.found(Manager.Id("review"))).nextTick,
        Some(Timed.firing(Instant.parse("2026-12-06T00:00:00Z")))
      )
      assertEquals(ok(supervisor(engine, kind, Map.empty).tick(engine.lease)).fired, Vector.empty)
      val _ = ok(
        engine.managers.moved(
          Manager.Id("review"),
          expected = Manager.State.Active,
          to = Manager.State.Paused,
          Manager.PauseRuns(literal = false)
        )
      )
      val _ =
        ok(engine.managers.scheduled(Manager.Id("review"), Some(Timed.firing(Instant.parse("2026-11-01T00:00:00Z")))))
      val paused = ok(supervisor(engine, kind, Map.empty).tick(engine.lease))
      assertEquals((paused.fired, paused.started), (Vector.empty, Vector.empty))
      assertEquals(kind.fired.get(), 1)
    }

  test("the library-wide review and enrich managers are created paused once, and a stored one is never overwritten"):
    withEngine { engine =>
      val kinds = Vector(
        Scripted(ManagerKindDefinition.Kind("review")),
        Scripted(ManagerKindDefinition.Kind("enrich")),
        Scripted(ManagerKindDefinition.Kind("seed"))
      )
      val created = ok(Supervisor.ensured(engine.managers, kinds))
      assertEquals(
        created.map(manager => (manager.id, manager.state)),
        Vector(
          Manager.Id("review") -> Manager.State.Paused,
          Manager.Id("enrich") -> Manager.State.Paused
        )
      )
      val _ = ok(
        engine.managers.moved(
          Manager.Id("review"),
          expected = Manager.State.Paused,
          to = Manager.State.Active,
          Manager.PauseRuns(literal = true)
        )
      )
      val again = ok(Supervisor.ensured(engine.managers, kinds))
      assertEquals(again.map(_.state), Vector(Manager.State.Active, Manager.State.Paused))
      assertEquals(ok(engine.managers.listed).map(_.id), Vector(Manager.Id("enrich"), Manager.Id("review")))
    }

  test("#127: a stop with a reason raises one goal-linked task; a second stop of the same work raises no duplicate"):
    withEngine { engine =>
      val _ = active(engine, None, None)
      val first = item(engine, "empty-sweep")
      val dropping = Scripted(
        verdict = found =>
          ManagerKindDefinition.Verdict.Stop(
            Manager.Item.Outcome("stopped: nothing found"),
            Some(ManagerKindDefinition.Note("the sweep found no candidate")),
            found.state
          )
      )
      val supervising = supervisor(engine, dropping, Map.empty)
      def settleOnce(): Unit =
        val _ = ok(supervising.tick(engine.lease))
        val run = ok(engine.managers.item(first.id)).run.getOrElse(fail("no run"))
        val _ = ok(engine.runs.transition(engine.lease, run, expected = RunState.Queued, to = RunState.Running))
        val _ = ok(engine.runs.transition(engine.lease, run, expected = RunState.Running, to = RunState.Done))
        val _ = ok(supervising.tick(engine.lease))
      settleOnce()
      assertEquals(status(engine, first.id), Manager.Item.Status.Stopped)
      val reopened = ok(engine.managers.item(first.id))
      val _ = ok(
        engine.managers.transition(
          first.id,
          Manager.Item.Status.Stopped,
          Manager.Item.Change
            .of(reopened)
            .modify(_.status)
            .setTo(Manager.Item.Status.Pending)
            .modify(_.run)
            .setTo(None),
          Manager.Item.Status.Move.Reopen
        )
      )
      settleOnce()
      val tasks = ok(engine.queues.listed(QueueItem.List.Tasks))
      assertEquals(tasks.size, 1)
      assert(tasks.head.text.shown.contains("the sweep found no candidate"), tasks.head.text.shown)
      assertEquals(tasks.head.status, QueueItem.Status.Open)
    }

  test("#127: a lost lease rolls the stop back with its task, and the retry raises the task once"):
    withEngine { engine =>
      val _ = active(engine, None, None)
      val first = item(engine, "dropped")
      val dropping = Scripted(
        verdict = found =>
          ManagerKindDefinition.Verdict.Stop(
            Manager.Item.Outcome("stopped: dropped"),
            Some(ManagerKindDefinition.Note("the proposal was dropped")),
            found.state
          )
      )
      val supervising = supervisor(engine, dropping, Map.empty)
      val _ = ok(supervising.tick(engine.lease))
      val run = ok(engine.managers.item(first.id)).run.getOrElse(fail("no run"))
      val _ = ok(engine.runs.transition(engine.lease, run, expected = RunState.Queued, to = RunState.Running))
      val _ = ok(engine.runs.transition(engine.lease, run, expected = RunState.Running, to = RunState.Done))
      val other = ok(engine.leases.takeOver(Lease.Name.agents, Lease.Owner("someone-else"), Lease.Ttl(300L)))
      val _ = ok(supervising.tick(engine.lease))
      assertEquals(status(engine, first.id), Manager.Item.Status.Active)
      assertEquals(ok(engine.queues.listed(QueueItem.List.Tasks)), Vector.empty)
      val _ = ok(supervisor(engine, dropping, Map.empty).tick(other))
      val _ = ok(supervisor(engine, dropping, Map.empty).tick(other))
      assertEquals(status(engine, first.id), Manager.Item.Status.Stopped)
      assertEquals(ok(engine.queues.listed(QueueItem.List.Tasks)).size, 1)
    }

  test("with the lease lost, a dispatch publishes nothing"):
    withEngine { engine =>
      val _ = active(engine, None, None)
      val first = item(engine, "a")
      val _ = ok(engine.leases.takeOver(Lease.Name.agents, Lease.Owner("someone-else"), Lease.Ttl(300L)))
      val report = ok(supervisor(engine, Scripted(), Map.empty).tick(engine.lease))
      assertEquals(report.started, Vector.empty)
      assert(report.failures.nonEmpty)
      assertEquals(status(engine, first.id), Manager.Item.Status.Pending)
      assertEquals(ok(engine.runs.listed), Vector.empty)
    }

  test("#130 NonBlockingTick: a sweep waiting on its search job never holds the tick; the next item takes the place"):
    withEngine { engine =>
      val _ = active(engine, None, None)
      val search = item(engine, "search")
      val walls = item(engine, "walls")
      val job = CountDownLatch(1)
      val kind = Scripted(prechecked = Set(Named.target("search")))
      val (report, shown, why, listed, elapsed) = Scope.supervised {
        val searching = Scope.fork {
          job.await()
          job.getCount
        }
        val began = System.nanoTime()
        val report = ok(supervisor(engine, kind, Map.empty).tick(engine.lease))
        val reads = engine.strategies.service(
          SchedulerFixture.Snapshots(engine.managers, engine.runs, Vector(kind), Vector.empty, Pass.Drain.Working),
          SchedulerFixture.settings(maxRuns = Pass.Places(1), managerRuns = Pass.Places(5))
        )
        val shown = ok(reads.status)
        val why = ok(reads.why(SchedulerService.Asked.Item(search.id)))
        val listed = ok(engine.managers.items(Manager.Id("review"), Set.empty))
        val elapsed = Duration.ofNanos(System.nanoTime() - began)
        assertEquals(job.getCount, 1L, "the search job is still running")
        job.countDown()
        assertEquals(searching.join(), 0L)
        (report, shown, why, listed, elapsed)
      }
      assertEquals(report.started, Vector(walls.id))
      assertEquals(
        (status(engine, search.id), status(engine, walls.id)),
        (Manager.Item.Status.Pending, Manager.Item.Status.Active)
      )
      assertEquals(shown.decision.snapshot.occupied, Pass.Places(1))
      assertEquals(why.item.id, search.id)
      assertEquals(listed.size, 2)
      assert(elapsed.compareTo(Duration.ofSeconds(5)) < 0, elapsed.toString)
      val after = ok(supervisor(engine, Scripted(), Map.empty).tick(engine.lease))
      assertEquals(after.started, Vector.empty)
    }

object SupervisorContract:
  def starts(runs: RunService, leases: LeaseService, kinds: Vector[ManagerKindDefinition]): RunEngine =
    val memory = SharedMemory()
    RunEngine(
      runs,
      StepJournal.InMemory(memory.cell(Vector.empty), runs, StoredStepFailures(), leases = leases),
      leases,
      new RunEngine.Workflows:
        def pipelines: Set[RunJobs.Pipeline] =
          kinds
            .flatMap(_.items)
            .map(_.work)
            .collect { case ManagerKindDefinition.Work.Pipeline(workflow) => RunJobs.Pipeline.lift.rewrapped(workflow) }
            .toSet
        def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] = Right(())
      ,
      TestComposition.clock,
      memory,
      RunErrors(
        ServerAnswers(),
        ids = RunServiceContract.ids(LeaseServiceContract.moving),
        wording = RunErrors.Wording.none
      ),
      RunSupervisorFixture.watchdog
    )

  def caps: Supervisor.Caps = new Supervisor.Caps:
    def run: Either[Problems, Budgets.PerRun] = Right(
      Budgets.PerRun(Amounts.usd(BigDecimal(1)), Usage.Tokens(100_000L))
    )

  object Amounts extends Newtype[BigDecimal, Pure]:
    def usd(raw: BigDecimal): Budgets.Usd = Budgets.Usd.lift.carried(carry(raw))

  final case class Engine(
      managers: ManagerService,
      runs: RunService,
      leases: LeaseService,
      lease: Lease,
      schedules: ScheduleService,
      queues: QueueService,
      strategies: SchedulerService.Store
  )

  final class Scripted(
      val kind: ManagerKindDefinition.Kind = ManagerKindDefinition.Kind("scripted"),
      verdict: Manager.Item => ManagerKindDefinition.Verdict = item =>
        ManagerKindDefinition.Verdict.Finished(Manager.Item.Outcome("done"), item.state),
      prechecked: Set[Manager.Item.Target] = Set.empty
  ) extends ManagerKindDefinition:
    val fired: AtomicInteger = AtomicInteger(0)
    val followed: AtomicReference[Vector[Manager.Item.Target]] = AtomicReference(Vector.empty)
    def creator: Creator = Creator.unrecorded
    def actsAs: SystemRole = SystemRole.LibraryHousework
    def items: Vector[ManagerKindDefinition.ItemKind] = Vector(
      ManagerKindDefinition.ItemKind(
        ManagerKindDefinition.Item("scripted-item"),
        ManagerKindDefinition.Work.Pipeline(WorkflowDefinition.Id("scripted")),
        SchedulerFixture.job,
        ManagerKindDefinition.ItemKind.Model.NoModel,
        Vector.empty,
        Vector.empty
      )
    )
    def cron: Option[Cron.Text] = None
    def defaults: Manager.Config = Manager.Config.empty
    def settingsKeys: Vector[ManagerKindDefinition.SettingKey] = Vector.empty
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
    def fire(manager: Manager, site: ManagerKindDefinition.Site): Either[Problems, Vector[Manager.Item.Added]] =
      val _ = fired.incrementAndGet()
      Right(Vector.empty)
    def refill(manager: Manager, site: ManagerKindDefinition.Site): Either[Problems, Vector[Manager.Item.Added]] =
      Right(Vector.empty)
    def dispatch(
        manager: Manager,
        item: Manager.Item,
        site: ManagerKindDefinition.Site
    ): Either[Problems, ManagerKindDefinition.Dispatch] =
      if prechecked.contains(item.target) then
        Right(ManagerKindDefinition.Dispatch.PreCheck(ManagerKindDefinition.Note("its candidate search runs as a job")))
      else
        Right(
          ManagerKindDefinition.Dispatch.Start(
            WorkflowDefinition.Id("scripted"),
            item.state,
            RunJobs.Document("{\"fix\":true}"),
            Some(Manager.Config.Usd.budget(Manager.Config.Usd(0.5)))
          )
        )
    def evaluate(
        manager: Manager,
        item: Manager.Item,
        settled: ManagerKindDefinition.Settled,
        site: ManagerKindDefinition.Site
    ): Either[Problems, ManagerKindDefinition.Verdict] =
      Right(verdict(item))
    def afterDone(manager: Manager, item: Manager.Item, site: ManagerKindDefinition.Site): Either[Problems, Unit] =
      val _ = followed.updateAndGet(_ :+ item.target)
      Right(())
    def marks(item: Manager.Item): Vector[ManagerKindDefinition.Mark] =
      Vector(
        ManagerKindDefinition.Mark(
          ManagerKindDefinition.Note("target"),
          ManagerKindDefinition.Note.lift.rewrapped(item.target)
        )
      )

  object Scripted:
    def added(target: Manager.Item.Target): Manager.Item.Added = Manager.Item.Added(
      Manager.Item.Key(Manager.Id("review"), ManagerKindDefinition.Item("scripted-item"), target),
      Manager.Item.Priority(0),
      None,
      Manager.Item.State.empty,
      Manager.Item.Origin.Selection
    )

  object Named extends Newtype[String, Pure]:
    def target(raw: String): Manager.Item.Target = Manager.Item.Target.lift.carried(carry(raw))
    def hint(raw: String): Manager.Hint.Text = Manager.Hint.Text.lift.carried(carry(raw))

  object Timed extends Newtype[Instant, Pure]:
    def at(raw: Instant): Manager.Time = Manager.Time.lift.carried(carry(raw))
    def firing(raw: Instant): Cron.Time = Cron.Time.lift.carried(carry(raw))
