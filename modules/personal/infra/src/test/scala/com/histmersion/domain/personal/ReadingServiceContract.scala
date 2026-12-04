package com.histmersion.domain.personal

import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.identity.{Ids, Origin, Record}
import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.Random
import java.util.concurrent.atomic.{AtomicLong, AtomicReference}
import munit.FunSuite

abstract class ReadingServiceContract extends FunSuite:
  protected def withService[A](site: ReadingService.Site)(use: ReadingService => A): A

  final private class Ticking(start: Instant) extends Clock:
    private val seconds = AtomicLong(0L)
    def getZone: ZoneId = ZoneOffset.UTC
    override def withZone(zone: ZoneId): Clock = this
    def instant(): Instant = start.plusSeconds(seconds.getAndIncrement())

  private def referring[A](use: (ReadingService, Referable.InMemory) => A): A =
    val clock = Ticking(Instant.parse("2026-12-04T10:15:30.123456Z"))
    val origin = Id.v7[Origin](Instant.parse("2026-12-04T10:00:00Z"), Id.Random(high = 1L, low = 2L))
    val sources = Referable.InMemory(Target.Kind.Source, AtomicReference(Referable.Records.empty))
    val referables = Referables.of(Vector(sources)).getOrElse(fail("one owner per kind"))
    withService(
      ReadingService.Site(clock = clock, ids = Ids(clock, Random(29)), origin = origin, referables = referables)
    )(reading => use(reading, sources))

  private def service[A](use: ReadingService => A): A = referring((reading, _) => use(reading))

  private def records(listed: Either[Problems, Vector[Listed[ReadMark]]]): Either[Problems, Vector[ReadMark]] =
    listed.map(_.map(_.record))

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
          assertEquals(records(reading.marks(me)), Right(Vector(mark)))
          assertEquals(records(reading.marks(someoneElse)), Right(Vector.empty))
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
          listed <- records(reading.marks(me))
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
      assertEquals(records(reading.marks(me)), Right(Vector.empty))
    }

  test("a source its domain knows is marked with its uid, and listed with its current title"):
    referring { (reading, sources) =>
      val uid = Id.v7[Record](Instant.parse("2026-12-04T09:00:00Z"), Id.Random(high = 7L, low = 3L))
      sources.put(hittites.key, Target.Label("Hittite texts"), Some(uid))
      val result =
        for
          mark <- reading.mark(me, marked(hittites, ReadMark.Change.Read))
          listed <- reading.marks(me)
        yield (mark, listed)
      val known: Target.Item = Target.Item(Target.Kind.Source, hittites.key, Some(uid))
      result match
        case Right((mark, listed)) =>
          assertEquals(mark.item, known)
          assertEquals(
            listed.map(_.shown),
            Vector(Referable.Shown(known, Some(Target.Label("Hittite texts")), Referable.State.Live))
          )
        case Left(problems) => fail(problems.toString)
    }
