package safety.importsafe

import scala.language.experimental.safe

object Pure:
  def increment(value: Int): Int = value + 1
