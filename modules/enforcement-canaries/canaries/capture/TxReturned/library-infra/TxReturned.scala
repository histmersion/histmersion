package com.histmersion.domain.library.canary

import com.histmersion.canary.capability.{ReadTx, Transactor}

final class TxReturned:
  def leak(db: Transactor): Int =
    val tx = db.read(summon[ReadTx])
    tx.query().length
