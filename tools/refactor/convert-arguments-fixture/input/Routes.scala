package fixture

object Routes:
  def single(w: Wire): Int = Controllers.put("a", w)
  def combined(a: Wire, b: Wire): Int = Controllers.put("b", a ++ b)
  def built: Int = Controllers.patch(Wire(3))
  def other(w: Wire): Int = Lookalike.put("c", w)
