package fixture

import fixture.Lookalike.put
import fixture.Conversions.*

object Imported:
  def both(w: Wire): Int = put("f", w) + Controllers.patch(w.toDomain)
