package com.histmersion.domain.personal.stored

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.database.ReadTx
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.database.Sql
import com.histmersion.util.database.Sql.streamed
import scala.annotation.tailrec

final class PersonalTables:
  def check(fetch: Sql.FetchSize)(using ReadTx): Either[Problems, PersonalTables.Report] =
    for
      bookmarks <- sql"${BookmarkRow.selected} ORDER BY id"
        .query[BookmarkRow]
        .streamed(fetch)(rows => PersonalTables.counted(rows, PersonalTables.Judged.bookmark))
      notes <- sql"${NoteRow.selected} ORDER BY id"
        .query[NoteRow]
        .streamed(fetch)(rows => PersonalTables.counted(rows, PersonalTables.Judged.note))
      readMarks <- sql"${ReadMarkRow.selected} ORDER BY id"
        .query[ReadMarkRow]
        .streamed(fetch)(rows => PersonalTables.counted(rows, PersonalTables.Judged.readMark))
    yield PersonalTables.Report(bookmarks = bookmarks, notes = notes, readMarks = readMarks)

object PersonalTables:
  final case class Count(read: Long, removed: Long, malformed: Map[Malformed, Long])

  final case class Report(bookmarks: Count, notes: Count, readMarks: Count)

  final case class Judged(malformed: Option[Malformed], removed: Boolean)

  object Judged:
    def bookmark(row: BookmarkRow): Judged = Judged(row.bookmark.left.toOption, row.removed.isDefined)
    def note(row: NoteRow): Judged = Judged(row.note.left.toOption, row.removed.isDefined)
    def readMark(row: ReadMarkRow): Judged = Judged(row.readMark.left.toOption, removed = false)

  def counted[A](rows: Iterator[A]^, judge: A -> Judged): Count =
    @tailrec def loop(read: Long, removed: Long, malformed: Map[Malformed, Long]): Count =
      if !rows.hasNext then Count(read = read, removed = removed, malformed = malformed)
      else
        val judged = judge(rows.next())
        val gone = if judged.removed then removed + 1 else removed
        judged.malformed match
          case None         => loop(read = read + 1, removed = gone, malformed = malformed)
          case Some(reason) =>
            loop(
              read = read,
              removed = gone,
              malformed = malformed.updated(reason, malformed.getOrElse(reason, 0L) + 1)
            )
    loop(read = 0L, removed = 0L, malformed = Map.empty)
