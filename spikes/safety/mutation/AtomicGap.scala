package safety.mutation

import java.util.concurrent.atomic.AtomicReference

final case class Snapshot(value: Int)

class AtomicGap:
  private val state = new AtomicReference(Snapshot(0))
  def read: Snapshot = state.get()
  def write(value: Snapshot): Unit = state.set(value)

object AtomicGap:
  def alias(input: AtomicGap, output: AtomicGap): Unit = output.write(input.read)
  def accepted(): Unit =
    val shared = new AtomicGap
    alias(shared, shared)
