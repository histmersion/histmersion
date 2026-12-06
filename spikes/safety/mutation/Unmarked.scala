package safety.mutation

class Unmarked:
  private var current = 0
  def get: Int = current
  def set(value: Int): Unit = current = value
