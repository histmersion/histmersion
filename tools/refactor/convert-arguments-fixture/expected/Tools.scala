package fixture

import fixture.Conversions.*

object Tools:
  def first(w: Wire): Int = Controllers.patch(w.toDomain)
  def selected(ws: List[Wire]): Int = Controllers.put("d", ws.head.toDomain)
