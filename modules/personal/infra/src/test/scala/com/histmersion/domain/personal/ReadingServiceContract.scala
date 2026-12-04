package com.histmersion.domain.personal

import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.identity.{Ids, Origin}
import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.Random
import java.util.concurrent.atomic.AtomicLong
import munit.FunSuite

abstract class ReadingServiceContract extends FunSuite:
  protected def withService[A](site: ReadingService.Site)(use: ReadingService => A): A

  final private class Ticking(start: Instant) extends Clock:
    private val seconds = AtomicLong(0L)
    def getZone: ZoneId = ZoneOffset.UTC
    override def withZone(zone: ZoneId): Clock = this
    def instant(): Instant = start.plusSeconds(seconds.getAndIncrement())

  private def service[A](use: ReadingService => A): A =
    val clock = Ticking(Instant.parse("2026-12-04T10:15:30.123456Z"))
    val origin = Id.v7[Origin](Instant.parse("2026-12-04T10:00:00Z"), Id.Random(high = 1L, low = 2L))
    withService(ReadingService.Site(clock = clock, ids = Ids(clock, Random(29)), origin = origin))(use)

  private def refusals[A](result: Either[Problems, A]): Vector[ReadMark.Problem] =
    result.left.toOption.map(_.toVector).getOrElse(Vector.empty).collect { case problem: ReadMark.Problem =>
      problem
    }

  private val me = Personal.Owner("local")
  private val someoneElse = Personal.Owner("guest")

  private def hittites: Target.Item = Target.Item(Target.Kind.Source, Target.Key("hittite2003"), None)

  private def troy: Target.Item = Target.Item(Target.Kind.Article, Target.Key("troy"), None)

  private def marked(item: Target.Item, change: ReadMark.Change): ReadingService.Marked =
    ReadingService.Marked(item = item, change = change, shown = None)

  test("an item read is marked read, once, and listed"):
    service { reading =>
      val read = reading.mark(
        me,
        ReadingService.Marked(item = hittites, change = ReadMark.Change.Read, shown = Some(Target.Label("Hittite")))
      )
      read match
        case Right(mark) =>
          assertEquals(mark.item, hittites)
          assertEquals(mark.read, Some(mark.created))
          assertEquals(mark.opened, None)
          assertEquals(mark.shown, Some(Target.Label("Hittite")))
          assertEquals(reading.marks(me), Right(Vector(mark)))
          assertEquals(reading.marks(someoneElse), Right(Vector.empty))
        case Left(problems) => fail(problems.toString)
    }

  test("opening and unreading change one mark per item, keeping what they do not change"):
    service { reading =>
      val result =
        for
          read <- reading.mark(
            me,
            ReadingService.Marked(item = hittites, change = ReadMark.Change.Read, shown = Some(Target.Label("H")))
          )
          opened <- reading.mark(me, marked(hittites, ReadMark.Change.Opened))
          unread <- reading.mark(me, marked(hittites, ReadMark.Change.Unread))
          other <- reading.mark(me, marked(troy, ReadMark.Change.Opened))
          listed <- reading.marks(me)
        yield (read, opened, unread, other, listed)
      result match
        case Right((read, opened, unread, other, listed)) =>
          assertEquals(opened.read, read.read)
          assert(opened.opened.isDefined)
          assertEquals(unread.read, None)
          assertEquals(unread.opened, opened.opened)
          assertEquals(unread.shown, Some(Target.Label("H")))
          assertEquals(Vector(read.id, opened.id, unread.id).distinct, Vector(read.id))
          assertEquals(unread.created, read.created)
          assertEquals(listed, Vector(other, unread))
        case Left(problems) => fail(problems.toString)
    }

  test("only sources and articles are read"):
    service { reading =>
      val event: Target.Item = Target.Item(Target.Kind.Event, Target.Key("e1"), None)
      assertEquals(
        refusals(reading.mark(me, marked(event, ReadMark.Change.Read))),
        Vector(ReadMark.Problem.Unreadable(Target.Kind.Event))
      )
      assertEquals(reading.marks(me), Right(Vector.empty))
    }
