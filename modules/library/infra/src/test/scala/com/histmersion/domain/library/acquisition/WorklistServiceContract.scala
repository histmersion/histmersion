package com.histmersion
package domain.library.acquisition

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
import util.database.SharedTransactor
import util.runtime.Scope

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

abstract class WorklistServiceContract extends FunSuite:
  protected def withService[A](clock: Clock)(use: WorklistService => Granted.LibraryWrite ?=> A): A
  protected def withOwners[A](clock: Clock)(
      use: (WorklistService, WorklistService, SharedTransactor) => Granted.LibraryWrite ?=> A
  ): A
  protected def clock: Clock = Clock.fixed(Instant.parse("2026-12-06T10:15:30.123456Z"), ZoneOffset.UTC)
  protected def added(text: Worklist.Text): Worklist.Added = Worklist.Added(
    text,
    Some(Worklist.Topic("  topic  ")),
    Worklist.Status.Open,
    None,
    None,
    None,
    None,
    Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))
  )
  private def done: Worklist.Edit =
    Worklist.Edit(Some(Worklist.Status.Done), None, None, Some(Worklist.Reason(" bought ")), None, None, None)

  test("add preserves text, creator and microseconds; topic is trimmed; blank text is refused"):
    withService(clock) { service =>
      val item = service.add(added(Worklist.Text(" Get 10.5555/example "))).getOrElse(fail("add"))
      assertEquals(item.text, Worklist.Text(" Get 10.5555/example "))
      assertEquals(item.topic, Some(Worklist.Topic("topic")))
      assertEquals(item.created, Worklist.Time.of(clock))
      assertEquals(item.actor, Some(Worklist.Actor.Person))
      assertEquals(item.creator, added(item.text).creator)
      assertEquals(
        service.add(added(Worklist.Text(" "))).left.toOption.map(_.toVector),
        Some(Vector(Worklist.Problem.BlankText))
      )
      assertEquals(service.list(Worklist.Scope.Open), Right(Vector(item)))
    }

  test("done keeps the first completion time; reopening clears completion and its job"):
    withService(clock) { service =>
      val item = service.add(added(Worklist.Text("A synthetic atlas"))).getOrElse(fail("add"))
      val closed = service.edit(item.id, done).getOrElse(fail("done"))
      assertEquals(closed.done, Some(Worklist.Time.of(clock)))
      assertEquals(closed.reason, Some(Worklist.Reason("bought")))
      assertEquals(service.list(Worklist.Scope.Open), Right(Vector.empty))
      assertEquals(service.edit(item.id, done), Right(closed))
      assertEquals(service.list(Worklist.Scope.All), Right(Vector(closed)))
      val reopened = service
        .edit(
          item.id,
          Worklist.Edit(Some(Worklist.Status.Open), None, None, Some(Worklist.Reason(" ")), None, None, None)
        )
        .getOrElse(fail("reopen"))
      assertEquals(reopened.done, None)
      assertEquals(reopened.closedBy, None)
      assertEquals(reopened.reason, None)
    }

  test("a removed item is returned as it was; a second removal is missing; ids are never reused"):
    withService(clock) { service =>
      val first = service.add(added(Worklist.Text("First"))).getOrElse(fail("add"))
      assertEquals(service.remove(first.id), Right(first))
      assert(service.remove(first.id).isLeft)
      assert(service.find(first.id).isLeft)
      val second = service.add(added(Worklist.Text("Second"))).getOrElse(fail("add"))
      assertNotEquals(first.id, second.id)
      assertEquals(service.list(Worklist.Scope.All), Right(Vector(second)))
    }

  test("an invalid edit changes no field; imported done and note records keep their meaning"):
    withService(clock) { service =>
      val first = service.add(added(Worklist.Text("Original"))).getOrElse(fail("add"))
      assert(
        service
          .edit(
            first.id,
            Worklist.Edit(Some(Worklist.Status.Done), Some(Worklist.Text(" ")), None, None, None, None, None)
          )
          .isLeft
      )
      assertEquals(service.find(first.id), Right(first))
      val note = service
        .add(
          Worklist.Added(Worklist.Text("A preamble"), None, Worklist.Status.Note, None, None, None, None, first.creator)
        )
        .getOrElse(fail("note"))
      assertEquals(note.done, None)
      assertEquals(service.list(Worklist.Scope.Open), Right(Vector(first)))
      assertEquals(service.list(Worklist.Scope.All), Right(Vector(first, note)))
    }

  test("workflow acquisition reuses open and completed DOI items while preserving their text and creator"):
    withService(clock) { service =>
      val doi = Work.Doi("10.5555/zq.work")
      val first =
        service.acquire(doi, added(Worklist.Text("First https://doi.org/10.5555/ZQ.WORK."))).getOrElse(fail("acquire"))
      assertEquals(first.arrival, Worklist.Arrival.Added)
      val other = added(Worklist.Text("Another description https://doi.org/10.5555/zq.work"))
      assertEquals(service.acquire(doi, other), Right(Worklist.Acquired(first.item, Worklist.Arrival.Existing)))
      val closed = service.edit(first.item.id, done).getOrElse(fail("done"))
      assertEquals(service.acquire(doi, other), Right(Worklist.Acquired(closed, Worklist.Arrival.Existing)))
      assertEquals(service.list(Worklist.Scope.All), Right(Vector(closed)))
    }

  test("a page holds the newest items of its scope, and before reaches the older ones until none remain"):
    withService(clock) { service =>
      val texts = Vector(Worklist.Text("one"), Worklist.Text("two"), Worklist.Text("three"), Worklist.Text("four"))
      val items = texts.map(text => service.add(added(text)).getOrElse(fail("add")))
      val closed = service.edit(items(2).id, done).getOrElse(fail("done"))
      def page(scope: Worklist.Scope, before: Option[Worklist.Id]) =
        service.page(Worklist.Window(scope, Paging.Size(2), before))
      assertEquals(page(Worklist.Scope.All, None), Right(Worklist.Page(Vector(closed, items(3)), Some(closed.id))))
      assertEquals(page(Worklist.Scope.All, Some(closed.id)), Right(Worklist.Page(items.take(2), None)))
      assertEquals(page(Worklist.Scope.Open, None), Right(Worklist.Page(Vector(items(1), items(3)), Some(items(1).id))))
      assertEquals(page(Worklist.Scope.Open, Some(items(1).id)), Right(Worklist.Page(items.take(1), None)))
      assertEquals(
        service.page(Worklist.Window(Worklist.Scope.All, Paging.Size(4), None)),
        service.list(Worklist.Scope.All).map(Worklist.Page(_, None))
      )
    }

  test("competing workflow acquisitions publish one item and return the same owner row"):
    withOwners(clock) { (service, competing, _) =>
      val doi = Work.Doi("10.5555/zq.race")
      val wanted = added(Worklist.Text("https://doi.org/10.5555/zq.race"))
      val results = Scope.supervised {
        Vector(service, competing, service, competing, service, competing, service, competing)
          .map(owner => Scope.fork(owner.acquire(doi, wanted)))
          .map(_.join())
          .map(_.getOrElse(fail("acquire")))
      }
      assertEquals(results.count(_.arrival == Worklist.Arrival.Added), 1)
      assertEquals(results.map(_.item).distinct.size, 1)
      assertEquals(service.list(Worklist.Scope.All), Right(Vector(results.head.item)))
    }

  test("prose notes do not claim a DOI and invalid workflow text publishes nothing"):
    withService(clock) { service =>
      val doi = Work.Doi("10.5555/zq.note")
      val note = service
        .add(added(Worklist.Text("About https://doi.org/10.5555/zq.note")).modify(_.status).setTo(Worklist.Status.Note))
        .getOrElse(fail("note"))
      assert(service.acquire(doi, added(Worklist.Text("  "))).isLeft)
      assert(service.acquire(doi, added(Worklist.Text("https://doi.org/10.5555/other"))).isLeft)
      assertEquals(service.list(Worklist.Scope.All), Right(Vector(note)))
      val acquired =
        service.acquire(doi, added(Worklist.Text("https://doi.org/10.5555/zq.note"))).getOrElse(fail("acquire"))
      assertEquals(acquired.arrival, Worklist.Arrival.Added)
      assertNotEquals(acquired.item.id, note.id)
    }

  test("outer rollback releases the DOI claim and leaves no item"):
    withOwners(clock) { (service, competing, transaction) =>
      val doi = Work.Doi("10.5555/zq.rollback")
      val wanted = added(Worklist.Text("https://doi.org/10.5555/zq.rollback"))
      val failure = Worklist.missing(Worklist.Id(999))
      val rolled: Either[Problems, Unit] = transaction.atomically {
        service.acquire(doi, wanted).flatMap(_ => Left(failure))
      }
      assertEquals(rolled, Left(failure))
      assertEquals(competing.list(Worklist.Scope.All), Right(Vector.empty))
      val acquired = competing.acquire(doi, wanted).getOrElse(fail("acquire after rollback"))
      assertEquals(acquired.arrival, Worklist.Arrival.Added)
      assertEquals(service.list(Worklist.Scope.All), Right(Vector(acquired.item)))
    }
