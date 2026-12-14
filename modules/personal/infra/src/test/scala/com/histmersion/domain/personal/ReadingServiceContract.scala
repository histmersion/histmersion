package com.histmersion
package domain.personal

import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.principal.Principal
import domain.kernel.principal.User
import domain.kernel.problem.Problems
import util.database.{SharedState, TestDatabase}
import util.identity.{Ids, Origin, Readable, Readables, Record, Referable, Referables, Reference}

import munit.FunSuite

import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.Random
import java.util.concurrent.atomic.AtomicLong

abstract class ReadingServiceContract extends FunSuite:
  protected def withService[A](site: ReadingService.Site)(use: ReadingService => A): A

  final private class Ticking(start: Instant) extends Clock:
    private val seconds = AtomicLong(0L)
    def getZone: ZoneId = ZoneOffset.UTC
    override def withZone(zone: ZoneId): Clock = this
    def instant(): Instant = start.plusSeconds(seconds.getAndIncrement())

  private def reading[A](use: (ReadingService, Referable.InMemory, Readable.InMemory) => A): A =
    val clock = Ticking(Instant.parse("2026-12-04T10:15:30.123456Z"))
    val origin = Id.v7[Origin](Instant.parse("2026-12-04T10:00:00Z"), Id.Random(high = 1L, low = 2L))
    val sources = Referable.InMemory(Reference.Kind.Source, SharedState(Referable.Records.empty))
    val referables = Referables.of(Vector(sources)).getOrElse(fail("one owner per kind"))
    val library = Readable.InMemory(Reference.Kind.Source, SharedState(Vector.empty[Readable.Unread]))
    val readables = Readables.of(Vector(library)).getOrElse(fail("one owner per kind"))
    withService(
      ReadingService.Site(
        clock = clock,
        ids = Ids(clock, Random(29)),
        origin = origin,
        referables = referables,
        readables = readables
      )
    )(service => use(service, sources, library))

  private def referring[A](use: (ReadingService, Referable.InMemory) => A): A =
    reading((service, sources, _) => use(service, sources))

  private def service[A](use: ReadingService => A): A = referring((reading, _) => use(reading))

  private def asked(kind: Option[Reference.Kind], show: ReadMark.Show, size: Paging.Size): ReadingService.Asked =
    ReadingService.Asked(kind = kind, show = show, size = size)

  private def all: ReadingService.Asked = asked(None, ReadMark.Show.All, Paging.Size(1000))

  private def records(listed: Either[Problems, Vector[Listed[ReadMark]]]): Either[Problems, Vector[ReadMark]] =
    listed.map(_.map(_.record))

  private def refusals[A](result: Either[Problems, A]): Vector[ReadMark.Problem] =
    result.left.toOption.map(_.toVector).getOrElse(Vector.empty).collect { case problem: ReadMark.Problem =>
      problem
    }

  private val me = Personal.Owner.Local
  private val someoneElse =
    Personal.Owner.Person(Id.v7[User](Instant.parse("2026-12-04T08:00:00Z"), Id.Random(high = 3L, low = 4L)))

  private def hittites: Target.Item = Target.Item(Reference.Kind.Source, Target.Key("hittite2003"), None)

  private def troy: Target.Item = Target.Item(Reference.Kind.Article, Target.Key("troy"), None)

  private def stored(
      reading: ReadingService,
      owner: Personal.Owner,
      asked: ReadingService.Marked
  ): Either[Problems, ReadMark] =
    reading.mark(owner, asked).map(_.record)

  private def marked(item: Target.Item, change: ReadMark.Change): ReadingService.Marked =
    ReadingService.Marked(item = item, change = change, shown = None)

  test("restored origin changes new read marks without rewriting existing marks"):
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    service { reading =>
      val first =
        stored(reading, me, marked(hittites, ReadMark.Change.Read)).fold(problems => fail(problems.toString), identity)
      val restored = Id.v7[Origin](Instant.EPOCH, Id.Random(high = 19L, low = 20L))
      assertEquals(TestDatabase.quiet(reading.restored(restored)), Right(()))
      assertEquals(stored(reading, me, marked(troy, ReadMark.Change.Read)).map(_.origin), Right(restored))
      assert(records(reading.marks(me, all)).exists(_.contains(first)))
    }

  test("an item read is marked read, once, and listed"):
    service { reading =>
      val read = stored(
        reading,
        me,
        ReadingService.Marked(item = hittites, change = ReadMark.Change.Read, shown = Some(Target.Label("Hittite")))
      )
      read match
        case Right(mark) =>
          assertEquals(mark.item, hittites)
          assertEquals(mark.read, Some(mark.created))
          assertEquals(mark.opened, None)
          assertEquals(mark.shown, Some(Target.Label("Hittite")))
          assertEquals(records(reading.marks(me, all)), Right(Vector(mark)))
          assertEquals(records(reading.marks(someoneElse, all)), Right(Vector.empty))
        case Left(problems) => fail(problems.toString)
    }

  test("opening and unreading change one mark per item, keeping what they do not change"):
    service { reading =>
      val result =
        for
          read <- stored(
            reading,
            me,
            ReadingService.Marked(item = hittites, change = ReadMark.Change.Read, shown = Some(Target.Label("H")))
          )
          opened <- stored(reading, me, marked(hittites, ReadMark.Change.Opened))
          unread <- stored(reading, me, marked(hittites, ReadMark.Change.Unread))
          other <- stored(reading, me, marked(troy, ReadMark.Change.Opened))
          listed <- records(reading.marks(me, all))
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
      val event: Target.Item = Target.Item(Reference.Kind.Event, Target.Key("e1"), None)
      assertEquals(
        refusals(stored(reading, me, marked(event, ReadMark.Change.Read))),
        Vector(ReadMark.Problem.Unreadable(Reference.Kind.Event))
      )
      assertEquals(records(reading.marks(me, all)), Right(Vector.empty))
    }

  test("the marks of a kind no one reads are refused, those of a readable kind listed"):
    service { reading =>
      val _ = stored(reading, me, marked(hittites, ReadMark.Change.Read))
      Vector(Reference.Kind.Event, Reference.Kind.Place, Reference.Kind.Picture, Reference.Kind.Goal).foreach { kind =>
        assertEquals(
          refusals(reading.marks(me, asked(Some(kind), ReadMark.Show.All, Paging.Size(10)))),
          Vector(ReadMark.Problem.Unreadable(kind))
        )
      }
      assertEquals(
        records(reading.marks(me, asked(Some(Reference.Kind.Source), ReadMark.Show.All, Paging.Size(10)))).map(_.size),
        Right(1)
      )
      assertEquals(
        records(reading.marks(me, asked(Some(Reference.Kind.Article), ReadMark.Show.All, Paging.Size(10)))),
        Right(Vector.empty)
      )
    }

  test("a source its domain knows is marked with its uid, and listed with its current title"):
    referring { (reading, sources) =>
      val uid = Id.v7[Record](Instant.parse("2026-12-04T09:00:00Z"), Id.Random(high = 7L, low = 3L))
      sources.put(hittites.key, Target.Label("Hittite texts"), Some(uid))
      val result =
        for
          mark <- stored(reading, me, marked(hittites, ReadMark.Change.Read))
          listed <- reading.marks(me, all)
        yield (mark, listed)
      val known: Target.Item = Target.Item(Reference.Kind.Source, hittites.key, Some(uid))
      result match
        case Right((mark, listed)) =>
          assertEquals(mark.item, known)
          assertEquals(
            listed.map(_.shown),
            Vector(Listed.Shown(known, Some(Target.Label("Hittite texts")), Referable.State.Live))
          )
        case Left(problems) => fail(problems.toString)
    }

  test("a mark is answered under the item's current key and title, as a list shows it"):
    referring { (reading, sources) =>
      val uid = Id.v7[Record](Instant.parse("2026-12-04T09:00:00Z"), Id.Random(high = 7L, low = 4L))
      sources.put(hittites.key, Target.Label("Hittite texts"), Some(uid))
      sources.rename(from = hittites.key, to = Target.Key("hittite2004"))
      val renamed: Target.Item = Target.Item(Reference.Kind.Source, Target.Key("hittite2004"), Some(uid))
      assertEquals(
        reading.mark(me, marked(hittites, ReadMark.Change.Read)).map(_.shown),
        Right(Listed.Shown(renamed, Some(Target.Label("Hittite texts")), Referable.State.Renamed(renamed.key)))
      )
    }

  test("a list shows the read, the opened or every mark, of one kind, the latest first, at most its size"):
    service { reading =>
      val anatolia: Target.Item = Target.Item(Reference.Kind.Source, Target.Key("anatolia"), None)
      val result =
        for
          readFirst <- stored(reading, me, marked(hittites, ReadMark.Change.Read))
          openedOnly <- stored(reading, me, marked(troy, ReadMark.Change.Opened))
          readSecond <- stored(reading, me, marked(anatolia, ReadMark.Change.Read))
          read <- records(reading.marks(me, asked(None, ReadMark.Show.Read, Paging.Size(10))))
          opened <- records(reading.marks(me, asked(None, ReadMark.Show.Opened, Paging.Size(10))))
          articles <- records(
            reading.marks(me, asked(Some(Reference.Kind.Article), ReadMark.Show.All, Paging.Size(10)))
          )
          latest <- records(reading.marks(me, asked(None, ReadMark.Show.All, Paging.Size(1))))
        yield (Vector(readFirst, openedOnly, readSecond), Vector(read, opened, articles, latest))
      result match
        case Right((Vector(readFirst, openedOnly, readSecond), lists)) =>
          assertEquals(
            lists,
            Vector(Vector(readSecond, readFirst), Vector(openedOnly), Vector(openedOnly), Vector(readSecond))
          )
        case Right(other)   => fail(other.toString)
        case Left(problems) => fail(problems.toString)
    }

  test("the unread are what the kind's owner keeps less what is read, by title, a page at a time"):
    reading { (service, _, library) =>
      def kept(item: Target.Item, title: Target.Label): Readable.Unread =
        Readable.Unread(
          reference = item.reference,
          title = title,
          authors = Vector.empty,
          year = None,
          status = None,
          period = None
        )
      val bogazkoy: Target.Item = Target.Item(Reference.Kind.Source, Target.Key("bogazkoy"), None)
      library.put(kept(hittites, Target.Label("Hittite texts")))
      library.put(kept(Target.Item(Reference.Kind.Source, Target.Key("amarna"), None), Target.Label("amarna letters")))
      library.put(kept(bogazkoy, Target.Label("Boğazköy archives")))
      val result =
        for
          before <- service.unread(me, Reference.Kind.Source, Paging.first(Paging.Size(10)))
          _ <- stored(service, me, marked(hittites, ReadMark.Change.Read))
          _ <- stored(service, me, marked(bogazkoy, ReadMark.Change.Opened))
          after <- service.unread(me, Reference.Kind.Source, Paging(size = Paging.Size(1), from = Paging.Offset(1)))
          theirs <- service.unread(someoneElse, Reference.Kind.Source, Paging.first(Paging.Size(10)))
          articles <- service.unread(me, Reference.Kind.Article, Paging.first(Paging.Size(10)))
        yield (before, after, theirs, articles)
      result match
        case Right((before, after, theirs, articles)) =>
          assertEquals(
            before.items.map(_.reference.key),
            Vector(Target.Key("amarna"), Target.Key("bogazkoy"), hittites.key)
          )
          assertEquals(after, Paging.Paged(Vector(before.items(1)), Paging.Total(2)))
          assertEquals(theirs.total, Paging.Total(3))
          assertEquals(articles, Paging.Paged(Vector.empty[Readable.Unread], Paging.Total(0)))
        case Left(problems) => fail(problems.toString)
      assertEquals(
        refusals(service.unread(me, Reference.Kind.Event, Paging.first(Paging.Size(10)))),
        Vector(ReadMark.Problem.Unreadable(Reference.Kind.Event))
      )
    }
