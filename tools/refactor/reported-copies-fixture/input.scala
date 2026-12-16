final case class Sides(left: Int, right: Int)
final case class State(parts: Sides, enabled: Boolean):
  def unchanged = copy(enabled = true)
  def localized(value: Int) =
    copy(parts = parts.copy(right = value), enabled = false)
  def replaced(other: State) = other.copy(parts = parts.copy(left = 2))
