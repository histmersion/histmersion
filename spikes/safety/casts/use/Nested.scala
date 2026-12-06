package safety.castuse

object Nested:
  def text(value: Option[Matchable]): Option[List[String]] = value match
    case Some(texts: List[String]) => Some(texts)
    case _                         => None
