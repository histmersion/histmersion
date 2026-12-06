package safety.safecasts

object TypeTest:
  def test(value: Matchable): Boolean = value.isInstanceOf[String]
