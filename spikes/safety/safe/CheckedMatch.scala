package safety.safecasts

object CheckedMatch:
  def text(value: Matchable): Option[String] = value match
    case text: String => Some(text)
    case _            => None
