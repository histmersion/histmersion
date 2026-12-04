package spike.tx

object IteratorResult:
  def run(transactor: Transactor): Iterator[Int] = transactor.read(Iterator(1, 2))
