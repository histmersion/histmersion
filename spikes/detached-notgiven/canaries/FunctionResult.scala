package spike.tx

object FunctionResult:
  def run(transactor: Transactor): () => Int = transactor.read(() => 1)
