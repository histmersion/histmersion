package com.histmersion.domain.library.canary

import com.histmersion.domain.kernel.database.{ReadTx, Transactor}

final class TxClosureEscapes:
  def leak(db: Transactor): Int =
    val later = db.read(() => summon[ReadTx].hashCode)
    later()
