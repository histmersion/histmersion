package spike.kernel

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.all.*

type Citekey = Citekey.T
object Citekey extends Newtype[String, Match["[a-z][a-z0-9_-]*"]]

type Year = Year.T
object Year extends Newtype[Long, Not[StrictEqual[0L]]]:
  extension (year: Year) def next: Either[String, Year] = refine(unwrap(year) + 1L)

final case class Source(citekey: Citekey, title: String, year: Year, pages: Int :| Positive) derives CanEqual
