package spike.canary

import spike.caps.*

object TxReturned:
  def run(transactor: Transactor): Int =
    val tx = transactor.read(summon[ReadTx])
    tx.query("select 1")
