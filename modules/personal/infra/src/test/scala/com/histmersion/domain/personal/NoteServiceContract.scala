package com.histmersion
package domain.personal

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.geo.{Latitude, LatLon, Longitude}
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.principal.Principal
import domain.kernel.principal.User
import domain.kernel.problem.Problems
import domain.kernel.time.{Period, Year}
import kernel.Words
import util.database.{SharedState, TestDatabase}
import util.identity.{Ids, Origin, Record, Referable, Referables, Reference}

import munit.FunSuite

import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.Random
import java.util.concurrent.atomic.AtomicLong

abstract class NoteServiceContract extends FunSuite:
  protected def withService[A](site: NoteService.Site)(use: NoteService => A): A

  final private class Ticking(start: Instant) extends Clock:
    private val seconds = AtomicLong(0L)
    def getZone: ZoneId = ZoneOffset.UTC
    override def withZone(zone: ZoneId): Clock = this
    def instant(): Instant = start.plusSeconds(seconds.getAndIncrement())

  private def referring[A](use: (NoteService, Referable.InMemory) => A): A =
    val clock = Ticking(Instant.parse("2026-12-04T10:15:30.123456Z"))
    val origin = Id.v7[Origin](Instant.parse("2026-12-04T10:00:00Z"), Id.Random(high = 1L, low = 2L))
    val articles = Referable.InMemory(Reference.Kind.Article, SharedState(Referable.Records.empty))
    val referables = Referables.of(Vector(articles)).getOrElse(fail("one owner per kind"))
    withService(
      NoteService.Site(clock = clock, ids = Ids(clock, Random(23)), origin = origin, referables = referables)
    )(notes => use(notes, articles))

  private def service[A](use: NoteService => A): A = referring((notes, _) => use(notes))

  private def records(listed: Either[Problems, Vector[Listed[Note]]]): Either[Problems, Vector[Note]] =
    listed.map(_.map(_.record))

  private def refusals[A](result: Either[Problems, A]): Vector[Note.Problem] =
    result.left.toOption.map(_.toVector).getOrElse(Vector.empty).collect { case problem: Note.Problem => problem }

  private def asked(
      shape: Option[Target.Shape],
      item: Option[Target.Key],
      words: Words,
      size: Paging.Size
  ): NoteService.Asked =
    NoteService.Asked(shape = shape, item = item, words = words, size = size)

  private def all: NoteService.Asked = asked(None, None, Words.everything, Paging.Size(1000))

  private val me = Personal.Owner.Local
  private val someoneElse =
    Personal.Owner.Person(Id.v7[User](Instant.parse("2026-12-04T08:00:00Z"), Id.Random(high = 3L, low = 4L)))
  private val cli = Creator.Manual(Creator.Part.Known(Creator.Surface.Cli))

  private def troyArticle: Target = Target.Item(Reference.Kind.Article, Target.Key("troy"), None)

  private def bronzeAge: Period = Period.from(start = Year(-3300L), end = Year(-1200L)).getOrElse(fail("a period"))

  private def troy: LatLon = LatLon(Latitude(39.96), Longitude(26.24))

  private def added(target: Target, body: Note.Body): NoteService.Added =
    NoteService.Added(target = target, body = body, shown = None)

  test("new notes use the restored origin and existing notes keep theirs"):
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    service { notes =>
      val first =
        notes.add(me, added(troyArticle, Note.Body("before")), cli).fold(problems => fail(problems.toString), identity)
      val restored = Id.v7[Origin](Instant.EPOCH, Id.Random(high = 19L, low = 20L))
      assertEquals(TestDatabase.quiet(notes.restored(restored)), Right(()))
      assertEquals(notes.add(me, added(troyArticle, Note.Body("after")), cli).map(_.origin), Right(restored))
      assert(records(notes.list(me, all)).exists(_.contains(first)))
    }

  test("a note added is listed, the latest edited first, with what it was added with"):
    service { notes =>
      val first = notes.add(me, added(troyArticle, Note.Body("compare with Korfmann")), cli)
      val second = notes.add(me, added(Target.Point(troy, None, Some(bronzeAge)), Note.Body("the citadel")), cli)
      assertEquals(records(notes.list(me, all)), first.flatMap(one => second.map(two => Vector(two, one))))
      assertEquals(first.map(_.body), Right(Note.Body("compare with Korfmann")))
      assertEquals(first.map(_.creator), Right(cli))
      assertEquals(records(notes.list(someoneElse, all)), Right(Vector.empty))
    }

  test("a note is attached to an item or a point, never to a view or a period"):
    service { notes =>
      val view = Target.View(state = None, at = Some(troy), zoom = None, period = None)
      val span = Target.Span(bronzeAge)
      assertEquals(
        refusals(notes.add(me, added(view, Note.Body("v")), cli)),
        Vector(Note.Problem.Unattached(Target.Shape.View))
      )
      assertEquals(
        refusals(notes.add(me, added(span, Note.Body("s")), cli)),
        Vector(Note.Problem.Unattached(Target.Shape.Span))
      )
      assertEquals(records(notes.list(me, all)), Right(Vector.empty))
    }

  test("the notes of a view or a period are refused, as no note is left on one"):
    service { notes =>
      val _ = notes.add(me, added(troyArticle, Note.Body("compare with Korfmann")), cli)
      def shaped(shape: Target.Shape): NoteService.Asked = asked(Some(shape), None, Words.everything, Paging.Size(10))
      assertEquals(
        refusals(notes.list(me, shaped(Target.Shape.View))),
        Vector(Note.Problem.Unattached(Target.Shape.View))
      )
      assertEquals(
        refusals(notes.list(me, shaped(Target.Shape.Span))),
        Vector(Note.Problem.Unattached(Target.Shape.Span))
      )
      assertEquals(records(notes.list(me, shaped(Target.Shape.Point))), Right(Vector.empty))
      assertEquals(records(notes.list(me, shaped(Target.Shape.Item(Reference.Kind.Article)))).map(_.size), Right(1))
    }

  test("a note on an item its domain knows keeps the uid, and is listed as the item now is"):
    referring { (notes, articles) =>
      val uid = Id.v7[Record](Instant.parse("2026-12-04T09:00:00Z"), Id.Random(high = 7L, low = 1L))
      articles.put(Target.Key("troy"), Target.Label("Troy VI and VIIa"), Some(uid))
      val removed = Referable.Removed.of(Clock.fixed(Instant.parse("2026-12-04T12:00:00Z"), ZoneOffset.UTC))
      val result =
        for
          note <- notes.add(me, added(troyArticle, Note.Body("compare Korfmann")), cli)
          _ = articles.delete(Target.Key("troy"), removed)
          listed <- notes.list(me, all)
        yield (note, listed)
      result match
        case Right((note, listed)) =>
          assertEquals(note.target, Target.Item(Reference.Kind.Article, Target.Key("troy"), Some(uid)))
          assertEquals(
            listed.map(_.shown),
            Vector(Listed.Shown(note.target, None, Referable.State.Deleted(removed)))
          )
        case Left(problems) => fail(problems.toString)
    }

  test("an edit made on the note as read replaces its body; one made on an older read is refused"):
    service { notes =>
      val first = notes.add(me, added(troyArticle, Note.Body("draft")), cli).getOrElse(fail("added"))
      val edited = notes.edit(me, NoteService.Edited(first.id, Note.Body("second thoughts"), Some(first.updated)))
      edited match
        case Right(note) =>
          assertEquals(note.body, Note.Body("second thoughts"))
          assertEquals(note.target, first.target)
          assert(Ordering[Personal.Time].gt(note.updated, first.updated))
          val stale = notes.edit(me, NoteService.Edited(first.id, Note.Body("lost"), Some(first.updated)))
          assertEquals(refusals(stale), Vector(Note.Problem.Changed(first.id, note.updated)))
          assertEquals(records(notes.list(me, all)), Right(Vector(note)))
        case Left(problems) => fail(problems.toString)
    }

  test("an edit that names no read replaces the body as it is now"):
    service { notes =>
      val first = notes.add(me, added(troyArticle, Note.Body("draft")), cli).getOrElse(fail("added"))
      val once = notes.edit(me, NoteService.Edited(first.id, Note.Body("once"), None))
      val twice = notes.edit(me, NoteService.Edited(first.id, Note.Body("twice"), None))
      assertEquals(once.map(_.body), Right(Note.Body("once")))
      assertEquals(twice.map(_.body), Right(Note.Body("twice")))
      assertEquals(records(notes.list(me, all)).map(_.map(_.body)), Right(Vector(Note.Body("twice"))))
    }

  test("a note is found by its id as it is listed, and only by its owner"):
    service { notes =>
      val first = notes.add(me, added(troyArticle, Note.Body("found")), cli).getOrElse(fail("added"))
      assertEquals(notes.find(me, first.id).map(_.record), Right(first))
      assertEquals(notes.find(me, first.id), notes.list(me, all).map(_.head))
      assertEquals(refusals(notes.find(someoneElse, first.id)), Vector(Note.Problem.Missing(first.id)))
    }

  test("a note that is not the owner's, or removed, is missing"):
    service { notes =>
      val first = notes.add(me, added(troyArticle, Note.Body("mine")), cli).getOrElse(fail("added"))
      val theirs = NoteService.Edited(first.id, Note.Body("theirs"), Some(first.updated))
      assertEquals(refusals(notes.edit(someoneElse, theirs)), Vector(Note.Problem.Missing(first.id)))
      assertEquals(refusals(notes.remove(someoneElse, first.id)), Vector(Note.Problem.Missing(first.id)))
      assertEquals(notes.remove(me, first.id), Right(first))
      assertEquals(records(notes.list(me, all)), Right(Vector.empty))
      assertEquals(refusals(notes.remove(me, first.id)), Vector(Note.Problem.Missing(first.id)))
      assertEquals(refusals(notes.find(me, first.id)), Vector(Note.Problem.Missing(first.id)))
      assertEquals(refusals(notes.edit(me, theirs)), Vector(Note.Problem.Missing(first.id)))
    }

  test("a list keeps one shape, one item by its key now or then, the words its text or title holds, and its size"):
    referring { (notes, articles) =>
      articles.put(Target.Key("troy"), Target.Label("Troy VIIa"), None)
      val result =
        for
          onTroy <- notes.add(me, added(troyArticle, Note.Body("compare with Korfmann")), cli)
          onPoint <- notes.add(me, added(Target.Point(troy, None, Some(bronzeAge)), Note.Body("the citadel")), cli)
          _ = articles.rename(from = Target.Key("troy"), to = Target.Key("troy-viia"))
          points <- records(notes.list(me, asked(Some(Target.Shape.Point), None, Words.everything, Paging.Size(10))))
          now <- records(notes.list(me, asked(None, Some(Target.Key("troy-viia")), Words.everything, Paging.Size(10))))
          before <- records(notes.list(me, asked(None, Some(Target.Key("troy")), Words.everything, Paging.Size(10))))
          byBody <- records(notes.list(me, asked(None, None, Words.of(Note.Body("KORFMANN")), Paging.Size(10))))
          byTitle <- records(notes.list(me, asked(None, None, Words.of(Note.Body("viia")), Paging.Size(10))))
          latest <- records(notes.list(me, asked(None, None, Words.everything, Paging.Size(1))))
        yield (Vector(onTroy, onPoint), Vector(points, now, before, byBody, byTitle, latest))
      result match
        case Right((Vector(onTroy, onPoint), lists)) =>
          assertEquals(
            lists,
            Vector(
              Vector(onPoint),
              Vector(onTroy),
              Vector(onTroy),
              Vector(onTroy),
              Vector(onTroy),
              Vector(onPoint)
            )
          )
        case Right(other)   => fail(other.toString)
        case Left(problems) => fail(problems.toString)
    }
