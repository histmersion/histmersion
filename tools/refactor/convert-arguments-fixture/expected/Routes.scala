package fixture

import fixture.Conversions.*

object Routes:
  def single(w: Wire): Int = Controllers.put("a", w.toDomain)
  def combined(a: Wire, b: Wire): Int = Controllers.put("b", (a ++ b).toDomain)
  def built: Int = Controllers.patch(Wire(3).toDomain)
  def other(w: Wire): Int = Lookalike.put("c", w)
