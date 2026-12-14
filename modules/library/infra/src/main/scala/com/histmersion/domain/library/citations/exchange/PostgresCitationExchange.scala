package com.histmersion
package domain.library.citations.exchange

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.citations.Edge
import domain.library.citations.stored.{EdgeRow, KindWord}
import kernel.boundary.db.NewtypeDb.given
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.rows
import util.database.stored.StoredCreator
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final class PostgresCitationExchange extends CitationExchange.Repository:
  def wired(citekey: Citekey)(using ReadTx): Either[Problems, Edge.Wired] =
    for
      resolved <- sql"""SELECT src, dst, kind, creator::text, created_at FROM edges WHERE src = $citekey
                        ORDER BY dst COLLATE "C", kind COLLATE "C""""
        .query[EdgeRow.Columns]
        .rows
        .flatMap(rows => EdgeRow.decoded(Schema.Table("edges"), rows.map(EdgeRow.fromTuple).map(_.edge)))
      stored <- sql"""SELECT dst, kind, creator::text FROM unresolved_edges WHERE src = $citekey
                      ORDER BY dst COLLATE "C", kind COLLATE "C"""".query[(Edge.Name, KindWord, String)].rows
      unresolved <- stored.foldLeft[Either[Problems, Vector[Edge.Unresolved]]](Right(Vector.empty)) {
        (done: Either[Problems, Vector[Edge.Unresolved]], row: (Edge.Name, KindWord, String)) =>
          val (to, kind, creator) = row
          for
            found <- done
            parsed <- kind.kind.toRight(unreadable(Schema.Column("kind")))
            by <- StoredCreator.read(creator).toRight(unreadable(Schema.Column("creator")))
          yield found :+ Edge.Unresolved(citekey, to, parsed, by)
      }
    yield Edge.Wired(resolved, unresolved)

  private def unreadable(column: Schema.Column): Problems =
    NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("unresolved_edges"), column))
