package spike.tx

object NestedTx:
  def run(transactor: Transactor): Int = transactor.read(transactor.read(1))
