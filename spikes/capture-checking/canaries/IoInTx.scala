package spike.canary

import spike.caps.*

object IoInTx:
  def run(transactor: Transactor): Unit =
    Composition.run:
      transactor.read(summon[Files].write("a", summon[ReadTx].connection))
