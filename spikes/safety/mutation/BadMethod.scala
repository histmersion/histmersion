package safety.mutation

class BadMethod extends scala.caps.Mutable:
  private var current = 0
  def set(value: Int): Unit = current = value
