package com.histmersion
package domain.library.ingest

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.rows

import com.augustnagro.magnum.sql
import io.scalaland.chimney.dsl.*

final class PostgresQueueItemRepository extends QueueItemService.Repository:
  def find(item: Ingest.Item)(using ReadTx): Either[Problems, Option[QueueItemService.Entry]] =
    sql"SELECT list, status FROM queue_items WHERE id = $item ORDER BY id"
      .query[(Ingest.State, Ingest.State)]
      .rows
      .map(_.headOption.map(_.transformInto[QueueItemService.Entry]))
