package com.histmersion.domain.library.canary

import com.histmersion.canary.capability.{ReadTx, Transactor}

final class CursorEscapes:
  def leak(db: Transactor): Int =
    val rows = db.read(summon[ReadTx].cursor())
    rows.size
