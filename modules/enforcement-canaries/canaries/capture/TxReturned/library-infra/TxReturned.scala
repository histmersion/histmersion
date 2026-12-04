package com.histmersion.domain.library.canary

import com.histmersion.domain.kernel.database.{ReadTx, Transactor}

final class TxReturned:
  def leak(db: Transactor): Int =
    val tx = db.read(summon[ReadTx])
    tx.hashCode
