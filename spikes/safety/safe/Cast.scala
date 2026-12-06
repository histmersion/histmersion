package safety.safecasts

object Cast:
  def cast(value: Any): String = value.asInstanceOf[String]
