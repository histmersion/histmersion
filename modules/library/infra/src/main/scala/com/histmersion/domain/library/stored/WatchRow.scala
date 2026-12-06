package com.histmersion.domain.library.stored

import com.augustnagro.magnum.DbCodec
import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.acquisition.{AcquisitionIssue, Candidate, Worklist}
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.{DatabaseProblem, Schema}
import com.histmersion.util.database.stored.StoredCreator
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import java.time.LocalDate

final case class WatchRow(
    goal: Worklist.Goal,
    kind: Candidate.WatchKind.Wire,
    subject: Candidate.Subject,
    index: Candidate.Index,
    watermark: Option[LocalDate],
    lastRun: Option[Worklist.Time],
    lastError: Option[String],
    lastFound: Candidate.Count,
    creator: String
) derives DbCodec:
  def watch: Either[Problems, Candidate.Watch] =
    for
      kind <- Candidate.WatchKind.values.find(_.wire == kind).toRight(WatchRow.unreadable(Schema.Column("kind")))
      by <- StoredCreator.read(creator).toRight(WatchRow.unreadable(Schema.Column("creator")))
      error <- WatchRow.error(lastError)
    yield Candidate.Watch(Candidate.WatchKey(goal, kind, subject, index), watermark, lastRun, error, lastFound, by)

object WatchRow:
  def written(error: Option[NonEmptyVector[AcquisitionIssue]]): Option[String] =
    error.map(why =>
      writeToString(why.toVector.map(IssueRow.of))(using summon[KindlingsJsonValueCodec[Vector[IssueRow]]])
    )

  def error(stored: Option[String]): Either[Problems, Option[NonEmptyVector[AcquisitionIssue]]] =
    stored.fold[Either[Problems, Option[NonEmptyVector[AcquisitionIssue]]]](Right(None)) { document =>
      try
        val found = readFromString[Vector[IssueRow]](document)(using summon[KindlingsJsonValueCodec[Vector[IssueRow]]])
        NonEmptyVector
          .from(found.map(_.issue))
          .toRight(unreadable(Schema.Column("last_error")))
          .map(Some(_))
      catch case _: JsonReaderException => Left(unreadable(Schema.Column("last_error")))
    }

  def unreadable(column: Schema.Column): Problems =
    NonEmptyVector.one(DatabaseProblem.Unreadable(table = Schema.Table("candidate_watches"), column = column))

  def decoded(rows: Vector[WatchRow]): Either[Problems, Vector[Candidate.Watch]] =
    val read = rows.map(_.watch)
    NonEmptyVector.from(read.flatMap(_.left.toOption.toVector.flatMap(_.toVector))).toLeft(read.flatMap(_.toOption))
