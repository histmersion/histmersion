package fixture

object Untouched:
  def other(o: Other): Boolean = o.link("g", Api.GoalLink.Ref("i"), None)
