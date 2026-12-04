package spike.canary

import spike.caps.*

object TxInForkCallingMethod:
  def run(transactor: Transactor): Int =
    transactor.read:
      Scope.supervised:
        Scope.fork(summon[ReadTx].query("select 1")).join()
