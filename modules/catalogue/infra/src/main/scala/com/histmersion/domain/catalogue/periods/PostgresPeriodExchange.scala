package com.histmersion
package domain.catalogue.periods

import domain.catalogue.periods.stored.PeriodRow
import domain.kernel.database.ReadTx
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.UuidArrayDb.given
import util.data.exchange.{Bundle, Carried}
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.rows
import util.database.stored.StoredCreator
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql
import hearth.kindlings.optics.syntax.*

final class PostgresPeriodExchange extends PeriodExchange.Repository:
  def labels(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Map[Id[Record], HistoricalPeriod.Id]] =
    val selected = uids.toVector.sortWith(_.precedes(_))
    sql"SELECT uid, id FROM periods WHERE uid = ANY($selected::uuid[]) ORDER BY uid"
      .query[(Id[Record], HistoricalPeriod.Id)]
      .rows
      .map(_.toMap)
  private type Columns = (PeriodRow.Tuple, (Id[Record], Id[Origin], Bundle.Time, String))

  def candidates(using ReadTx): Either[Problems, Vector[StoredPeriod]] =
    sql"""${PeriodRow.selected} ORDER BY id COLLATE "C"
       """.query[PeriodRow.Tuple].rows.flatMap { tuples =>
      val decoded = tuples.map(value =>
        PeriodRow
          .fromTuple(value)
          .stored
          .left
          .map(problem =>
            NonEmptyVector.one(DatabaseProblem.Unreadable(table = Schema.Table("periods"), column = problem.column))
          )
      )
      NonEmptyVector
        .from(decoded.flatMap(_.left.toOption.toVector.flatMap(_.toVector)))
        .toLeft(decoded.flatMap(_.toOption))
    }

  def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[StoredPeriod]] =
    val local = Dataset.wire(Dataset.Local)
    sql"""SELECT ${PeriodRow.columns}, uid, origin, updated_at, creator::text FROM periods
          WHERE dataset = $local
            AND (${scope.since}::timestamptz IS NULL OR updated_at > ${scope.since})
            AND ($after::uuid IS NULL OR uid > $after::uuid)
          ORDER BY uid LIMIT $size""".query[Columns].rows.flatMap { tuples =>
      val decoded = tuples.map { row =>
        for
          value <- PeriodRow
            .fromTuple(row._1)
            .stored
            .left
            .map(problem =>
              NonEmptyVector.one(DatabaseProblem.Unreadable(table = Schema.Table("periods"), column = problem.column))
            )
          by <- StoredCreator
            .read(row._2._4)
            .toRight(
              NonEmptyVector
                .one(DatabaseProblem.Unreadable(table = Schema.Table("periods"), column = Schema.Column("creator")))
            )
        yield value.modify(_.mark).setTo(Some(Carried.Mark(row._2._1, row._2._2, row._2._3, by)))
      }
      NonEmptyVector
        .from(decoded.flatMap(_.left.toOption.toVector.flatMap(_.toVector)))
        .toLeft(decoded.flatMap(_.toOption))
    }
