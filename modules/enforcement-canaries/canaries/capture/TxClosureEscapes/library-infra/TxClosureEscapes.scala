package com.histmersion.domain.library.canary

import com.histmersion.canary.capability.{ReadTx, Transactor}

final class TxClosureEscapes:
  def leak(db: Transactor): Int =
    val later = db.read(() => summon[ReadTx].query())
    later().length
