package safety.mutation

import scala.caps.Mutable

class Ref(init: Int) extends Mutable:
  private var current = init
  def get: Int = current
  update def set(value: Int): Unit = current = value

object Ref:
  def apply(init: Int): Ref^ = new Ref(init)
