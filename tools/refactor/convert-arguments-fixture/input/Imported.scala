package fixture

import fixture.Lookalike.put

object Imported:
  def both(w: Wire): Int = put("f", w) + Controllers.patch(w)
