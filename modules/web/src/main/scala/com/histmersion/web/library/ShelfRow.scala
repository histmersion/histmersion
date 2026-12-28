package com.histmersion
package web.library

import api.kernel.time.Year
import api.personal.{Bookmark, Note, ReadMark, Target, UnreadPage}

import java.util.Locale

final case class ShelfRow(
    target: Target,
    name: String,
    kind: String,
    line: String,
    when: String,
    unread: Boolean
)

object ShelfRow:
  def kindLabel(kind: Target.Kind): String = kind match
    case Target.Kind.Source  => "Source"
    case Target.Kind.Article => "Article"
    case Target.Kind.Event   => "Event"
    case Target.Kind.Place   => "Place"
    case Target.Kind.Picture => "Picture"
    case Target.Kind.Goal    => "Goal"
    case Target.Kind.View    => "View of the map"
    case Target.Kind.Point   => "Point on the map"
    case Target.Kind.Period  => "Period"

  def readable(kind: Target.Kind): Boolean = kind match
    case Target.Kind.Source | Target.Kind.Article => true
    case Target.Kind.Event | Target.Kind.Place | Target.Kind.Picture | Target.Kind.Goal | Target.Kind.View |
        Target.Kind.Point | Target.Kind.Period =>
      false

  def day(instant: String): String = instant.takeWhile(_ != 'T')

  def excerpt(text: String, limit: Int): String =
    text.linesIterator
      .map(_.trim)
      .find(_.nonEmpty)
      .map(_.replaceAll("""^#+\s*""", ""))
      .fold("")(line => if line.length <= limit then line else line.take(limit).trim + "…")

  def of(bookmark: Bookmark, unread: Boolean): ShelfRow =
    val title = LibraryPage.written(bookmark.title)
    val name = bookmark.label.fold(title)(LibraryPage.written(_))
    ShelfRow(
      target = bookmark.target,
      name = name,
      kind = kindLabel(bookmark.target.kind),
      line = if name != title then title else "",
      when = s"saved ${day(LibraryPage.written(bookmark.createdAt))}",
      unread = readable(bookmark.target.kind) && unread
    )

  def of(note: Note, unread: Boolean): ShelfRow =
    ShelfRow(
      target = note.target,
      name = LibraryPage.written(note.title),
      kind = s"Note on a ${kindLabel(note.target.kind).toLowerCase(Locale.ROOT)}",
      line = excerpt(LibraryPage.written(note.text), limit = 160),
      when = s"changed ${day(LibraryPage.written(note.updatedAt))}",
      unread = readable(note.target.kind) && unread
    )

  def of(mark: ReadMark): ShelfRow =
    val read = mark.read == ReadMark.Read(literal = true)
    ShelfRow(
      target = MyLibrary.target(mark.kind, mark.id),
      name = LibraryPage.written(mark.title),
      kind = kindLabel(mark.kind),
      line = if read then "Read" else "Not read yet",
      when = mark.openedAt.fold("")(opened => s"opened ${day(LibraryPage.written(opened))}"),
      unread = !read
    )

  def of(row: UnreadPage.Row): ShelfRow =
    ShelfRow(
      target = MyLibrary.target(row.kind, row.id),
      name = LibraryPage.written(row.title),
      kind = kindLabel(row.kind),
      line = Vector(
        TableRow.authors(row.authors.map(LibraryPage.written(_))),
        row.year.fold("")(LibraryPage.written(_)),
        Year.span(start = row.periodStart, end = row.periodEnd)
      ).filter(_.nonEmpty).mkString(" · "),
      when = "",
      unread = true
    )

  def recent(marks: Vector[ReadMark]): Vector[ReadMark] =
    marks.filter(_.openedAt.isDefined).sortBy(_.openedAt.fold("")(LibraryPage.written(_))).reverse
