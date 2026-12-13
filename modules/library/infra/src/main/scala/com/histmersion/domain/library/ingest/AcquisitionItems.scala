package com.histmersion
package domain.library.ingest

import domain.kernel.database.Transactor
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.rows
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final class AcquisitionItems(transactor: Transactor) extends Ingest.Queue.Items:
  def check(item: Ingest.Item): Either[Problems, Unit] =
    transactor
      .read(
        sql"SELECT list, status FROM queue_items WHERE id = $item ORDER BY id".query[(Ingest.State, Ingest.State)].rows
      )
      .flatMap(_.headOption match
        case Some((list, _)) if list != Ingest.State("acquire") =>
          Left(NonEmptyVector.one(Ingest.Problem.WrongItem(item, state = list, wanted = Ingest.State("acquire"))))
        case Some((_, state)) if state != Ingest.State("open") =>
          Left(NonEmptyVector.one(Ingest.Problem.WrongItem(item, state = state, wanted = Ingest.State("open"))))
        case Some(_) => Right(())
        case None    => Left(NonEmptyVector.one(Ingest.Problem.MissingItem(item))))
