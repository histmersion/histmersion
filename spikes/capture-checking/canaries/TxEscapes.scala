package spike.canary

import spike.caps.*

object TxEscapes:
  def run(transactor: Transactor): String =
    val cursor = transactor.read(() => summon[ReadTx].connection)
    cursor()
