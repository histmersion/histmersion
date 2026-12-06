package safety.castuse

object Checked:
  def get(values: List[String]): String = values.head
  def text(value: Matchable): Option[String] = value match
    case text: String => Some(text)
    case _            => None
