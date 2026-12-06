package safety.unscoped

import scala.caps.{ExclusiveCapability, Stateful, Unscoped}

class Cell extends Stateful, Unscoped:
  private var current = 0
  def read: Int = current
  update def write(value: Int): Unit = current = value

trait Scoped extends ExclusiveCapability

object UnscopedProbe:
  def forbidden(scoped: Scoped^): Cell^ =
    class Retained(val capability: Scoped^{scoped}) extends Cell
    new Retained(scoped)
