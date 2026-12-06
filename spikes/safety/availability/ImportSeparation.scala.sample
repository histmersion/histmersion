package safety.importseparation

import scala.language.experimental.separationChecking

class Ref(init: Int) extends scala.caps.Mutable:
  private var current = init
  def get: Int = current
  update def set(value: Int): Unit = current = value
