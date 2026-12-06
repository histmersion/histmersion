package safety.bytecode

final case class Row(name: String)

object Casts:
  def written(value: Any): String = value.asInstanceOf[String]
  def generated(values: List[String]): String = values.head
  def typeTest(value: Matchable): Boolean = value.isInstanceOf[String]
  def checked(value: Matchable): Option[String] = value match
    case text: String => Some(text)
    case _            => None
