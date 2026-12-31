package com.histmersion
package server

import domain.automation.agents.{AgentRole, Engine}
import domain.automation.managers.{Cron, Manager, ManagerService, Steering}
import domain.automation.subjects.Goal
import domain.automation.workflows.{ManagerKindDefinition, WorkflowDefinition}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.principal.SystemRole
import domain.kernel.problem.{Outcome, Problems}
import kernel.Newtype
import util.database.SharedTransactor
import util.jobs.RunJobs

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Duration
import java.util.concurrent.atomic.AtomicReference

abstract class SteeringContract extends FunSuite:
  import SteeringContract.*

  protected def withWorld[A](use: SteeringContract.World => A): A

  private given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Cli))

  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private def refusedWith[A](found: Either[Problems, A], expected: Steering.Refused): Unit =
    found match
      case Left(problems) => assertEquals(problems.toVector, Vector(expected))
      case Right(value)   => fail(s"expected a refusal, got ${value.toString}")

  private def steering(world: World, recorded: Recorded): Steering =
    Steering(
      world.managers,
      Vector(Library, Goals),
      recorded,
      _ => Right(ManagerKindDefinition.Decided.Open),
      world.transaction,
      TestDefaults.clock
    )

  private def create(desk: Steering, kind: ManagerKindDefinition.Kind, goal: Option[Goal.Slug]): Manager =
    ok(desk.create(Steering.Create(kind, goal, Vector.empty, Manager.State.Active, None, Duration.ofMinutes(30))))

  private def running(world: World, item: Manager.Item): Manager.Item =
    ok(
      world.managers.transition(
        item.id,
        Manager.Item.Status.Pending,
        Manager.Item.Change
          .of(item)
          .modify(_.status)
          .setTo(Manager.Item.Status.Active)
          .modify(_.run)
          .setTo(Some(world.run())),
        Manager.Item.Status.Move.Proceed
      )
    )

  test("a registered kind is created under its id, paused unless asked; a goal kind needs a goal, a library one none"):
    withWorld { world =>
      val desk = steering(world, Recorded())
      val review = ok(
        desk.create(
          Steering.Create(Library.kind, None, Vector.empty, Manager.State.Paused, None, Duration.ofMinutes(30))
        )
      )
      assertEquals((review.id, review.state, review.goal), (Manager.Id("review"), Manager.State.Paused, None))
      val watch = create(desk, Goals.kind, Some(Goal.Slug("rome")))
      assertEquals((watch.id, watch.state), (Manager.Id("watch:rome"), Manager.State.Active))
      refusedWith(
        desk.create(
          Steering
            .Create(ManagerKindDefinition.Kind("nobody"), None, Vector.empty, Manager.State.Paused, None, Duration.ZERO)
        ),
        Steering.Refused.UnknownKind(ManagerKindDefinition.Kind("nobody"))
      )
      refusedWith(
        desk.create(Steering.Create(Goals.kind, None, Vector.empty, Manager.State.Paused, None, Duration.ZERO)),
        Steering.Refused.NeedsGoal(Goals.kind)
      )
      refusedWith(
        desk.create(
          Steering
            .Create(Library.kind, Some(Goal.Slug("rome")), Vector.empty, Manager.State.Paused, None, Duration.ZERO)
        ),
        Steering.Refused.LibraryWide(Library.kind)
      )
      assert(
        desk.create(Steering.Create(Library.kind, None, Vector.empty, Manager.State.Paused, None, Duration.ZERO)).isLeft
      )
      assertEquals(
        ok(world.managers.events(review.id, None, Manager.Event.Limit(5))).map(_.kind),
        Vector(Manager.Event.Kind.Paused)
      )
    }

  test("settings outside the kind's keys and a cron firing too often are refused; an update replaces and clears"):
    withWorld { world =>
      val desk = steering(world, Recorded())
      refusedWith(
        desk.create(
          Steering.Create(
            Library.kind,
            None,
            Vector(Manager.Config.Spec("sweeps=acquisition")),
            Manager.State.Paused,
            None,
            Duration.ZERO
          )
        ),
        Steering.Refused.Settings(
          Library.kind,
          keys = Vector(ManagerKindDefinition.SettingKey("sweeps")),
          known = Library.settingsKeys
        )
      )
      val often = desk.create(
        Steering.Create(
          Library.kind,
          None,
          Vector.empty,
          Manager.State.Paused,
          Some(Cron.Text("*/5 * * * *")),
          Duration.ofMinutes(30)
        )
      )
      assert(often.left.exists(_.toVector.forall(_.outcome == Outcome.Usage)), often.toString)
      val made = ok(
        desk.create(
          Steering.Create(
            Library.kind,
            None,
            Vector(Manager.Config.Spec("maxRuns=2")),
            Manager.State.Paused,
            Some(Cron.Text("@daily")),
            Duration.ofMinutes(30)
          )
        )
      )
      assertEquals(made.config.maxRuns, Some(Manager.Config.Count(2)))
      assert(made.nextTick.nonEmpty)
      assertEquals(desk.effective(made).maxOpen, Library.defaults.maxOpen)
      val updated = ok(
        desk.update(
          made.id,
          Steering.Update(Some(Vector(Manager.Config.Spec("maxOpen=4"))), Some(Cron.Text(" ")), Duration.ofMinutes(30))
        )
      )
      assertEquals((updated.config.maxRuns, updated.config.maxOpen), (None, Some(Manager.Config.Count(4))))
      assertEquals((updated.cron, updated.nextTick), (None, None))
    }

  test("add and enqueue route to their manager, reopen a settled item and keep the greater priority"):
    withWorld { world =>
      val desk = steering(world, Recorded())
      val review = create(desk, Library.kind, None)
      val watch = create(desk, Goals.kind, Some(Goal.Slug("rome")))
      val added = ok(
        desk.add(
          review.id,
          Steering.Add(Library.reviewed, Vector(Manager.Item.Target("walls")), Some(Manager.Item.Priority(3)))
        )
      )
      assertEquals(
        added.items.map(item => (item.target, item.priority)),
        Vector(Manager.Item.Target("walls") -> Manager.Item.Priority(3))
      )
      val raised = ok(
        desk.enqueue(
          Steering.Enqueue(Library.reviewed, Vector(Manager.Item.Target("walls")), None, Some(Manager.Item.Priority(1)))
        )
      )
      assertEquals((raised.manager, raised.items.map(_.priority)), (review.id, Vector(Manager.Item.Priority(3))))
      assertEquals(raised.items.map(_.id), added.items.map(_.id))
      val swept = ok(desk.enqueue(Steering.Enqueue(Goals.swept, Vector(Manager.Item.Target("rome")), None, None)))
      assertEquals(swept.manager, watch.id)
      val item = added.items.head
      val _ = ok(desk.patch(review.id, item.id, Steering.Patch.Skip(None)))
      val again = ok(desk.add(review.id, Steering.Add(Library.reviewed, Vector(Manager.Item.Target("walls")), None)))
      assertEquals(again.items.map(found => (found.id, found.status)), Vector(item.id -> Manager.Item.Status.Pending))
      assertEquals(
        desk.marks(item),
        Vector(ManagerKindDefinition.Mark(ManagerKindDefinition.Note("target"), ManagerKindDefinition.Note("walls")))
      )
      refusedWith(
        desk.add(review.id, Steering.Add(Goals.swept, Vector(Manager.Item.Target("x")), None)),
        Steering.Refused.Foreign(Goals.swept, Library.kind)
      )
      refusedWith(
        desk.enqueue(Steering.Enqueue(ManagerKindDefinition.Item("nothing"), Vector.empty, None, None)),
        Steering.Refused.UnknownItem(ManagerKindDefinition.Item("nothing"))
      )
    }

  test("patch holds, releases, skips with its run cancelled, reopens with counters reset and sets a priority"):
    withWorld { world =>
      val recorded = Recorded()
      val desk = steering(world, recorded)
      val review = create(desk, Library.kind, None)
      val watch = create(desk, Goals.kind, Some(Goal.Slug("rome")))
      val item =
        ok(desk.add(review.id, Steering.Add(Library.reviewed, Vector(Manager.Item.Target("walls")), None))).items.head
      val held = ok(
        desk.patch(review.id, item.id, Steering.Patch.Hold(Some(Manager.Item.Hold.Until("2027-01-01")), None, None))
      )
      assertEquals(
        (held.status, held.hold.flatMap(_.until)),
        (Manager.Item.Status.Held, Some(Manager.Item.Hold.Until("2027-01-01")))
      )
      val released = ok(desk.patch(review.id, item.id, Steering.Patch.Release))
      assertEquals((released.status, released.hold), (Manager.Item.Status.Pending, None))
      val prioritised = ok(desk.patch(review.id, item.id, Steering.Patch.Prioritise(Manager.Item.Priority(-2))))
      assertEquals(prioritised.priority, Manager.Item.Priority(-2))
      val active = running(world, prioritised)
      val skipped = ok(desk.patch(review.id, item.id, Steering.Patch.Skip(Some(Manager.Item.Hold.Reason("not now")))))
      assertEquals(skipped.status, Manager.Item.Status.Stopped)
      assertEquals(recorded.calls, active.run.toVector.map(_ -> Engine.Action.Cancel))
      val reopened = ok(desk.patch(review.id, item.id, Steering.Patch.Reopen))
      assertEquals(
        (reopened.status, reopened.attempts, reopened.failures, reopened.run),
        (Manager.Item.Status.Pending, Manager.Item.Attempts.none, Manager.Item.Failures.none, None)
      )
      assertEquals(
        ok(world.managers.events(review.id, None, Manager.Event.Limit(20))).count(_.item.contains(item.id)) >= 5,
        true
      )
      refusedWith(desk.patch(watch.id, item.id, Steering.Patch.Release), Steering.Refused.Elsewhere(item.id, watch.id))
      refusedWith(
        desk.patch(review.id, item.id, Steering.Patch.Hold(Some(Manager.Item.Hold.Until("soon")), None, None)),
        Steering.Refused.Until(Manager.Item.Hold.Until("soon"))
      )
    }

  test("stop cancels the open items and their runs; pause with runs pauses them and resume resumes them"):
    withWorld { world =>
      val recorded = Recorded()
      val desk = steering(world, recorded)
      val review = create(desk, Library.kind, None)
      val items = ok(
        desk.add(review.id, Steering.Add(Library.reviewed, Raw.targets("a", "b", "c"), None))
      ).items
      val active = running(world, items.head)
      val paused = ok(desk.act(review.id, Steering.Action.Pause, Manager.PauseRuns(literal = true)))
      assertEquals((paused.state, paused.pauseRuns), (Manager.State.Paused, Manager.PauseRuns(literal = true)))
      val resumed = ok(desk.act(review.id, Steering.Action.Resume, Manager.PauseRuns(literal = false)))
      assertEquals((resumed.state, resumed.pauseRuns), (Manager.State.Active, Manager.PauseRuns(literal = false)))
      val stopped = ok(desk.act(review.id, Steering.Action.Stop, Manager.PauseRuns(literal = false)))
      assertEquals(stopped.state, Manager.State.Stopped)
      val run = active.run.toVector
      assertEquals(
        recorded.calls,
        run.map(_ -> Engine.Action.Pause) ++ run.map(_ -> Engine.Action.Resume) ++ run.map(_ -> Engine.Action.Cancel)
      )
      assertEquals(
        ok(world.managers.items(review.id, Set.empty)).map(_.status).distinct,
        Vector(Manager.Item.Status.Cancelled)
      )
    }

  test("#11: runless items count under their own kind, never another; totals by status and by kind agree"):
    withWorld { world =>
      val desk = steering(world, Recorded())
      val review = create(desk, Library.kind, None)
      val reviews = ok(
        desk.add(review.id, Steering.Add(Library.reviewed, Raw.targets("a", "b"), None))
      ).items
      val ingests = ok(
        desk.add(review.id, Steering.Add(Library.ingested, Raw.targets("c", "d", "e"), None))
      ).items
      val _ = running(world, reviews.head)
      val _ = ok(desk.patch(review.id, ingests.head.id, Steering.Patch.Skip(None)))
      val summary = ok(desk.summary(ok(world.managers.found(review.id))))
      val byKind = summary.byKind.map(kind => (kind.kind, kind.work, kind.total))
      assertEquals(
        byKind,
        Vector(
          (Library.reviewed, Steering.Work.Run, Steering.Count(2)),
          (Library.ingested, Steering.Work.Runless, Steering.Count(3))
        )
      )
      def total(tallies: Vector[Steering.Tally]): Int = tallies.map(tally => Total.of(tally.count)).sum
      assertEquals(total(summary.byStatus), Total.of(summary.total))
      assertEquals(summary.byKind.map(kind => total(kind.tallies)).sum, Total.of(summary.total))
      assertEquals(summary.byKind.map(kind => Total.of(kind.total)).sum, 5)
      assertEquals(Total.of(summary.inFlight), 1)
      val runless = summary.byKind.find(_.kind == Library.ingested).getOrElse(fail("no runless tally"))
      assertEquals(
        runless.tallies.filter(tally => Total.of(tally.count) > 0).map(tally => tally.status -> Total.of(tally.count)),
        Vector(Manager.Item.Status.Pending -> 2, Manager.Item.Status.Stopped -> 1)
      )
    }

object SteeringContract:
  final case class World(managers: ManagerService, transaction: SharedTransactor, run: () => Id[RunJobs.Row])

  final class Recorded extends Steering.Runs:
    private val seen: AtomicReference[Vector[(Id[RunJobs.Row], Engine.Action)]] = AtomicReference(Vector.empty)
    def calls: Vector[(Id[RunJobs.Row], Engine.Action)] = seen.get()
    def controlled(run: Id[RunJobs.Row], action: Engine.Action)(using Creator): Either[Problems, Unit] =
      val _ = seen.updateAndGet(_ :+ (run -> action))
      Right(())

  object Total extends Newtype[Int, Pure]:
    def of(count: Steering.Count): Int = unwrap(lift.carried(count))

  object Raw extends Newtype[String, Pure]:
    def target(raw: String): Manager.Item.Target = Manager.Item.Target.lift.carried(carry(raw))
    def targets(raws: String*): Vector[Manager.Item.Target] = raws.toVector.map(target)
    private[SteeringContract] def item(raw: String): ManagerKindDefinition.Item =
      ManagerKindDefinition.Item.lift.carried(carry(raw))
    private[SteeringContract] def wire(raw: String): ManagerKindDefinition.JobType.Wire =
      ManagerKindDefinition.JobType.Wire.lift.carried(carry(raw))
    private[SteeringContract] def label(raw: String): ManagerKindDefinition.JobType.Label =
      ManagerKindDefinition.JobType.Label.lift.carried(carry(raw))

  private def itemKind(name: String, work: ManagerKindDefinition.Work): ManagerKindDefinition.ItemKind =
    ManagerKindDefinition.ItemKind(
      name = Raw.item(name),
      work = work,
      job = ManagerKindDefinition.JobType(
        Raw.wire(name),
        Raw.label(name),
        ManagerKindDefinition.JobType.Priority(0),
        ManagerKindDefinition.JobType.Weight(1)
      ),
      model = ManagerKindDefinition.ItemKind.Model.NoModel,
      roles = Vector.empty[AgentRole],
      state = Vector.empty
    )

  abstract class Kind(val kind: ManagerKindDefinition.Kind) extends ManagerKindDefinition:
    def creator: Creator = Creator.unrecorded
    def actsAs: SystemRole = SystemRole.ResearchKinds
    def cron: Option[Cron.Text] = None
    def defaults: Manager.Config = Manager.Config.empty
    def settingsKeys: Vector[ManagerKindDefinition.SettingKey] =
      Vector(ManagerKindDefinition.SettingKey("maxRuns"), ManagerKindDefinition.SettingKey("maxOpen"))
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
      Right(Vector.empty)
    def refill(manager: Manager, site: ManagerKindDefinition.Site): Either[Problems, Vector[Manager.Item.Added]] =
      Right(Vector.empty)
    def dispatch(
        manager: Manager,
        item: Manager.Item,
        site: ManagerKindDefinition.Site
    ): Either[Problems, ManagerKindDefinition.Dispatch] =
      Right(
        ManagerKindDefinition.Dispatch
          .Start(WorkflowDefinition.Id("scripted"), item.state, RunJobs.Document("{}"), None)
      )
    def evaluate(
        manager: Manager,
        item: Manager.Item,
        settled: ManagerKindDefinition.Settled,
        site: ManagerKindDefinition.Site
    ): Either[Problems, ManagerKindDefinition.Verdict] =
      Right(ManagerKindDefinition.Verdict.Finished(Manager.Item.Outcome("done"), item.state))
    def afterDone(manager: Manager, item: Manager.Item, site: ManagerKindDefinition.Site): Either[Problems, Unit] =
      Right(())
    def marks(item: Manager.Item): Vector[ManagerKindDefinition.Mark] =
      Vector(
        ManagerKindDefinition.Mark(
          ManagerKindDefinition.Note("target"),
          ManagerKindDefinition.Note.lift.rewrapped(item.target)
        )
      )

  object Library extends Kind(ManagerKindDefinition.Kind("review")):
    val reviewed: ManagerKindDefinition.Item = ManagerKindDefinition.Item("article-review")
    val ingested: ManagerKindDefinition.Item = ManagerKindDefinition.Item("oa-ingest")
    override def defaults: Manager.Config = Manager.Config.empty.modify(_.maxOpen).setTo(Some(Manager.Config.Count(9)))
    def items: Vector[ManagerKindDefinition.ItemKind] = Vector(
      itemKind("article-review", ManagerKindDefinition.Work.Pipeline(WorkflowDefinition.Id("scripted"))),
      itemKind("oa-ingest", ManagerKindDefinition.Work.Runless)
    )

  object Goals extends Kind(ManagerKindDefinition.Kind("watch")):
    val swept: ManagerKindDefinition.Item = ManagerKindDefinition.Item("acquisition-sweep")
    def items: Vector[ManagerKindDefinition.ItemKind] =
      Vector(itemKind("acquisition-sweep", ManagerKindDefinition.Work.Pipeline(WorkflowDefinition.Id("scripted"))))
