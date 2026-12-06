package safety.consumer

import safety.effect.Effect

object Inferred:
  def make: Effect[Int] = new Effect(0)
