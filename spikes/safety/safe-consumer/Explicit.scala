package safety.consumer

import safety.effect.Effect

object Explicit:
  def make: Effect[Int] = new Effect[Int](0)
