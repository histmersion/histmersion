package spike.canary

import spike.caps.*

object CursorTrackedEscapes:
  def run(transactor: Transactor): List[String] =
    val rows = transactor.read(summon[ReadTx].rowsTracked())
    rows.toList
