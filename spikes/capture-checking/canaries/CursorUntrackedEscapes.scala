package spike.canary

import spike.caps.*

object CursorUntrackedEscapes:
  def run(transactor: Transactor): List[String] =
    val rows = transactor.read(summon[ReadTx].rowsUntracked())
    rows.toList
