package fixture

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.any.Pure

trait CountOf:
  self: RefinedType[Int, Pure] =>

  def of(items: Iterable[?]): self.T = self(items.size)

type RowCount = RowCount.T
object RowCount extends RefinedType[Int, Pure], CountOf

type Other = Other.T
object Other extends RefinedType[Int, Pure]

object Cache:
  type Entries = Entries.T
  object Entries extends RefinedType[Int, Pure], CountOf

final case class Page(rows: List[String], hits: Array[Int])

object Uses:
  def all(page: Page): List[Any] = List(
    RowCount(page.rows.size),
    RowCount(page.hits.length),
    Cache.Entries(page.rows.size),
    RowCount(page.rows.filter(_.nonEmpty).size),
    Other(page.rows.size),
    RowCount(page.rows.size + 1)
  )
