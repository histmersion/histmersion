package spike.kernel

import io.github.iltotore.iron.constraint.all.*

type Citekey = Citekey.T
object Citekey extends Newtype[String, Match["[a-z][a-z0-9_-]*"]]

type Title = Title.T
object Title extends Newtype[String, Pure]

type Year = Year.T
object Year extends Newtype[Long, Not[StrictEqual[0L]]]

object Literals:
  val hattusa: Citekey = Citekey("hattusa_1990")
  val title: Title = Title("Hattusa")
  val year: Year = Year(-1274L)
