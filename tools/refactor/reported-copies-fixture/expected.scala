final case class Sides(left: Int, right: Int)
final case class State(parts: Sides, enabled: Boolean):
  def unchanged = copy(enabled = true)
  def localized(value: Int) =
    this.modify(_.parts).setTo(parts.modify(_.right).setTo(value)).modify(_.enabled).setTo(false)
  def replaced(other: State) = other.modify(_.parts).setTo(parts.modify(_.left).setTo(2))
