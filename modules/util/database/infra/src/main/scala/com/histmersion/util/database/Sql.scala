package com.histmersion.util.database

import com.augustnagro.magnum.{Query, Update}
import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}

object Sql:
  extension [A](query: Query[A])
    def rows(using transaction: ReadTx): Vector[A] = query.run()(using Connected.of(transaction))

  extension (update: Update)
    def written(using transaction: WriteTx): Int = update.run()(using Connected.of(transaction))
