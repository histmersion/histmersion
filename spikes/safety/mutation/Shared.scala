package safety.shared

import scala.caps.{SharedCapability, Stateful}

class Shared extends SharedCapability, Stateful:
  private var current = 0
  def read: Int = current
  update def write(value: Int): Unit = current = value

object Shared:
  def both(first: Shared^, second: Shared^): Unit = first.write(second.read)
  def accepted(): Unit =
    val shared = new Shared
    both(shared, shared)
