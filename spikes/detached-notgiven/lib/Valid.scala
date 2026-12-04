package spike.tx

final case class Row(citekey: String, year: Long, tags: List[String])

object Valid:
  def rows(transactor: Transactor): List[Row] = transactor.read(List(Row("a", -1274L, List("hittite"))))
  def count(transactor: Transactor): Int = transactor.read(1)
  def readThenFetch(transactor: Transactor): String =
    val title = transactor.read("t")
    Http.get(title)
