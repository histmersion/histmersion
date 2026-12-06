package safety.castuse

import safety.castmacro.Macro

object Expanded:
  def identity(value: String): String = Macro.identity(value)
  def unchecked(value: Matchable): Boolean = Macro.unchecked(value)
