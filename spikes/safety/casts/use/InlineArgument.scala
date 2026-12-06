package safety.castuse

import safety.castmacro.Macro

object InlineArgument:
  def written(value: Any): String = Macro.forward(value.asInstanceOf[String])
