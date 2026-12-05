package com.histmersion.domain.personal

import com.histmersion.api.kernel.operation.Requires
import com.histmersion.api.kernel.time.Year as WireYear
import com.histmersion.api.personal.{
  Bookmark as WireBookmark,
  Note as WireNote,
  PersonalOperations,
  Target as WireTarget
}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.kernel.principal.{Principal, User}
import com.histmersion.domain.kernel.problem.{Outcome, Problems}
import com.histmersion.operations.grant.{Authorizer, Grant}
import com.histmersion.util.identity.{Ids, Origin}
import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.Random
import java.util.concurrent.atomic.{AtomicLong, AtomicReference}
import com.histmersion.util.runtime.Live
import munit.FunSuite

final class MarksHandlersSuite extends FunSuite:
  private val person = Principal.Person(Id.v7[User](Instant.EPOCH, Id.Random(high = 1L, low = 2L)))

  private val everyone = new Authorizer.Policy:
    def permits(principal: Principal): Set[Grant.Name] = Set(Grant.PersonalRead.name, Grant.PersonalWrite.name)

  private val readers = new Authorizer.Policy:
    def permits(principal: Principal): Set[Grant.Name] = Set(Grant.PersonalRead.name)

  private def handlers(policy: Authorizer.Policy, limit: Paging.Size): MarksHandlers =
    val clock = Clock.fixed(Instant.parse("2026-12-05T10:15:30Z"), ZoneOffset.UTC)
    val site = BookmarkService.Site(
      clock = clock,
      ids = Ids(clock, Random(17)),
      origin = Id.v7[Origin](Instant.parse("2026-12-05T10:00:00Z"), Id.Random(high = 3L, low = 4L)),
      referables = Referables.none
    )
    val noteSite = NoteService.Site(
      clock = Ticking(Instant.parse("2026-12-05T10:15:30Z")),
      ids = Ids(clock, Random(23)),
      origin = site.origin,
      referables = Referables.none
    )
    MarksHandlers(
      MarksControllers(
        bookmarks = BookmarkService.InMemory(AtomicReference(Map.empty[Id[Bookmark], Bookmark]), site),
        notes = NoteService.InMemory(AtomicReference(Map.empty[Id[Note], Note]), noteSite),
        listLimit = Live.fixed(limit)
      ),
      Authorizer(policy)
    )

  final private class Ticking(start: Instant) extends Clock:
    private val seconds = AtomicLong(0L)
    def getZone: ZoneId = ZoneOffset.UTC
    override def withZone(zone: ZoneId): Clock = this
    def instant(): Instant = start.plusSeconds(seconds.getAndIncrement())

  private def beckman: WireTarget =
    WireTarget(
      kind = WireTarget.Kind.Source,
      id = Some(WireTarget.Key("beckman2003")),
      lat = None,
      lon = None,
      zoom = None,
      from = None,
      to = None,
      view = None
    )

  private def span(from: WireYear, to: WireYear): WireTarget =
    WireTarget(
      kind = WireTarget.Kind.Period,
      id = None,
      lat = None,
      lon = None,
      zoom = None,
      from = Some(from),
      to = Some(to),
      view = None
    )

  private def lateBronze: WireTarget = span(WireYear(-1600L), WireYear(-1200L))

  private def added(handlers: MarksHandlers, target: WireTarget, label: Option[WireBookmark.Label]): WireBookmark =
    handlers
      .answer(PersonalOperations.AddBookmark, WireBookmark.New(target = target, label = label, title = None), person)
      .fold(problems => fail(problems.toString), identity)

  private def listed(
      handlers: MarksHandlers,
      kind: Option[WireTarget.Kind],
      words: Option[WireBookmark.Words],
      limit: Option[WireBookmark.Limit]
  ): Either[Problems, Vector[WireBookmark]] =
    handlers.answer(PersonalOperations.Bookmarks, (kind, words, limit), person)

  private def everything(handlers: MarksHandlers): Either[Problems, Vector[WireBookmark]] =
    listed(handlers, kind = None, words = None, limit = None)

  test("a bookmark added is listed, in master's wire shape, an untitled item named by its key"):
    val marks = handlers(everyone, Paging.Size(200))
    val bookmark = added(marks, beckman, Some(WireBookmark.Label("Hittite")))
    assertEquals(bookmark.target, beckman)
    assertEquals(bookmark.title, WireTarget.Title("beckman2003"))
    assertEquals(bookmark.label, Some(WireBookmark.Label("Hittite")))
    assertEquals(bookmark.createdAt, bookmark.updatedAt)
    assertEquals(everything(marks), Right(Vector(bookmark)))

  test("the list filters by kind and words, and the default page is the configured list limit"):
    val marks = handlers(everyone, Paging.Size(1))
    val source = added(marks, beckman, None)
    val period = added(marks, lateBronze, Some(WireBookmark.Label("Late Bronze")))
    val ten = Some(WireBookmark.Limit(10))
    assertEquals(listed(marks, Some(WireTarget.Kind.Period), None, ten), Right(Vector(period)))
    assertEquals(listed(marks, None, Some(WireBookmark.Words("bronze")), ten), Right(Vector(period)))
    assertEquals(everything(marks).map(_.size), Right(1))
    assertEquals(listed(marks, None, None, ten).map(_.toSet), Right(Set(source, period)))
    assertEquals(period.title, WireTarget.Title("A period"))

  test("a bookmark is relabelled and removed by its id; removed, it is answered as it was and then missing"):
    val marks = handlers(everyone, Paging.Size(200))
    val bookmark = added(marks, beckman, None)
    val relabelled = marks
      .answer(PersonalOperations.EditBookmark, (bookmark.id, WireBookmark.Edit(Some(WireBookmark.Label("x")))), person)
      .fold(problems => fail(problems.toString), identity)
    assertEquals(relabelled.label, Some(WireBookmark.Label("x")))
    assertEquals(marks.answer(PersonalOperations.RemoveBookmark, bookmark.id, person), Right(relabelled))
    val again = marks.answer(PersonalOperations.RemoveBookmark, bookmark.id, person)
    assertEquals(again.left.map(_.toVector.map(_.outcome)), Left(Vector(Outcome.NotFound)))
    assertEquals(everything(marks), Right(Vector.empty))

  test("a target that does not hold together is refused before anything is written"):
    val marks = handlers(everyone, Paging.Size(200))
    val refused = marks.answer(
      PersonalOperations.AddBookmark,
      WireBookmark.New(target = span(WireYear(-1200L), WireYear(-1600L)), label = None, title = None),
      person
    )
    assertEquals(refused.left.map(_.toVector.map(_.outcome)), Left(Vector(Outcome.Usage)))
    assertEquals(everything(marks), Right(Vector.empty))

  test("a reader without personal.write cannot add, and an anonymous request has no marks"):
    val marks = handlers(readers, Paging.Size(200))
    val refused = marks.answer(
      PersonalOperations.AddBookmark,
      WireBookmark.New(target = beckman, label = None, title = None),
      person
    )
    assertEquals(
      refused.left.map(_.toVector),
      Left(Vector(Grant.Problem.NotPermitted(person, Grant.PersonalWrite.name)))
    )
    val anonymous = marks.answer(PersonalOperations.Bookmarks, (None, None, None), Principal.Anonymous)
    assertEquals(anonymous.left.map(_.toVector), Left(Vector(Personal.Problem.Anonymous)))

  private def noted(handlers: MarksHandlers, target: WireTarget, text: WireNote.Text): Either[Problems, WireNote] =
    handlers.answer(PersonalOperations.AddNote, WireNote.New(target = target, text = text, title = None), person)

  test("a note is added, shown and listed by its item, edited on the version read, and removed as it was"):
    val marks = handlers(everyone, Paging.Size(200))
    val note =
      noted(marks, beckman, WireNote.Text("compare with Bryce")).fold(problems => fail(problems.toString), identity)
    assertEquals(
      (note.target, note.title, note.text),
      (beckman, WireTarget.Title("beckman2003"), WireNote.Text("compare with Bryce"))
    )
    assertEquals(marks.answer(PersonalOperations.ShowNote, note.id, person), Right(note))
    val byItem = marks.answer(PersonalOperations.Notes, (None, Some(WireTarget.Key("beckman2003")), None, None), person)
    assertEquals(byItem, Right(Vector(note)))
    val edit = WireNote.Edit(WireNote.Text("compare with Bryce 2005"), Some(note.updatedAt))
    val edited = marks
      .answer(PersonalOperations.EditNote, (note.id, edit), person)
      .fold(problems => fail(problems.toString), identity)
    assertEquals(edited.text, WireNote.Text("compare with Bryce 2005"))
    val stale = marks.answer(PersonalOperations.EditNote, (note.id, edit), person)
    assertEquals(stale.left.map(_.toVector.map(_.outcome)), Left(Vector(Outcome.Conflict)))
    assertEquals(marks.answer(PersonalOperations.RemoveNote, note.id, person), Right(edited))
    val gone = marks.answer(PersonalOperations.ShowNote, note.id, person)
    assertEquals(gone.left.map(_.toVector.map(_.outcome)), Left(Vector(Outcome.NotFound)))

  test("every operation is refused for the permission its wire declaration requires"):
    val owner = handlers(everyone, Paging.Size(200))
    val bookmark = added(owner, beckman, label = None)
    val note = noted(owner, beckman, WireNote.Text("a note")).fold(problems => fail(problems.toString), identity)
    val nobody = handlers(
      new Authorizer.Policy:
        def permits(principal: Principal): Set[Grant.Name] = Set.empty
      ,
      Paging.Size(200)
    )
    def refusedFor[I, O](declared: PersonalOperations[I, O] & Requires[?], input: I): Unit =
      assertEquals(
        nobody.answer(declared, input, person).left.map(_.toVector),
        Left(Vector(Grant.Problem.NotPermitted(person, Grant.Name.lift.rewrapped(declared.permission))))
      )
    refusedFor(PersonalOperations.Bookmarks, (None, None, None))
    refusedFor(PersonalOperations.AddBookmark, WireBookmark.New(target = beckman, label = None, title = None))
    refusedFor(PersonalOperations.EditBookmark, (bookmark.id, WireBookmark.Edit(None)))
    refusedFor(PersonalOperations.RemoveBookmark, bookmark.id)
    refusedFor(PersonalOperations.Notes, (None, None, None, None))
    refusedFor(PersonalOperations.ShowNote, note.id)
    refusedFor(PersonalOperations.AddNote, WireNote.New(target = beckman, text = WireNote.Text("x"), title = None))
    refusedFor(PersonalOperations.EditNote, (note.id, WireNote.Edit(WireNote.Text("y"), None)))
    refusedFor(PersonalOperations.RemoveNote, note.id)

  test("a note on a period is refused as the caller's mistake"):
    val marks = handlers(everyone, Paging.Size(200))
    val refused = noted(marks, lateBronze, WireNote.Text("collapse"))
    assertEquals(refused.left.map(_.toVector.map(_.outcome)), Left(Vector(Outcome.Usage)))
