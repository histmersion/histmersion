package com.histmersion.domain.library.citations.stored

import com.augustnagro.magnum.DbCodec
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.citations.Edge
import com.histmersion.domain.library.sources.stored.SourceRow
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.domain.kernel.problem.{Problem, Problems}
import com.histmersion.util.database.{DatabaseProblem, Schema}
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.database.stored.StoredCreator

final case class EdgeRow(
    from: SourceRow.Key,
    to: Edge.Name,
    kind: KindWord,
    creator: String,
    created: Option[Edge.Time]
) derives DbCodec:
  def edge: Either[Schema.Column, Edge] =
    for
      source <- Citekey.lift.parsed(from).left.map(_ => Schema.Column("src"))
      target <- to.citekey.toRight(Schema.Column("dst"))
      sort <- kind.kind.toRight(Schema.Column("kind"))
      by <- StoredCreator.read(creator).toRight(Schema.Column("creator"))
    yield Edge(from = source, to = target, kind = sort, creator = by, created = created)

  def parked: Either[Schema.Column, Edge.Unresolved] =
    for
      source <- Citekey.lift.parsed(from).left.map(_ => Schema.Column("src"))
      sort <- kind.kind.toRight(Schema.Column("kind"))
      by <- StoredCreator.read(creator).toRight(Schema.Column("creator"))
    yield Edge.Unresolved(from = source, to = to, kind = sort, creator = by)

object EdgeRow:
  def decoded[A](table: Schema.Table, read: Vector[Either[Schema.Column, A]]): Either[Problems, Vector[A]] =
    val unreadable: Vector[Problem] = read.collect { case Left(column) =>
      DatabaseProblem.Unreadable(table = table, column = column)
    }
    NonEmptyVector.from(unreadable.distinct).toLeft(read.collect { case Right(model) => model })
