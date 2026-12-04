package com.histmersion.domain.library.canary

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.database.Transactor
import com.histmersion.util.database.Sql.{streamed, FetchSize}

final class CursorEscapes:
  def leak(db: Transactor): Int =
    val rows = db.read(sql"SELECT 1".query[Int].streamed(FetchSize(10))(cursor => cursor))
    rows.map(_.size).getOrElse(0)
