package com.histmersion
package domain.personal

import api.kernel.time.Year as WireYear
import api.personal.{
  Bookmark as WireBookmark,
  Note as WireNote,
  ReadMark as WireReadMark,
  ReadOpened as WireReadOpened,
  Seen as WireSeen,
  Target as WireTarget,
  UnreadPage as WireUnreadPage
}
import domain.kernel.entity.Id
import domain.kernel.geo.{Latitude, Longitude}
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.{Newtype, Refusal, Words}
import operations.registry.{Caller, RequestedCreator}
import util.identity.{Readable, Reference}
import util.nonempty.NonEmptyVector
import util.runtime.Live

final class MarksControllers(
    bookmarks: BookmarkService,
    notes: NoteService,
    reading: ReadingService,
    seen: SeenService,
    tallies: Seen.Tallies,
    listLimit: Live[Paging.Size],
    noteLength: Live[Note.Length]
):
  import MarksControllers.*

  def markSeen(board: WireSeen.Board, mark: WireSeen.Mark)(using
      granted: Granted.PersonalWrite
  ): Either[Problems, WireSeen.Counters] =
    for
      _ <- Personal.Owner.of(granted.principal)
      window <- Seen.Window.of(Seen.Board.lift.carried(board))
      _ <- seen.mark(window.board, mark.at.map(Personal.Time.lift.carried(_)))
      counted <- boards
    yield counted

  def counters(using granted: Granted.PersonalRead): Either[Problems, WireSeen.Counters] =
    Personal.Owner.of(granted.principal).flatMap(_ => boards)

  private def boards: Either[Problems, WireSeen.Counters] =
    for
      marks <- seen.marks()
      counted <- Seen.counted(marks, tallies)
    yield WireSeen.Counters(counted.map(counter))

  def reading(
      kind: Option[WireTarget.Kind],
      show: Option[WireReadMark.Show],
      limit: Option[WireReadMark.Limit]
  )(using granted: Granted.PersonalRead): Either[Problems, Vector[WireReadMark]] =
    for
      owner <- Personal.Owner.of(granted.principal)
      itemKind <- kind.fold[Either[Problems, Option[Reference.Kind]]](Right(None))(asked => item(asked).map(Some(_)))
      asked = ReadingService.Asked(
        kind = itemKind,
        show = show.fold(ReadMark.Show.Read)(shown),
        size = Paging.Asked.size(limit.map(Paging.Asked.lift.carried(_)), listLimit.current)
      )
      marks <- reading.marks(owner, asked)
    yield marks.map(wire)

  def markRead(set: WireReadMark.Set)(using granted: Granted.PersonalWrite): Either[Problems, WireReadMark] =
    val change = if set.read == WireReadMark.Read(literal = true) then ReadMark.Change.Read else ReadMark.Change.Unread
    marked(set.kind, set.id, set.title, change)

  def markOpened(opened: WireReadOpened)(using granted: Granted.PersonalWrite): Either[Problems, WireReadMark] =
    marked(opened.kind, opened.id, opened.title, ReadMark.Change.Opened)

  private def marked(
      kind: WireTarget.Kind,
      key: WireTarget.Key,
      title: Option[WireTarget.Title],
      change: ReadMark.Change
  )(using granted: Granted.PersonalWrite): Either[Problems, WireReadMark] =
    for
      owner <- Personal.Owner.of(granted.principal)
      itemKind <- item(kind)
      asked = ReadingService.Marked(
        item = Target.Item(itemKind, Target.Key.lift.carried(key), None),
        change = change,
        shown = title.map(Target.Label.lift.carried(_))
      )
      mark <- reading.mark(owner, asked)
    yield wire(mark)

  def unread(
      kind: Option[WireTarget.Kind],
      limit: Option[WireReadMark.Limit],
      offset: Option[WireUnreadPage.Offset]
  )(using granted: Granted.PersonalRead): Either[Problems, WireUnreadPage] =
    val page = Paging(
      size = Paging.Asked.size(limit.map(Paging.Asked.lift.carried(_)), listLimit.current),
      from = offset.flatMap(Paging.Offset.lift.parsed(_).toOption).getOrElse(Paging.Offset(0))
    )
    for
      owner <- Personal.Owner.of(granted.principal)
      itemKind <- kind.fold[Either[Problems, Reference.Kind]](Right(Reference.Kind.Source))(item)
      paged <- reading.unread(owner, itemKind, page)
    yield WireUnreadPage(
      rows = paged.items.map(row),
      total = WireUnreadPage.Total.lift.carried(paged.total),
      offset = WireUnreadPage.Offset.lift.carried(page.from)
    )

  def notes(
      kind: Option[WireTarget.Kind],
      item: Option[WireTarget.Key],
      words: Option[WireNote.Words],
      limit: Option[WireNote.Limit]
  )(using granted: Granted.PersonalRead): Either[Problems, Vector[WireNote]] =
    val asked = NoteService.Asked(
      shape = kind.map(shape),
      item = item.map(Target.Key.lift.carried(_)),
      words = words.fold(Words.everything)(Words.of(_)),
      size = Paging.Asked.size(limit.map(Paging.Asked.lift.carried(_)), listLimit.current)
    )
    Personal.Owner
      .of(granted.principal)
      .flatMap(owner => notes.list(owner, asked))
      .map(_.map(listed => wire(listed.record, listed.shown.target, listed.shown.title)))

  def showNote(id: WireNote.Id)(using granted: Granted.PersonalRead): Either[Problems, WireNote] =
    Personal.Owner
      .of(granted.principal)
      .flatMap(owner => notes.find(owner, Id.lift[Note].carried(id)))
      .map(listed => wire(listed.record, listed.shown.target, listed.shown.title))

  def addNote(request: WireNote.New, caller: Caller)(using granted: Granted.PersonalWrite): Either[Problems, WireNote] =
    for
      owner <- Personal.Owner.of(granted.principal)
      target <- target(request.target)
      body <- Note.Written.lift.carried(request.text).tidied(noteLength.current)
      added = NoteService.Added(target = target, body = body, shown = request.title.map(Target.Label.lift.carried(_)))
      creator <- RequestedCreator.of(caller)
      note <- notes.add(owner, added, creator)
    yield wire(note, note.target, note.shown)

  def editNote(id: WireNote.Id, edit: WireNote.Edit)(using granted: Granted.PersonalWrite): Either[Problems, WireNote] =
    for
      owner <- Personal.Owner.of(granted.principal)
      body <- Note.Written.lift.carried(edit.text).tidied(noteLength.current)
      edited = NoteService.Edited(
        note = Id.lift[Note].carried(id),
        body = body,
        read = edit.ifUpdatedAt.map(Personal.Time.lift.carried(_))
      )
      note <- notes.edit(owner, edited)
    yield wire(note, note.target, note.shown)

  def removeNote(id: WireNote.Id)(using granted: Granted.PersonalWrite): Either[Problems, WireNote] =
    Personal.Owner
      .of(granted.principal)
      .flatMap(owner => notes.remove(owner, Id.lift[Note].carried(id)))
      .map(note => wire(note, note.target, note.shown))

  def bookmarks(
      kind: Option[WireTarget.Kind],
      words: Option[WireBookmark.Words],
      limit: Option[WireBookmark.Limit]
  )(using granted: Granted.PersonalRead): Either[Problems, Vector[WireBookmark]] =
    val asked = BookmarkService.Asked(
      shape = kind.map(shape),
      words = words.fold(Words.everything)(Words.of(_)),
      size = Paging.Asked.size(limit.map(Paging.Asked.lift.carried(_)), listLimit.current)
    )
    Personal.Owner
      .of(granted.principal)
      .flatMap(owner => bookmarks.list(owner, asked))
      .map(_.map(listed => wire(listed.record, listed.shown.target, listed.shown.title)))

  def addBookmark(request: WireBookmark.New, caller: Caller)(using
      granted: Granted.PersonalWrite
  ): Either[Problems, WireBookmark] =
    for
      owner <- Personal.Owner.of(granted.principal)
      target <- target(request.target)
      added = BookmarkService.Added(
        target = target,
        label = request.label.map(Bookmark.Label.lift.carried(_)),
        shown = request.title.map(Target.Label.lift.carried(_))
      )
      creator <- RequestedCreator.of(caller)
      bookmark <- bookmarks.addListed(owner, added, creator)
    yield wire(bookmark.record, bookmark.shown.target, bookmark.shown.title)

  def editBookmark(id: WireBookmark.Id, edit: WireBookmark.Edit)(using
      granted: Granted.PersonalWrite
  ): Either[Problems, WireBookmark] =
    Personal.Owner
      .of(granted.principal)
      .flatMap(owner =>
        bookmarks.relabel(owner, Id.lift[Bookmark].carried(id), edit.label.map(Bookmark.Label.lift.carried(_)))
      )
      .map(bookmark => wire(bookmark, bookmark.target, bookmark.shown))

  def removeBookmark(id: WireBookmark.Id)(using granted: Granted.PersonalWrite): Either[Problems, WireBookmark] =
    Personal.Owner
      .of(granted.principal)
      .flatMap(owner => bookmarks.remove(owner, Id.lift[Bookmark].carried(id)))
      .map(bookmark => wire(bookmark, bookmark.target, bookmark.shown))

object MarksControllers:
  private def counter(counted: Seen.Counter): WireSeen.Counter =
    WireSeen.Counter(
      key = WireSeen.Board.lift.carried(counted.window.board),
      count = counted.count.map(WireSeen.Count.lift.carried(_)),
      latest = counted.latest.map(WireSeen.At.lift.carried(_)),
      seen = counted.seen.map(WireSeen.At.lift.carried(_)),
      fresh = counted.freshness match
        case Seen.Freshness.Fresh => WireSeen.Fresh(literal = true)
        case Seen.Freshness.Read  => WireSeen.Fresh(literal = false)
    )

  def shape(kind: WireTarget.Kind): Target.Shape = kind match
    case WireTarget.Kind.Source  => Target.Shape.Item(Reference.Kind.Source)
    case WireTarget.Kind.Article => Target.Shape.Item(Reference.Kind.Article)
    case WireTarget.Kind.Event   => Target.Shape.Item(Reference.Kind.Event)
    case WireTarget.Kind.Place   => Target.Shape.Item(Reference.Kind.Place)
    case WireTarget.Kind.Picture => Target.Shape.Item(Reference.Kind.Picture)
    case WireTarget.Kind.Goal    => Target.Shape.Item(Reference.Kind.Goal)
    case WireTarget.Kind.View    => Target.Shape.View
    case WireTarget.Kind.Point   => Target.Shape.Point
    case WireTarget.Kind.Period  => Target.Shape.Span

  private def kind(kind: Reference.Kind): WireTarget.Kind = kind match
    case Reference.Kind.Source  => WireTarget.Kind.Source
    case Reference.Kind.Article => WireTarget.Kind.Article
    case Reference.Kind.Event   => WireTarget.Kind.Event
    case Reference.Kind.Place   => WireTarget.Kind.Place
    case Reference.Kind.Picture => WireTarget.Kind.Picture
    case Reference.Kind.Goal    => WireTarget.Kind.Goal

  def target(wire: WireTarget): Either[Problems, Target] =
    for
      latitude <- parsed[Latitude, WireTarget.Latitude, Double](wire.lat)
      longitude <- parsed[Longitude, WireTarget.Longitude, Double](wire.lon)
      zoom <- parsed[Target.Zoom, WireTarget.Zoom, Double](wire.zoom)
      start <- parsed[Year, WireYear, Long](wire.from)
      end <- parsed[Year, WireYear, Long](wire.to)
      target <- Target.of(
        Target.Parts(
          shape = shape(wire.kind),
          key = wire.id.map(Target.Key.lift.carried(_)),
          latitude = latitude,
          longitude = longitude,
          zoom = zoom,
          start = start,
          end = end,
          state = wire.view.map(Target.State.lift.carried(_))
        )
      )
    yield target

  private def parsed[T, F, A](value: Option[F])(using
      domain: Newtype.Lift[T, A, ?],
      outside: Newtype.Lift[F, A, ?]
  ): Either[Problems, Option[T]] =
    value match
      case None       => Right(None)
      case Some(read) => domain.parsed(read).map(Some(_)).left.map(refused)

  private def refused[T](refusal: Refusal[T]): Problems =
    NonEmptyVector.one(Target.Problem.OutOfRange(refusal.newtype))

  def wire(bookmark: Bookmark, shownTarget: Target, title: Option[Target.Label]): WireBookmark =
    WireBookmark(
      id = WireBookmark.Id.lift.carried(bookmark.id),
      target = wired(shownTarget),
      title = title.fold(untitled(shownTarget))(WireTarget.Title.lift.carried(_)),
      label = bookmark.label.map(WireBookmark.Label.lift.carried(_)),
      createdAt = WireBookmark.At.lift.carried(bookmark.created),
      updatedAt = WireBookmark.At.lift.carried(bookmark.updated)
    )

  private def item(wireKind: WireTarget.Kind): Either[Problems, Reference.Kind] = shape(wireKind) match
    case Target.Shape.Item(itemKind)                                => Right(itemKind)
    case Target.Shape.Point | Target.Shape.View | Target.Shape.Span =>
      Left(NonEmptyVector.one(Target.Problem.NotAnItem))

  private def shown(show: WireReadMark.Show): ReadMark.Show = show match
    case WireReadMark.Show.Read   => ReadMark.Show.Read
    case WireReadMark.Show.Opened => ReadMark.Show.Opened
    case WireReadMark.Show.All    => ReadMark.Show.All

  def wire(listed: Listed[ReadMark]): WireReadMark =
    val mark = listed.record
    val shown = Target.item(listed.shown.target).getOrElse(mark.item)
    WireReadMark(
      kind = kind(shown.kind),
      id = WireTarget.Key.lift.carried(shown.key),
      title = listed.shown.title.fold(WireTarget.Title.lift.carried(shown.key))(WireTarget.Title.lift.carried(_)),
      read = if mark.read.isDefined then WireReadMark.Read(literal = true) else WireReadMark.Read(literal = false),
      readAt = mark.read.map(WireReadMark.At.lift.carried(_)),
      openedAt = mark.opened.map(WireReadMark.At.lift.carried(_))
    )

  private def row(unread: Readable.Unread): WireUnreadPage.Row =
    WireUnreadPage.Row(
      kind = kind(unread.reference.kind),
      id = WireTarget.Key.lift.carried(unread.reference.key),
      title = WireTarget.Title.lift.carried(unread.title),
      authors = unread.authors.map(WireUnreadPage.Author.lift.carried(_)),
      year = unread.year.map(WireYear.lift.carried(_)),
      status = unread.status.map(WireUnreadPage.Status.lift.carried(_)),
      periodStart = unread.period.map(spanned => WireYear.lift.carried(spanned.start)),
      periodEnd = unread.period.map(spanned => WireYear.lift.carried(spanned.end))
    )

  def wire(note: Note, shownTarget: Target, title: Option[Target.Label]): WireNote =
    WireNote(
      id = WireNote.Id.lift.carried(note.id),
      target = wired(shownTarget),
      text = WireNote.Text.lift.carried(note.body),
      title = title.fold(untitled(shownTarget))(WireTarget.Title.lift.carried(_)),
      createdAt = WireNote.At.lift.carried(note.created),
      updatedAt = WireNote.At.lift.carried(note.updated)
    )

  private def untitled(target: Target): WireTarget.Title = target match
    case Target.Item(_, key, _)  => WireTarget.Title.lift.carried(key)
    case Target.Point(_, _, _)   => WireTarget.Title("A place on the map")
    case Target.View(_, _, _, _) => WireTarget.Title("A map view")
    case Target.Span(_)          => WireTarget.Title("A period")

  def wired(target: Target): WireTarget = target match
    case Target.Item(itemKind, key, _) =>
      WireTarget(
        kind = kind(itemKind),
        id = Some(WireTarget.Key.lift.carried(key)),
        lat = None,
        lon = None,
        zoom = None,
        from = None,
        to = None,
        view = None
      )
    case Target.Point(at, zoom, period) =>
      WireTarget(
        kind = WireTarget.Kind.Point,
        id = None,
        lat = Some(WireTarget.Latitude.lift.carried(at.latitude)),
        lon = Some(WireTarget.Longitude.lift.carried(at.longitude)),
        zoom = zoom.map(WireTarget.Zoom.lift.carried(_)),
        from = period.map(spanned => WireYear.lift.carried(spanned.start)),
        to = period.map(spanned => WireYear.lift.carried(spanned.end)),
        view = None
      )
    case Target.View(state, at, zoom, period) =>
      WireTarget(
        kind = WireTarget.Kind.View,
        id = None,
        lat = at.map(place => WireTarget.Latitude.lift.carried(place.latitude)),
        lon = at.map(place => WireTarget.Longitude.lift.carried(place.longitude)),
        zoom = zoom.map(WireTarget.Zoom.lift.carried(_)),
        from = period.map(spanned => WireYear.lift.carried(spanned.start)),
        to = period.map(spanned => WireYear.lift.carried(spanned.end)),
        view = state.map(WireTarget.State.lift.carried(_))
      )
    case Target.Span(period) =>
      WireTarget(
        kind = WireTarget.Kind.Period,
        id = None,
        lat = None,
        lon = None,
        zoom = None,
        from = Some(WireYear.lift.carried(period.start)),
        to = Some(WireYear.lift.carried(period.end)),
        view = None
      )
