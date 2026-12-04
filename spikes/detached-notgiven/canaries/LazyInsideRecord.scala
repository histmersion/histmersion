package spike.tx

final case class Page(rows: LazyList[Row])

object LazyInsideRecord:
  def run(transactor: Transactor): Page = transactor.read(Page(LazyList.empty))
