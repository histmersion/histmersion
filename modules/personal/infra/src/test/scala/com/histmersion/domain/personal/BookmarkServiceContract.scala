package com.histmersion.domain.personal

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.geo.{Latitude, LatLon, Longitude}
import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.kernel.principal.User
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.Words
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.util.identity.{Ids, Origin, Record, Referable, Referables, Reference}
import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.Random
import java.util.concurrent.atomic.{AtomicLong, AtomicReference}
import munit.FunSuite

abstract class BookmarkServiceContract extends FunSuite:
  protected def withService[A](site: BookmarkService.Site)(use: BookmarkService => A): A

  final private class Ticking(start: Instant) extends Clock:
    private val seconds = AtomicLong(0L)
    def getZone: ZoneId = ZoneOffset.UTC
    override def withZone(zone: ZoneId): Clock = this
    def instant(): Instant = start.plusSeconds(seconds.getAndIncrement())

  private def referring[A](use: (BookmarkService, Referable.InMemory) => A): A =
    val clock = Ticking(Instant.parse("2026-12-04T10:15:30.123456Z"))
    val origin = Id.v7[Origin](Instant.parse("2026-12-04T10:00:00Z"), Id.Random(high = 1L, low = 2L))
    val sources = Referable.InMemory(Reference.Kind.Source, AtomicReference(Referable.Records.empty))
    val referables = Referables.of(Vector(sources)).getOrElse(fail("one owner per kind"))
    withService(
      BookmarkService.Site(clock = clock, ids = Ids(clock, Random(17)), origin = origin, referables = referables)
    )(bookmarks => use(bookmarks, sources))

  private def service[A](use: BookmarkService => A): A = referring((bookmarks, _) => use(bookmarks))

  private def records(listed: Either[Problems, Vector[Listed[Bookmark]]]): Either[Problems, Vector[Bookmark]] =
    listed.map(_.map(_.record))

  private def beckman: Target.Key = Target.Key("beckman2003")

  private def recordOf(low: Long): Id[Record] =
    Id.v7[Record](Instant.parse("2026-12-04T09:00:00Z"), Id.Random(high = 7L, low = low))

  private def refusals[A](result: Either[Problems, A]): Vector[Bookmark.Problem] =
    result.left.toOption.map(_.toVector).getOrElse(Vector.empty).collect { case problem: Bookmark.Problem =>
      problem
    }

  private def all: BookmarkService.Asked =
    BookmarkService.Asked(shape = None, words = Words.everything, size = Paging.Size(1000))

  private val me = Personal.Owner.Local
  private val someoneElse =
    Personal.Owner.Person(Id.v7[User](Instant.parse("2026-12-04T08:00:00Z"), Id.Random(high = 3L, low = 4L)))
  private val web = Creator.Manual(Creator.Part.Known(Creator.Surface.Web))

  private def hittites: Target = Target.Item(Reference.Kind.Source, Target.Key("hittite2003"), None)

  private def bronzeAge: Period = Period.from(start = Year(-3300L), end = Year(-1200L)).getOrElse(fail("a period"))

  private def troy: LatLon = LatLon(Latitude(39.96), Longitude(26.24))

  private def added(target: Target): BookmarkService.Added =
    BookmarkService.Added(target = target, label = None, shown = None)

  test("a bookmark added is listed, newest first, with what it was added with"):
    service { bookmarks =>
      val first = bookmarks.add(
        me,
        BookmarkService.Added(
          target = hittites,
          label = Some(Bookmark.Label("read first")),
          shown = Some(Target.Label("Hittite texts"))
        ),
        web
      )
      val second = bookmarks.add(me, added(Target.Span(bronzeAge)), web)
      val listed = records(bookmarks.list(me, all))
      assertEquals(listed, first.flatMap(one => second.map(two => Vector(two, one))))
      assertEquals(first.map(_.label), Right(Some(Bookmark.Label("read first"))))
      assertEquals(first.map(_.creator), Right(web))
      assertEquals(records(bookmarks.list(someoneElse, all)), Right(Vector.empty))
    }

  test("every target shape is kept as added"):
    service { bookmarks =>
      val targets = Vector[Target](
        hittites,
        Target.Item(Reference.Kind.Picture, Target.Key("p7"), None),
        Target.Point(troy, Some(Target.Zoom(7.5)), Some(bronzeAge)),
        Target.Point(troy, None, None),
        Target.View(state = Some(Target.State("layers=sites")), at = Some(troy), zoom = None, period = None),
        Target.View(state = None, at = None, zoom = None, period = Some(bronzeAge)),
        Target.Span(bronzeAge)
      )
      val kept = targets.map(target => bookmarks.add(me, added(target), web).map(_.target))
      assertEquals(kept, targets.map(Right(_)))
      assertEquals(records(bookmarks.list(me, all)).map(_.map(_.target).toSet), Right(targets.toSet))
    }

  test("an item is bookmarked once: adding it again answers the bookmark it has"):
    service { bookmarks =>
      val first = bookmarks.add(me, added(hittites), web)
      val again = bookmarks.add(me, added(hittites), web)
      assertEquals(again, first)
      assertEquals(bookmarks.list(me, all).map(_.length), Right(1))
      val theirs = bookmarks.add(someoneElse, added(hittites), web)
      assertNotEquals(theirs.map(_.id), first.map(_.id))
    }

  test("a relabelled bookmark keeps its target and is updated later"):
    service { bookmarks =>
      val result =
        for
          first <- bookmarks.add(me, added(hittites), web)
          relabelled <- bookmarks.relabel(me, first.id, Some(Bookmark.Label("cited in troy")))
          listed <- records(bookmarks.list(me, all))
        yield (first, relabelled, listed)
      result match
        case Right((first, relabelled, listed)) =>
          assertEquals(relabelled.label, Some(Bookmark.Label("cited in troy")))
          assertEquals(relabelled.target, first.target)
          assert(Ordering[Personal.Time].gt(relabelled.updated, first.updated))
          assertEquals(listed, Vector(relabelled))
        case Left(problems) => fail(problems.toString)
    }

  test("a bookmark that is not the owner's, or not there, is missing"):
    service { bookmarks =>
      val first = bookmarks.add(me, added(hittites), web).getOrElse(fail("added"))
      assertEquals(refusals(bookmarks.relabel(someoneElse, first.id, None)), Vector(Bookmark.Problem.Missing(first.id)))
      assertEquals(refusals(bookmarks.remove(someoneElse, first.id)), Vector(Bookmark.Problem.Missing(first.id)))
      assertEquals(records(bookmarks.list(me, all)), Right(Vector(first)))
    }

  test("a removed bookmark is no longer listed, removed once, and its item can be bookmarked anew"):
    service { bookmarks =>
      val first = bookmarks.add(me, added(hittites), web).getOrElse(fail("added"))
      assertEquals(bookmarks.remove(me, first.id), Right(first))
      assertEquals(records(bookmarks.list(me, all)), Right(Vector.empty))
      assertEquals(refusals(bookmarks.remove(me, first.id)), Vector(Bookmark.Problem.Missing(first.id)))
      assertEquals(refusals(bookmarks.relabel(me, first.id, None)), Vector(Bookmark.Problem.Missing(first.id)))
      val anew = bookmarks.add(me, added(hittites), web)
      assertNotEquals(anew.map(_.id), Right(first.id))
      assertEquals(records(bookmarks.list(me, all)).map(_.map(_.id)), anew.map(bookmark => Vector(bookmark.id)))
    }

  test("an item its domain knows is kept with its uid, and listed under its current key and title"):
    referring { (bookmarks, sources) =>
      sources.put(beckman, Target.Label("Hittite Diplomatic Texts"), Some(recordOf(1L)))
      val asked: Target = Target.Item(Reference.Kind.Source, beckman, None)
      val kept: Target = Target.Item(Reference.Kind.Source, beckman, Some(recordOf(1L)))
      val renamed: Target = Target.Item(Reference.Kind.Source, Target.Key("beckman1999"), Some(recordOf(1L)))
      val result =
        for
          bookmark <- bookmarks.add(
            me,
            BookmarkService.Added(target = asked, label = None, shown = Some(Target.Label("as first seen"))),
            web
          )
          _ = sources.rename(from = beckman, to = Target.Key("beckman1999"))
          listed <- bookmarks.list(me, all)
        yield (bookmark, listed)
      result match
        case Right((bookmark, listed)) =>
          assertEquals(bookmark.target, kept)
          assertEquals(
            listed.map(_.shown),
            Vector(
              Listed.Shown(
                renamed,
                Some(Target.Label("Hittite Diplomatic Texts")),
                Referable.State.Renamed(Target.Key("beckman1999"))
              )
            )
          )
        case Left(problems) => fail(problems.toString)
    }

  test("an item bookmarked again with a label is relabelled, without one is answered as it is"):
    service { bookmarks =>
      val result =
        for
          first <- bookmarks.add(me, added(hittites), web)
          plain <- bookmarks.add(me, added(hittites), web)
          labelled <- bookmarks.add(
            me,
            BookmarkService.Added(target = hittites, label = Some(Bookmark.Label("again")), shown = None),
            web
          )
          listed <- records(bookmarks.list(me, all))
        yield (first, plain, labelled, listed)
      result match
        case Right((first, plain, labelled, listed)) =>
          assertEquals(plain, first)
          assertEquals(labelled.id, first.id)
          assertEquals(labelled.label, Some(Bookmark.Label("again")))
          assertEquals(listed, Vector(labelled))
        case Left(problems) => fail(problems.toString)
    }

  private def asked(shape: Option[Target.Shape], words: Words, size: Paging.Size): BookmarkService.Asked =
    BookmarkService.Asked(shape = shape, words = words, size = size)

  test("a list keeps one shape, the words its label, title or key holds, and at most its size, newest first"):
    referring { (bookmarks, sources) =>
      val diplomaticKey = Target.Key("beckman1999")
      sources.put(diplomaticKey, Target.Label("Hittite Diplomatic Texts"), None)
      val ofSources = Some(Target.Shape.Item(Reference.Kind.Source))
      val result =
        for
          diplomatic <- bookmarks.add(me, added(Target.Item(Reference.Kind.Source, diplomaticKey, None)), web)
          labelled <- bookmarks.add(
            me,
            BookmarkService.Added(target = hittites, label = Some(Bookmark.Label("Treaty draft")), shown = None),
            web
          )
          span <- bookmarks.add(me, added(Target.Span(bronzeAge)), web)
          sourcesOnly <- records(bookmarks.list(me, asked(ofSources, Words.everything, Paging.Size(10))))
          spans <- records(bookmarks.list(me, asked(Some(Target.Shape.Span), Words.everything, Paging.Size(10))))
          byTitle <- records(
            bookmarks.list(me, asked(None, Words.of(Target.Label("DIPLOMATIC texts")), Paging.Size(10)))
          )
          byLabel <- records(bookmarks.list(me, asked(None, Words.of(Target.Label("treaty")), Paging.Size(10))))
          byKey <- records(bookmarks.list(me, asked(None, Words.of(Target.Label("hittite2003")), Paging.Size(10))))
          newest <- records(bookmarks.list(me, asked(None, Words.everything, Paging.Size(2))))
        yield (Vector(diplomatic, labelled, span), Vector(sourcesOnly, spans, byTitle, byLabel, byKey, newest))
      result match
        case Right((Vector(diplomatic, labelled, span), lists)) =>
          assertEquals(
            lists,
            Vector(
              Vector(labelled, diplomatic),
              Vector(span),
              Vector(diplomatic),
              Vector(labelled),
              Vector(labelled),
              Vector(span, labelled)
            )
          )
        case Right(other)   => fail(other.toString)
        case Left(problems) => fail(problems.toString)
    }
