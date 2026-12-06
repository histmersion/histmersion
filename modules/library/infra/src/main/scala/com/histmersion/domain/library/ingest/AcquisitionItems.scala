package com.histmersion.domain.library.ingest

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.database.Transactor
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.Sql.rows
import com.histmersion.util.nonempty.NonEmptyVector

final class AcquisitionItems(transactor: Transactor) extends Ingest.Queue.Items:
  def check(item: Ingest.Item): Either[Problems, Unit] =
    transactor
      .read(
        sql"SELECT list, status FROM queue_items WHERE id = $item".query[(Ingest.State, Ingest.State)].rows
      )
      .flatMap(_.headOption match
        case Some((list, _)) if list != Ingest.State("acquire") =>
          Left(NonEmptyVector.one(Ingest.Problem.WrongItem(item, state = list, wanted = Ingest.State("acquire"))))
        case Some((_, state)) if state != Ingest.State("open") =>
          Left(NonEmptyVector.one(Ingest.Problem.WrongItem(item, state = state, wanted = Ingest.State("open"))))
        case Some(_) => Right(())
        case None    => Left(NonEmptyVector.one(Ingest.Problem.MissingItem(item))))
