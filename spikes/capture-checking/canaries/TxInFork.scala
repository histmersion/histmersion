package spike.canary

import spike.caps.*

object TxInFork:
  def run(transactor: Transactor): Int =
    transactor.read:
      Scope.supervised:
        Scope.fork(summon[ReadTx].connection.length).join()
