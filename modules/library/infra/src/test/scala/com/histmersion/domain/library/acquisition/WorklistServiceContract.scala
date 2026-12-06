package com.histmersion.domain.library.acquisition

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.grant.Granted
import java.time.{Clock, Instant, ZoneOffset}
import munit.FunSuite

abstract class WorklistServiceContract extends FunSuite:
  protected def withService[A](clock: Clock)(use: WorklistService => Granted.LibraryWrite ?=> A): A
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
