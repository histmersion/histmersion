package com.histmersion.domain.personal

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.geo.{LatLon, Latitude, Longitude}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.util.identity.{Ids, Origin}
import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.Random
import java.util.concurrent.atomic.AtomicLong
import munit.FunSuite

abstract class BookmarkServiceContract extends FunSuite:
  protected def withService[A](site: BookmarkService.Site)(use: BookmarkService => A): A

  final private class Ticking(start: Instant) extends Clock:
    private val seconds = AtomicLong(0L)
    def getZone: ZoneId = ZoneOffset.UTC
    override def withZone(zone: ZoneId): Clock = this
    def instant(): Instant = start.plusSeconds(seconds.getAndIncrement())

  private def service[A](use: BookmarkService => A): A =
    val clock = Ticking(Instant.parse("2026-12-04T10:15:30.123456Z"))
    val origin = Id.v7[Origin](Instant.parse("2026-12-04T10:00:00Z"), Id.Random(high = 1L, low = 2L))
    withService(BookmarkService.Site(clock = clock, ids = Ids(clock, Random(17)), origin = origin))(use)

  private def refusals[A](result: Either[Problems, A]): Vector[Bookmark.Problem] =
    result.left.toOption.map(_.toVector).getOrElse(Vector.empty).collect { case problem: Bookmark.Problem =>
      problem
    }

  private val me = Personal.Owner("local")
  private val someoneElse = Personal.Owner("guest")
  private val web = Creator.Manual(Creator.Part.Known(Creator.Surface.Web))

  private def hittites: Target = Target.Item(Target.Kind.Source, Target.Key("hittite2003"), None)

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
      val listed = bookmarks.list(me)
      assertEquals(listed, first.flatMap(one => second.map(two => Vector(two, one))))
      assertEquals(first.map(_.label), Right(Some(Bookmark.Label("read first"))))
      assertEquals(first.map(_.creator), Right(web))
      assertEquals(bookmarks.list(someoneElse), Right(Vector.empty))
    }

  test("every target shape is kept as added"):
    service { bookmarks =>
      val targets = Vector[Target](
        hittites,
        Target.Item(Target.Kind.Picture, Target.Key("p7"), None),
        Target.Point(troy, Some(Target.Zoom(7.5)), Some(bronzeAge)),
        Target.Point(troy, None, None),
        Target.View(state = Some(Target.State("layers=sites")), at = Some(troy), zoom = None, period = None),
        Target.View(state = None, at = None, zoom = None, period = Some(bronzeAge)),
        Target.Span(bronzeAge)
      )
      val kept = targets.map(target => bookmarks.add(me, added(target), web).map(_.target))
      assertEquals(kept, targets.map(Right(_)))
      assertEquals(bookmarks.list(me).map(_.map(_.target).toSet), Right(targets.toSet))
    }

  test("an item is bookmarked once: adding it again answers the bookmark it has"):
    service { bookmarks =>
      val first = bookmarks.add(me, added(hittites), web)
      val again = bookmarks.add(me, added(hittites), web)
      assertEquals(again, first)
      assertEquals(bookmarks.list(me).map(_.length), Right(1))
      val theirs = bookmarks.add(someoneElse, added(hittites), web)
      assertNotEquals(theirs.map(_.id), first.map(_.id))
    }

  test("a relabelled bookmark keeps its target and is updated later"):
    service { bookmarks =>
      val result =
        for
          first <- bookmarks.add(me, added(hittites), web)
          relabelled <- bookmarks.relabel(me, first.id, Some(Bookmark.Label("cited in troy")))
          listed <- bookmarks.list(me)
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
      assertEquals(bookmarks.list(me), Right(Vector(first)))
    }

  test("a removed bookmark is no longer listed, removed once, and its item can be bookmarked anew"):
    service { bookmarks =>
      val first = bookmarks.add(me, added(hittites), web).getOrElse(fail("added"))
      assertEquals(bookmarks.remove(me, first.id), Right(()))
      assertEquals(bookmarks.list(me), Right(Vector.empty))
      assertEquals(refusals(bookmarks.remove(me, first.id)), Vector(Bookmark.Problem.Missing(first.id)))
      assertEquals(refusals(bookmarks.relabel(me, first.id, None)), Vector(Bookmark.Problem.Missing(first.id)))
      val anew = bookmarks.add(me, added(hittites), web)
      assertNotEquals(anew.map(_.id), Right(first.id))
      assertEquals(bookmarks.list(me).map(_.map(_.id)), anew.map(bookmark => Vector(bookmark.id)))
    }
