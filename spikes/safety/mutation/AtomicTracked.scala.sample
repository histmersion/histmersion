package safety.mutation

import java.util.concurrent.atomic.AtomicReference
import scala.caps.Mutable

class AtomicTracked extends Mutable:
  private val state = new AtomicReference(0)
  def read: Int = state.get()
  update def write(value: Int): Unit = state.set(value)

object AtomicTracked:
  def forbidden(state: AtomicTracked): Unit = state.write(1)
