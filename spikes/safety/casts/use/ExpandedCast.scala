package safety.castuse

import safety.castmacro.Macro

object ExpandedCast:
  def identity(value: String): String = Macro.identity(value)
