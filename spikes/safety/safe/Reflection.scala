package safety.safereflection

object Reflection:
  def lookup(name: String): Class[?] = Class.forName(name)
