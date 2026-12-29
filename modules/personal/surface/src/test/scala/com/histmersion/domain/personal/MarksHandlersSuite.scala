package com.histmersion
package domain.personal

import api.kernel.operation.Requires
import api.kernel.time.Year as WireYear
import api.personal.{
  Bookmark as WireBookmark,
  Note as WireNote,
  PersonalOperations,
  ReadMark as WireReadMark,
  ReadOpened as WireReadOpened,
  Seen as WireSeen,
  Target as WireTarget,
  UnreadPage as WireUnreadPage
}
import domain.kernel.entity.Id
import domain.kernel.paging.Paging
import domain.kernel.principal.{Principal, User}
import domain.kernel.problem.{Outcome, Problems}
import kernel.boundary.json.NewtypeJson.given
import operations.grant.{Authorizer, Grant}
import util.database.SharedState
import util.identity.{Ids, Origin, Readable, Readables, Record, Referable, Referables, Reference}
import util.runtime.Live

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import munit.FunSuite

import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.Random
import java.util.concurrent.atomic.AtomicLong

final class MarksHandlersSuite extends FunSuite:
  private val person = Principal.Person(Id.v7[User](Instant.EPOCH, Id.Random(high = 1L, low = 2L)))

  private val everyone = new Authorizer.Policy:
    def permits(principal: Principal): Set[Grant.Name] = Set(Grant.PersonalRead.name, Grant.PersonalWrite.name)

  private val readers = new Authorizer.Policy:
    def permits(principal: Principal): Set[Grant.Name] = Set(Grant.PersonalRead.name)

  private val nobody = new Authorizer.Policy:
    def permits(principal: Principal): Set[Grant.Name] = Set.empty

  private def unread(key: Target.Key, title: Target.Label): Readable.Unread =
    Readable.Unread(
      reference = Reference(Reference.Kind.Source, key, None),
      title = title,
      authors = Vector.empty,
      year = None,
      status = None,
      period = None
    )

  private def time(text: String): Personal.Time = Personal.Time.of(Clock.fixed(Instant.parse(text), ZoneOffset.UTC))

  private def tallies: Seen.Tallies = window =>
    Right(window match
      case Seen.Window.Goals     => Seen.Tally(Seen.Count(3), Some(time("2026-12-04T09:00:00Z")))
      case Seen.Window.Tasks     => Seen.Tally(Seen.Count(5), Some(time("2026-12-06T09:00:00Z")))
      case Seen.Window.Approvals => Seen.Tally(Seen.Count(2), None)
      case Seen.Window.Acquire   => Seen.Tally(Seen.Count(7), Some(time("2026-12-01T09:00:00Z")))
      case Seen.Window.Log       => Seen.Tally(Seen.Count(100), Some(time("2026-12-07T09:00:00Z"))))

  private def handlers(policy: Authorizer.Policy, limit: Paging.Size): MarksHandlers =
    referring(policy, limit, Referables.none)

  private def referring(policy: Authorizer.Policy, limit: Paging.Size, referables: Referables): MarksHandlers =
    val sources = Readable.InMemory(
      Reference.Kind.Source,
      SharedState(
        Vector(
          unread(Target.Key("beckman2003"), Target.Label("Hittite Diplomatic Texts")),
          unread(Target.Key("bryce2005"), Target.Label("The Kingdom of the Hittites"))
        )
      )
    )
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
        bookmarks = BookmarkService.InMemory(SharedState(Map.empty[Id[Bookmark], Bookmark]), site),
        notes = NoteService.InMemory(SharedState(Map.empty[Id[Note], Note]), noteSite),
        reading = ReadingService.InMemory(
          SharedState(Map.empty[(Personal.Owner, Reference.Kind, Target.Key), ReadMark]),
          ReadingService.Site(
            clock = noteSite.clock,
            ids = Ids(clock, Random(29)),
            origin = site.origin,
            referables = referables,
            readables = Readables.of(Vector(sources)).getOrElse(fail("one owner per kind"))
          )
        ),
        seen = SeenService.InMemory(state = SharedState(Map.empty[Seen.Board, Personal.Time]), clock = clock),
        tallies = tallies,
        listLimit = Live.fixed(limit),
        noteLength = Live.fixed(Note.Length(40))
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

  test("a note's text is tidied as written: line ends to LF, trailing blanks dropped; blank or too long, refused"):
    val marks = handlers(everyone, Paging.Size(200))
    val tidied = noted(marks, beckman, WireNote.Text("first\r\nsecond  \r\n\t \n"))
    assertEquals(tidied.map(_.text), Right(WireNote.Text("first\nsecond")))
    val blank = noted(marks, beckman, WireNote.Text(" \r\n\t"))
    assertEquals(blank.left.map(_.toVector), Left(Vector(Note.Problem.Blank)))
    val long = noted(marks, beckman, WireNote.Text("forty-one characters, one more than fits!"))
    assertEquals(long.left.map(_.toVector), Left(Vector(Note.Problem.TooLong(Note.Length(40)))))
    val fits = noted(marks, beckman, WireNote.Text("forty characters exactly, and blanks too    \n"))
    assertEquals(fits.map(_.text), Right(WireNote.Text("forty characters exactly, and blanks too")))
    val note = tidied.fold(problems => fail(problems.toString), identity)
    val edit = WireNote.Edit(WireNote.Text("   "), Some(note.updatedAt))
    assertEquals(
      marks.answer(PersonalOperations.EditNote, (note.id, edit), person).left.map(_.toVector),
      Left(Vector(Note.Problem.Blank))
    )

  test("a note on a period is refused as the caller's mistake"):
    val marks = handlers(everyone, Paging.Size(200))
    val refused = noted(marks, lateBronze, WireNote.Text("collapse"))
    assertEquals(refused.left.map(_.toVector.map(_.outcome)), Left(Vector(Outcome.Usage)))

  test("a source marked read leaves the unread page and is listed as read; opened, it is listed as opened"):
    val marks = handlers(everyone, Paging.Size(200))
    val set = WireReadMark.Set(
      kind = WireTarget.Kind.Source,
      id = WireTarget.Key("beckman2003"),
      read = WireReadMark.Read(literal = true),
      title = None
    )
    val read =
      marks.answer(PersonalOperations.MarkRead, set, person).fold(problems => fail(problems.toString), identity)
    assertEquals(
      (read.id, read.title, read.read),
      (WireTarget.Key("beckman2003"), WireTarget.Title("beckman2003"), WireReadMark.Read(literal = true))
    )
    assert(read.readAt.isDefined)
    val left = marks.answer(PersonalOperations.Unread, (None, None, None), person)
    assertEquals(
      left.map(page => (page.rows.map(_.id), page.total)),
      Right((Vector(WireTarget.Key("bryce2005")), WireUnreadPage.Total(1)))
    )
    assertEquals(left.map(_.rows.map(_.title)), Right(Vector(WireTarget.Title("The Kingdom of the Hittites"))))
    val opened = WireReadOpened(kind = WireTarget.Kind.Source, id = WireTarget.Key("bryce2005"), title = None)
    val seen =
      marks.answer(PersonalOperations.MarkOpened, opened, person).fold(problems => fail(problems.toString), identity)
    assertEquals((seen.read, seen.openedAt.isDefined), (WireReadMark.Read(literal = false), true))
    val listed = marks.answer(PersonalOperations.Reading, (None, Some(WireReadMark.Show.Opened), None), person)
    assertEquals(listed.map(_.map(_.id)), Right(Vector(WireTarget.Key("bryce2005"))))
    assertEquals(
      marks.answer(PersonalOperations.Reading, (None, None, None), person).map(_.map(_.id)),
      Right(Vector(WireTarget.Key("beckman2003")))
    )

  test("a source marked read under a former citekey is listed under its current one, with its title"):
    val sources = Referable.InMemory(Reference.Kind.Source, SharedState(Referable.Records.empty))
    val uid = Id.v7[Record](Instant.parse("2026-12-05T10:00:00Z"), Id.Random(high = 5L, low = 6L))
    sources.put(Target.Key("bryce2005"), Target.Label("The Kingdom of the Hittites"), Some(uid))
    sources.rename(from = Target.Key("bryce2005"), to = Target.Key("bryce2005_kingdom"))
    val marks =
      referring(everyone, Paging.Size(200), Referables.of(Vector(sources)).getOrElse(fail("one owner per kind")))
    val set = WireReadMark.Set(
      kind = WireTarget.Kind.Source,
      id = WireTarget.Key("bryce2005"),
      read = WireReadMark.Read(literal = true),
      title = None
    )
    assertEquals(
      marks.answer(PersonalOperations.MarkRead, set, person).map(mark => (mark.id, mark.title)),
      Right((WireTarget.Key("bryce2005_kingdom"), WireTarget.Title("The Kingdom of the Hittites")))
    )
    assertEquals(
      marks.answer(PersonalOperations.Reading, (None, None, None), person).map(_.map(mark => (mark.id, mark.title))),
      Right(Vector((WireTarget.Key("bryce2005_kingdom"), WireTarget.Title("The Kingdom of the Hittites"))))
    )

  test("every reading operation is refused for the permission its wire declaration requires"):
    val nobody = new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] = Set.empty
    val marks = handlers(nobody, Paging.Size(200))
    def refusedFor[I, O](declared: PersonalOperations[I, O] & Requires[?], input: I): Unit =
      assertEquals(
        marks.answer(declared, input, person).left.map(_.toVector),
        Left(Vector(Grant.Problem.NotPermitted(person, Grant.Name.lift.rewrapped(declared.permission))))
      )
    val set = WireReadMark.Set(
      kind = WireTarget.Kind.Source,
      id = WireTarget.Key("beckman2003"),
      read = WireReadMark.Read(literal = true),
      title = None
    )
    refusedFor(PersonalOperations.Reading, (None, None, None))
    refusedFor(PersonalOperations.MarkRead, set)
    refusedFor(
      PersonalOperations.MarkOpened,
      WireReadOpened(kind = WireTarget.Kind.Source, id = WireTarget.Key("beckman2003"), title = None)
    )
    refusedFor(PersonalOperations.Unread, (None, None, None))

  private def at(text: String): WireSeen.At = readFromString[WireSeen.At](s"\"$text\"")

  test("a board marked seen answers every board, its mark moving only forward, master's replayed steps"):
    val marks = handlers(everyone, Paging.Size(200))
    def marked(mark: WireSeen.Mark): Either[Problems, Vector[WireSeen.Counter]] =
      marks.answer(PersonalOperations.MarkSeen, (WireSeen.Board("tasks"), mark), person).map(_.boards)
    val now = marked(WireSeen.Mark(at = None))
    assertEquals(
      now,
      Right(
        Vector(
          counter(WireSeen.Board("goals"), None, latest = Some("2026-12-04T09:00:00Z"), seen = None, fresh),
          counter(
            tasksBoard,
            Some(WireSeen.Count(5)),
            latest = Some("2026-12-06T09:00:00Z"),
            seen = Some("2026-12-05T10:15:30Z"),
            fresh
          ),
          counter(WireSeen.Board("approvals"), Some(WireSeen.Count(2)), latest = None, seen = None, read),
          counter(
            WireSeen.Board("acquire"),
            Some(WireSeen.Count(7)),
            latest = Some("2026-12-01T09:00:00Z"),
            seen = None,
            fresh
          ),
          counter(WireSeen.Board("log"), None, latest = Some("2026-12-07T09:00:00Z"), seen = None, fresh)
        )
      )
    )
    val older = marked(WireSeen.Mark(at = Some(at("2000-01-01T00:00:00Z"))))
    assertEquals(
      older.map(_.find(_.key == WireSeen.Board("tasks")).flatMap(_.seen)),
      Right(Some(at("2026-12-05T10:15:30Z")))
    )
    val later = marked(WireSeen.Mark(at = Some(at("2026-12-06T08:00:00Z"))))
    assertEquals(
      later.map(_.find(_.key == WireSeen.Board("tasks")).flatMap(_.seen)),
      Right(Some(at("2026-12-06T08:00:00Z")))
    )

  private def tasksBoard: WireSeen.Board = WireSeen.Board("tasks")
  private def fresh: WireSeen.Fresh = WireSeen.Fresh(literal = true)
  private def read: WireSeen.Fresh = WireSeen.Fresh(literal = false)

  private def counter(
      key: WireSeen.Board,
      count: Option[WireSeen.Count],
      latest: Option[String],
      seen: Option[String],
      fresh: WireSeen.Fresh
  ): WireSeen.Counter =
    WireSeen.Counter(key = key, count = count, latest = latest.map(at), seen = seen.map(at), fresh = fresh)

  test("the counters give each board its owner's count and change, and whether it changed since it was seen"):
    val marks = handlers(everyone, Paging.Size(200))
    def tasks: Either[Problems, Option[WireSeen.Counter]] =
      marks.answer(PersonalOperations.Counters, (), person).map(_.boards.find(_.key == WireSeen.Board("tasks")))
    val five = Some(WireSeen.Count(5))
    assertEquals(
      tasks,
      Right(Some(counter(tasksBoard, five, latest = Some("2026-12-06T09:00:00Z"), seen = None, fresh)))
    )
    val _ = marks.answer(
      PersonalOperations.MarkSeen,
      (WireSeen.Board("tasks"), WireSeen.Mark(at = Some(at("2026-12-06T09:00:00Z")))),
      person
    )
    assertEquals(
      tasks,
      Right(
        Some(
          counter(tasksBoard, five, latest = Some("2026-12-06T09:00:00Z"), seen = Some("2026-12-06T09:00:00Z"), read)
        )
      )
    )
    assertEquals(
      handlers(nobody, Paging.Size(200)).answer(PersonalOperations.Counters, (), person).left.map(_.toVector),
      Left(Vector(Grant.Problem.NotPermitted(person, Grant.PersonalRead.name)))
    )

  test("a board the page does not have is refused, and nothing is marked"):
    val marks = handlers(everyone, Paging.Size(200))
    val jobs = marks.answer(PersonalOperations.MarkSeen, (WireSeen.Board("jobs"), WireSeen.Mark(at = None)), person)
    assertEquals(jobs.left.map(_.toVector), Left(Vector(Seen.Problem.UnknownBoard(Seen.Board("jobs")))))
    assertEquals(jobs.left.map(_.toVector.map(_.outcome)), Left(Vector(Outcome.Usage)))
    val goals = marks.answer(PersonalOperations.MarkSeen, (WireSeen.Board("goals"), WireSeen.Mark(at = None)), person)
    assertEquals(goals.map(_.boards.flatMap(_.seen).size), Right(1))

  test("marking a board seen needs personal.write, and an anonymous request marks nothing"):
    val refused =
      handlers(readers, Paging.Size(200))
        .answer(PersonalOperations.MarkSeen, (WireSeen.Board("tasks"), WireSeen.Mark(at = None)), person)
    assertEquals(
      refused.left.map(_.toVector),
      Left(Vector(Grant.Problem.NotPermitted(person, Grant.PersonalWrite.name)))
    )
    val anonymous = handlers(everyone, Paging.Size(200))
      .answer(PersonalOperations.MarkSeen, (WireSeen.Board("tasks"), WireSeen.Mark(at = None)), Principal.Anonymous)
    assertEquals(anonymous.left.map(_.toVector), Left(Vector(Personal.Problem.Anonymous)))

  test("only sources and articles are read; a period is no item"):
    val marks = handlers(everyone, Paging.Size(200))
    val place = WireReadOpened(kind = WireTarget.Kind.Place, id = WireTarget.Key("troy"), title = None)
    assertEquals(
      marks.answer(PersonalOperations.MarkOpened, place, person).left.map(_.toVector),
      Left(Vector(ReadMark.Problem.Unreadable(Reference.Kind.Place)))
    )
    val period = WireReadOpened(kind = WireTarget.Kind.Period, id = WireTarget.Key("x"), title = None)
    assertEquals(
      marks.answer(PersonalOperations.MarkOpened, period, person).left.map(_.toVector),
      Left(Vector(Target.Problem.NotAnItem))
    )
    assertEquals(
      marks.answer(PersonalOperations.Reading, (Some(WireTarget.Kind.Place), None, None), person).left.map(_.toVector),
      Left(Vector(ReadMark.Problem.Unreadable(Reference.Kind.Place)))
    )

  test("the notes of a view or a period are refused as the caller's mistake, as master refused them"):
    val marks = handlers(everyone, Paging.Size(200))
    Vector(WireTarget.Kind.View, WireTarget.Kind.Period).foreach { kind =>
      val refused = marks.answer(PersonalOperations.Notes, (Some(kind), None, None, None), person)
      assertEquals(refused.left.map(_.toVector.map(_.outcome)), Left(Vector(Outcome.Usage)))
    }
