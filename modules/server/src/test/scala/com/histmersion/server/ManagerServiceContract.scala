package com.histmersion
package server

import domain.automation.focus.FocusService
import domain.automation.managers.{Cron, Manager, ManagerService, SettledItems}
import domain.automation.scheduler.{Pass, Ranking, Snapshot}
import domain.automation.subjects.{Approval, Goal}
import domain.automation.workflows.{ManagerKindDefinition, ObjectiveProgress}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.problem.{Outcome, Problems}
import kernel.Newtype
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.{Assertions, FunSuite}

import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.Random
import java.util.concurrent.atomic.AtomicLong

abstract class ManagerServiceContract extends FunSuite:
  import ManagerServiceContract.*

  protected def withService[A](use: (ManagerService, () => Id[RunJobs.Row]) => A): A

  protected def withGoals[A](goals: Vector[Goal.Slug], clock: Clock)(
      use: (ManagerService, () => Id[RunJobs.Row]) => A
  ): A

  private given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Cli))

  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private def refused(problem: ManagerService.Refused): Either[Problems, Nothing] = Left(NonEmptyVector.one(problem))

  private def review: ManagerService.Created =
    created(Manager.Id("review"), ManagerKindDefinition.Kind("review"), Manager.State.Paused)

  private def added(target: String, priority: Int, notBefore: Option[Manager.Time]): Manager.Item.Added =
    Manager.Item.Added(
      Manager.Item.Key(Manager.Id("review"), ManagerKindDefinition.Item("article-review"), Named.target(target)),
      Counted.priority(priority),
      notBefore,
      Manager.Item.State.empty,
      Manager.Item.Origin.Selection
    )

  test("a manager is created once, read as stored, listed by id, and an ensure never overwrites it"):
    withService { (managers, _) =>
      val stored = ok(managers.create(review))
      assertEquals(stored.state, Manager.State.Paused)
      assertEquals(managers.create(review), refused(ManagerService.Refused.Exists(Manager.Id("review"))))
      val _ =
        ok(
          managers.moved(
            Manager.Id("review"),
            expected = Manager.State.Paused,
            to = Manager.State.Active,
            Manager.PauseRuns(literal = true)
          )
        )
      val kept = ok(managers.ensure(review))
      assertEquals((kept.state, kept.pauseRuns), (Manager.State.Active, Manager.PauseRuns(literal = true)))
      val _ = ok(
        managers.create(created(Manager.Id("enrich"), ManagerKindDefinition.Kind("enrich"), Manager.State.Paused))
      )
      assertEquals(ok(managers.listed).map(_.id), Vector(Manager.Id("enrich"), Manager.Id("review")))
      assertEquals(ok(managers.found(Manager.Id("review"))).creator, summon[Creator])
    }

  test("a manager for a goal that does not exist is refused as the stored foreign key refuses it, and nothing is kept"):
    val walls = Goal.Slug("zq-walls")
    val absent = Goal.Slug("zq-absent")
    val unwatched = Manager.Id("watch:zq-absent")
    val watcher = Manager.Id("watch:zq-walls")
    def watching(id: Manager.Id, goal: Goal.Slug): ManagerService.Created =
      created(id, ManagerKindDefinition.Kind("watch"), Manager.State.Paused)
        .modify(_.goal)
        .setTo(Some(goal))
    withGoals(Vector(walls), TestComposition.clock) { (managers, _) =>
      assertEquals(managers.create(watching(unwatched, absent)), refused(ManagerService.Refused.MissingGoal(absent)))
      assertEquals(managers.ensure(watching(unwatched, absent)), refused(ManagerService.Refused.MissingGoal(absent)))
      assertEquals(ok(managers.listed), Vector.empty)
      assertEquals(ok(managers.create(watching(watcher, walls))).goal, Some(walls))
      assertEquals(managers.create(watching(watcher, absent)), refused(ManagerService.Refused.MissingGoal(absent)))
      assertEquals(ok(managers.ensure(watching(watcher, absent))).goal, Some(walls))
      assertEquals(ok(managers.listed).map(manager => (manager.id, manager.goal)), Vector((watcher, Some(walls))))
      assertEquals(ManagerService.Refused.MissingGoal(absent).outcome, Outcome.NotFound)
    }

  test("the scheduler's narrowed read (unsettled items, the settled summary) gives the snapshot every item gives"):
    val walls = Goal.Slug("zq-walls")
    val roads = Goal.Slug("zq-roads")
    val kind = SupervisorContract.Scripted()
    val runful = kind.items.map(_.name).toSet
    val owners = Vector(
      created(Manager.Id("walls-a"), kind.kind, Manager.State.Active).modify(_.goal).setTo(Some(walls)),
      created(Manager.Id("walls-b"), kind.kind, Manager.State.Paused).modify(_.goal).setTo(Some(walls)),
      created(Manager.Id("roads"), kind.kind, Manager.State.Active).modify(_.goal).setTo(Some(roads)),
      created(Manager.Id("library"), kind.kind, Manager.State.Active)
    )
    val sizes = Vector(
      (Ranking.Slots(0), SettledItems.Window(0)),
      (Ranking.Slots(1), SettledItems.Window(1)),
      (Ranking.Slots(4), SettledItems.Window(4)),
      (Ranking.Slots(100), SettledItems.Window(100))
    )
    Vector(11L, 29L, 47L).foreach { seed =>
      withGoals(Vector(walls, roads), Stepping(Instant.parse("2026-12-27T10:00:00Z"), Duration.ofNanos(700_000L))) {
        (managers, started) =>
          owners.foreach(owner => ok(managers.create(owner)))
          Generated.items(managers, started, owners.map(_.id), kind.items.map(_.name) :+ Generated.other, Random(seed))
          val listed = ok(managers.listed)
          val every = listed.flatMap(manager => ok(managers.items(manager.id, Set.empty)))
          val unsettled = ok(managers.unsettled)
          assertEquals(unsettled, every.filterNot(item => Generated.settled.contains(item.status)))
          val some = Set(Manager.Id("walls-b"), Manager.Id("roads"), Manager.Id("absent"))
          assertEquals(
            ok(managers.itemsOf(some, Set.empty)),
            every.filter(item => some.contains(item.manager))
          )
          assertEquals(
            ok(managers.itemsOf(some, Set(Manager.Item.Status.Pending))),
            every.filter(item => some.contains(item.manager) && item.status == Manager.Item.Status.Pending)
          )
          assertEquals(ok(managers.itemsOf(Set.empty, Set.empty)), Vector.empty)
          sizes.foreach { (slots, window) =>
            val summary = ok(managers.settled(runful, window))
            assertEquals(summary, SettledItems.summarized(listed, every, runful, window))
            val limits = Snapshot.Limits(Pass.Places(2), ObjectiveProgress.Count(1), slots)
            def read(items: Vector[Manager.Item], settled: SettledItems): Snapshot.Read = Snapshot.Read(
              managers = listed,
              items = items,
              runs = Vector.empty,
              kinds = Vector(kind),
              focus = FocusService.State.empty,
              goals = Vector(Snapshot.GoalRecord(walls, Generated.at), Snapshot.GoalRecord(roads, Generated.at)),
              facts = Map.empty,
              drain = Pass.Drain.Working,
              settled = settled
            )
            assertEquals(
              Snapshot.of(read(unsettled, summary), limits, Generated.at),
              Snapshot.of(read(every, SettledItems.none), limits, Generated.at)
            )
          }
      }
    }

  test("a state change is a compare-and-set, and a lost one is a conflict"):
    withService { (managers, _) =>
      val _ = ok(managers.create(review))
      assertEquals(
        managers.moved(
          Manager.Id("review"),
          expected = Manager.State.Active,
          to = Manager.State.Stopped,
          Manager.PauseRuns(literal = false)
        ),
        refused(
          ManagerService.Refused
            .Moved(Manager.Id("review"), expected = Manager.State.Active, found = Manager.State.Paused)
        )
      )
      assertEquals(
        managers.found(Manager.Id("nobody")),
        refused(ManagerService.Refused.Missing(Manager.Id("nobody")))
      )
    }

  test("config, cron, next firing and status line are written and read back"):
    withService { (managers, _) =>
      val _ = ok(managers.create(review))
      val config = Manager.Config.empty
        .modify(_.maxRuns)
        .setTo(Some(Manager.Config.Count(3)))
        .modify(_.includeTags)
        .setTo(Some(Vector(Manager.Config.Tag("é😀"))))
      val firing = Some(Timed.firing("2026-12-06T00:00:00Z"))
      val written = ok(managers.configured(Manager.Id("review"), config, Some(Cron.Text("@daily")), firing))
      assertEquals((written.config, written.cron, written.nextTick), (config, Some(Cron.Text("@daily")), firing))
      val _ = ok(managers.scheduled(Manager.Id("review"), None))
      val noted = ok(managers.noted(Manager.Id("review"), Manager.StatusLine("3 open")))
      assertEquals(ok(managers.found(Manager.Id("review"))), noted)
      assertEquals((noted.nextTick, noted.status), (None, Some(Manager.StatusLine("3 open"))))
    }

  test("an item is added once per key, keeps the greater priority, and a settled one reopens with counters reset"):
    withService { (managers, started) =>
      val _ = ok(managers.create(review))
      val first = ok(managers.add(added("a", priority = 2, None)))
      val again = ok(managers.add(added("a", priority = 1, None)))
      assertEquals((again.id, again.priority), (first.id, Counted.priority(2)))
      val raised = ok(managers.add(added("a", priority = 5, None)))
      assertEquals((raised.id, raised.priority), (first.id, Counted.priority(5)))
      val run = started()
      val active = ok(
        managers.transition(
          first.id,
          Manager.Item.Status.Pending,
          Manager.Item.Change
            .of(raised)
            .modify(_.status)
            .setTo(Manager.Item.Status.Active)
            .modify(_.run)
            .setTo(Some(run))
            .modify(_.attempts)
            .setTo(Counted.attempts(1)),
          Manager.Item.Status.Move.Proceed
        )
      )
      val failed = ok(
        managers.transition(
          first.id,
          Manager.Item.Status.Active,
          Manager.Item.Change
            .of(active)
            .modify(_.status)
            .setTo(Manager.Item.Status.Stopped)
            .modify(_.failures)
            .setTo(Counted.failures(3))
            .modify(_.outcome)
            .setTo(Some(Manager.Item.Outcome("stopped: 3 failed runs"))),
          Manager.Item.Status.Move.Proceed
        )
      )
      assertEquals(failed.status, Manager.Item.Status.Stopped)
      val reopened = ok(managers.add(added("a", priority = 0, None)))
      assertEquals(
        (reopened.id, reopened.status, reopened.attempts, reopened.failures, reopened.outcome, reopened.run),
        (first.id, Manager.Item.Status.Pending, Counted.attempts(0), Counted.failures(0), None, None)
      )
    }

  test("a transition from a status the item has left is a conflict, and a settled item leaves only by a reopen"):
    withService { (managers, _) =>
      val _ = ok(managers.create(review))
      val item = ok(managers.add(added("a", priority = 0, None)))
      val skip = Manager.Item.Change.of(item).modify(_.status).setTo(Manager.Item.Status.Cancelled)
      assertEquals(
        managers.transition(item.id, Manager.Item.Status.Active, skip, Manager.Item.Status.Move.Proceed),
        refused(
          ManagerService.Refused
            .Raced(item.id, expected = Manager.Item.Status.Active, found = Manager.Item.Status.Pending)
        )
      )
      val cancelled =
        ok(managers.transition(item.id, Manager.Item.Status.Pending, skip, Manager.Item.Status.Move.Proceed))
      val back = Manager.Item.Change.of(cancelled).modify(_.status).setTo(Manager.Item.Status.Pending)
      assertEquals(
        managers.transition(item.id, Manager.Item.Status.Cancelled, back, Manager.Item.Status.Move.Proceed),
        refused(
          ManagerService.Refused.Raced(
            item.id,
            expected = Manager.Item.Status.Cancelled,
            found = Manager.Item.Status.Cancelled
          )
        )
      )
      assertEquals(
        ok(managers.transition(item.id, Manager.Item.Status.Cancelled, back, Manager.Item.Status.Move.Reopen)).status,
        Manager.Item.Status.Pending
      )
    }

  test("items list in one total order: priority first, then not-before with none first, then id"):
    withService { (managers, _) =>
      val _ = ok(managers.create(review))
      val later = Some(Timed.at("2026-12-07T00:00:00Z"))
      val sooner = Some(Timed.at("2026-12-06T00:00:00Z"))
      val ids = Vector(
        ok(managers.add(added("d", priority = 1, later))).id,
        ok(managers.add(added("b", priority = 1, None))).id,
        ok(managers.add(added("c", priority = 1, sooner))).id,
        ok(managers.add(added("a", priority = 9, later))).id,
        ok(managers.add(added("e", priority = 1, None))).id
      )
      assertEquals(
        ok(managers.items(Manager.Id("review"), Set.empty)).map(_.id),
        Vector(ids(3), ids(1), ids(4), ids(2), ids(0))
      )
      assertEquals(
        ok(managers.items(Manager.Id("review"), Set(Manager.Item.Status.Held))),
        Vector.empty
      )
    }

  test("events page backwards by id, and pruning removes only the older ones"):
    withService { (managers, _) =>
      val _ = ok(managers.create(review))
      val written = (1 to 5).toVector.map(n =>
        ok(
          managers.appended(
            Manager.Event.Written(Manager.Id("review"), None, None, Manager.Event.Kind.Settled, Named.event(s"n$n"))
          )
        )
      )
      val page = ok(managers.events(Manager.Id("review"), None, Manager.Event.Limit(2)))
      assertEquals(page.map(_.id), written.reverse.take(2).map(_.id))
      val next = ok(managers.events(Manager.Id("review"), page.lastOption.map(_.id), Manager.Event.Limit(10)))
      assertEquals(next.map(_.id), written.reverse.drop(2).map(_.id))
      assertEquals(ok(managers.pruned(Timed.at("2000-01-01T00:00:00Z"))), Vector.empty)
      assertEquals(ok(managers.pruned(Timed.at("2100-01-01T00:00:00Z"))), written.map(_.id))
      assertEquals(ok(managers.events(Manager.Id("review"), None, Manager.Event.Limit(10))), Vector.empty)
    }

  test("a once-hint reaches one run, a standing hint every run, a retired one none, an item's only its item"):
    withService { (managers, started) =>
      val _ = ok(managers.create(review))
      val item = ok(managers.add(added("a", priority = 0, None)))
      val once = ok(managers.hinted(hint(None, Manager.Hint.Standing.Once, "once")))
      val standing = ok(managers.hinted(hint(None, Manager.Hint.Standing.Standing, "always")))
      val scoped = ok(managers.hinted(hint(Some(item.id), Manager.Hint.Standing.Standing, "this one")))
      assertEquals(ok(managers.live(Manager.Id("review"), None)).map(_.id), Vector(once.id, standing.id))
      assertEquals(
        ok(managers.live(Manager.Id("review"), Some(item.id))).map(_.id),
        Vector(once.id, standing.id, scoped.id)
      )
      val run = started()
      assertEquals(ok(managers.consumed(Vector(once.id, standing.id, once.id), run)), Vector(once.id, standing.id))
      assertEquals(ok(managers.consumed(Vector(once.id), run)), Vector.empty)
      assertEquals(ok(managers.live(Manager.Id("review"), None)).map(_.id), Vector(standing.id))
      val retired = ok(managers.retired(standing.id))
      assert(retired.retired.isDefined)
      assertEquals(ok(managers.retired(standing.id)).retired, retired.retired)
      assertEquals(ok(managers.live(Manager.Id("review"), Some(item.id))).map(_.id), Vector(scoped.id))
    }

  test("a manager's pace counts its open items and the done ones settled after the window began, per manager"):
    withService { (managers, _) =>
      val _ = ok(managers.create(review))
      val done = ok(managers.add(added("a", priority = 0, None)))
      val _ = ok(managers.add(added("b", priority = 0, None)))
      val active = ok(
        managers.transition(
          done.id,
          Manager.Item.Status.Pending,
          Manager.Item.Change.of(done).modify(_.status).setTo(Manager.Item.Status.Active),
          Manager.Item.Status.Move.Proceed
        )
      )
      val settled = ok(
        managers.transition(
          active.id,
          Manager.Item.Status.Active,
          Manager.Item.Change.of(active).modify(_.status).setTo(Manager.Item.Status.Done),
          Manager.Item.Status.Move.Proceed
        )
      )
      val before = ok(managers.pace(Timed.at("2000-01-01T00:00:00Z")))
      assertEquals(
        before.map(found => (found.manager, found.open, found.done, found.last)),
        Vector((Manager.Id("review"), Manager.Pace.Count(1), Manager.Pace.Count(1), Some(settled.updated)))
      )
      val after = ok(managers.pace(settled.updated))
      assertEquals(after.map(found => (found.open, found.done)), Vector((Manager.Pace.Count(1), Manager.Pace.Count(0))))
    }

  test("deleting a manager removes its items, hints and events"):
    withService { (managers, _) =>
      val _ = ok(managers.create(review))
      val item = ok(managers.add(added("a", priority = 0, None)))
      val _ = ok(managers.hinted(hint(None, Manager.Hint.Standing.Standing, "x")))
      assertEquals(ok(managers.deleted(Manager.Id("review"))), Manager.Id("review"))
      assertEquals(managers.item(item.id), refused(ManagerService.Refused.MissingItem(item.id)))
      assertEquals(
        managers.deleted(Manager.Id("review")),
        refused(ManagerService.Refused.Missing(Manager.Id("review")))
      )
      val _ = ok(managers.create(review))
      assertEquals(ok(managers.live(Manager.Id("review"), None)), Vector.empty)
      assertEquals(ok(managers.items(Manager.Id("review"), Set.empty)), Vector.empty)
    }

object ManagerServiceContract:
  final class Stepping(start: Instant, step: Duration) extends Clock:
    private val ticks = AtomicLong(0L)
    def getZone: ZoneId = ZoneOffset.UTC
    override def withZone(zone: ZoneId): Clock = this
    def instant(): Instant = start.plus(step.multipliedBy(ticks.getAndIncrement()))

  object Generated:
    def at: Manager.Time = Manager.Time.at(TestComposition.clock)
    def other: ManagerKindDefinition.Item = ManagerKindDefinition.Item("other-item")
    def settled: Set[Manager.Item.Status] =
      Set(
        Manager.Item.Status.Done,
        Manager.Item.Status.Stopped,
        Manager.Item.Status.Failed,
        Manager.Item.Status.Cancelled
      )

    private def waiting: Manager.Item.Hold = Manager.Item.Hold(
      until = None,
      untilSource = None,
      reason = Manager.Item.Hold.Reason("waiting"),
      hint = None,
      untilApproval = Some(Approval.Id(7L)),
      focus = None
    )

    private def ok[A](found: Either[Problems, A]): A =
      found.fold(problems => Assertions.fail(problems.toString), identity)

    private def moved(managers: ManagerService, item: Manager.Item, change: Manager.Item.Change): Manager.Item =
      ok(managers.transition(item.id, item.status, change, Manager.Item.Status.Move.Proceed))

    private def to(managers: ManagerService, item: Manager.Item, status: Manager.Item.Status): Manager.Item =
      moved(managers, item, Manager.Item.Change.of(item).modify(_.status).setTo(status))

    private def held(managers: ManagerService, item: Manager.Item): Manager.Item =
      moved(
        managers,
        item,
        Manager.Item.Change
          .of(item)
          .modify(_.status)
          .setTo(Manager.Item.Status.Held)
          .modify(_.hold)
          .setTo(Some(waiting))
      )

    private def active(managers: ManagerService, item: Manager.Item, run: Id[RunJobs.Row]): Manager.Item =
      moved(
        managers,
        item,
        Manager.Item.Change.of(item).modify(_.status).setTo(Manager.Item.Status.Active).modify(_.run).setTo(Some(run))
      )

    def items(
        managers: ManagerService,
        started: () => Id[RunJobs.Row],
        owners: Vector[Manager.Id],
        kinds: Vector[ManagerKindDefinition.Item],
        random: Random
    ): Unit =
      (0 until 40).foreach { index =>
        val added = ok(
          managers.add(
            Manager.Item.Added(
              Manager.Item
                .Key(owners(random.nextInt(owners.size)), kinds(random.nextInt(kinds.size)), Named.target(s"t$index")),
              Counted.priority(random.nextInt(3)),
              None,
              Manager.Item.State.empty,
              Manager.Item.Origin.Selection
            )
          )
        )
        val _ = random.nextInt(8) match
          case 0 => added
          case 1 => held(managers, added)
          case 2 => active(managers, added, started())
          case 3 => to(managers, active(managers, added, started()), Manager.Item.Status.Done)
          case 4 => to(managers, active(managers, added, started()), Manager.Item.Status.Failed)
          case 5 => to(managers, held(managers, added), Manager.Item.Status.Stopped)
          case 6 => to(managers, added, Manager.Item.Status.Cancelled)
          case _ => to(managers, active(managers, added, started()), Manager.Item.Status.Cancelled)
      }

  def created(id: Manager.Id, kind: ManagerKindDefinition.Kind, state: Manager.State): ManagerService.Created =
    ManagerService.Created(
      id,
      kind,
      Option.empty[Goal.Slug],
      state,
      Manager.PauseRuns(literal = false),
      Manager.Config.empty,
      None,
      None
    )

  def hint(item: Option[Manager.Item.Id], standing: Manager.Hint.Standing, text: String): Manager.Hint.Written =
    Manager.Hint.Written(Manager.Id("review"), item, Named.hint(text), None, Manager.Hint.Author("owner"), standing)

  object Named extends Newtype[String, Pure]:
    def target(raw: String): Manager.Item.Target = Manager.Item.Target.lift.carried(carry(raw))
    def event(raw: String): Manager.Event.Text = Manager.Event.Text.lift.carried(carry(raw))
    def hint(raw: String): Manager.Hint.Text = Manager.Hint.Text.lift.carried(carry(raw))

  object Counted extends Newtype[Int, Pure]:
    def priority(raw: Int): Manager.Item.Priority = Manager.Item.Priority.lift.carried(carry(raw))
    def attempts(raw: Int): Manager.Item.Attempts = Manager.Item.Attempts.lift.carried(carry(raw))
    def failures(raw: Int): Manager.Item.Failures = Manager.Item.Failures.lift.carried(carry(raw))

  object Timed extends Newtype[Instant, Pure]:
    def at(raw: String): Manager.Time = Manager.Time.lift.carried(carry(Instant.parse(raw)))
    def firing(raw: String): Cron.Time = Cron.Time.lift.carried(carry(Instant.parse(raw)))
