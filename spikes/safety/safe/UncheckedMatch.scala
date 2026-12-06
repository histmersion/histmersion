package safety.safecasts

object UncheckedMatch:
  def text(value: Matchable): Option[List[String]] = value match
    case texts: List[String] => Some(texts)
    case _                   => None
