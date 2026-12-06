package safety.atomichidden

import java.util.concurrent.atomic.AtomicReference
import scala.caps.Mutable

class AtomicHidden extends Mutable:
  private val state = new AtomicReference(0)
  def read: Int = state.get()
  def write(value: Int): Unit = state.set(value)

object AtomicHidden:
  def accepted(readonly: AtomicHidden): Unit = readonly.write(1)
