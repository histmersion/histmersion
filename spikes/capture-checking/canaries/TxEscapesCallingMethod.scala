package spike.canary

import spike.caps.*

object TxEscapesCallingMethod:
  def run(transactor: Transactor): Int =
    val cursor = transactor.read(() => summon[ReadTx].query("select 1"))
    cursor()
