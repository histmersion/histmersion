package com.histmersion
package server

import domain.automation.managers.{Cron, Manager, ManagerService}
import domain.automation.subjects.Goal
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.problem.{Outcome, Problems}
import kernel.Newtype
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Instant

abstract class ManagerServiceContract extends FunSuite:
  import ManagerServiceContract.*

  protected def withService[A](use: (ManagerService, () => Id[RunJobs.Row]) => A): A

  protected def withGoal[A](goal: Goal.Slug)(use: ManagerService => A): A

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
    withGoal(walls) { managers =>
      assertEquals(managers.create(watching(unwatched, absent)), refused(ManagerService.Refused.MissingGoal(absent)))
      assertEquals(managers.ensure(watching(unwatched, absent)), refused(ManagerService.Refused.MissingGoal(absent)))
      assertEquals(ok(managers.listed), Vector.empty)
      assertEquals(ok(managers.create(watching(watcher, walls))).goal, Some(walls))
      assertEquals(managers.create(watching(watcher, absent)), refused(ManagerService.Refused.MissingGoal(absent)))
      assertEquals(ok(managers.ensure(watching(watcher, absent))).goal, Some(walls))
      assertEquals(ok(managers.listed).map(manager => (manager.id, manager.goal)), Vector((watcher, Some(walls))))
      assertEquals(ManagerService.Refused.MissingGoal(absent).outcome, Outcome.NotFound)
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
