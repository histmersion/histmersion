package fixture

object Untouched:
  def other(w: Wire): Int = Lookalike.put("e", w)
