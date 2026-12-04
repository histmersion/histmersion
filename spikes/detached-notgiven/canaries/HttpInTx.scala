package spike.tx

object HttpInTx:
  def run(transactor: Transactor): String = transactor.read(Http.get("https://example.org"))
