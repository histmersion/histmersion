package spike.canary

import spike.caps.*

object JdbcSmuggled:
  def run(transactor: Transactor): Boolean =
    val connection = transactor.read(summon[ReadTx].jdbc)
    connection == null
