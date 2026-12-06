package safety.assumed

import scala.caps.assumeSafe

@assumeSafe
object Escape:
  def write(): Unit = ()
