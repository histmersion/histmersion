package fixture

sealed trait Shape

final case class Wire(n: Int) extends Shape:
  def ++(o: Wire): Wire = Wire(n + o.n)

final case class Domain(n: Int) extends Shape

object Conversions:
  extension (w: Wire) def toDomain: Domain = Domain(w.n)

object Controllers:
  def put(slug: String, s: Shape): Int = slug.length
  def patch(s: Shape): Int = 0

object Lookalike:
  def put(slug: String, s: Shape): Int = slug.length
