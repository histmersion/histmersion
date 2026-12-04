package com.histmersion.util.database

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.nonempty.NonEmptyVector
import java.time.Duration
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock

final class WriteGate private[database] ():
  private val state = AtomicReference(WriteGate.State(open = true, outstanding = 0))
  private val lock = ReentrantLock()
  private val drained = lock.newCondition()

  def admit[A](work: => A): Either[Problems, A] =
    val entered = locked {
      val now = state.get()
      if now.open then
        state.set(WriteGate.State(open = true, outstanding = now.outstanding + 1))
        true
      else false
    }
    if !entered then Left(NonEmptyVector.one(DatabaseProblem.Quiescing))
    else
      try Right(work)
      finally
        locked {
          val now = state.get()
          state.set(WriteGate.State(open = now.open, outstanding = now.outstanding - 1))
          drained.signalAll()
        }

  def quiesce[A](patience: Duration)(work: => A): Either[Problems, A] =
    val closed = locked {
      val now = state.get()
      if !now.open then Left(NonEmptyVector.one(DatabaseProblem.Quiescing))
      else
        state.set(WriteGate.State(open = false, outstanding = now.outstanding))
        val outstanding = awaitDrained(patience.toNanos)
        if outstanding == 0 then Right(())
        else
          state.set(WriteGate.State(open = true, outstanding = outstanding))
          Left(NonEmptyVector.one(DatabaseProblem.WritesInFlight(Writes.Outstanding.counted(outstanding))))
    }
    closed.map { _ =>
      try work
      finally
        locked {
          state.set(WriteGate.State(open = true, outstanding = state.get().outstanding))
          drained.signalAll()
        }
    }

  def open: Boolean = state.get().open

  private def awaitDrained(nanos: Long): Int =
    var remaining = nanos
    while state.get().outstanding > 0 && remaining > 0 do remaining = drained.awaitNanos(remaining)
    state.get().outstanding

  private def locked[A](work: => A): A =
    lock.lock()
    try work
    finally lock.unlock()

object WriteGate:
  final private case class State(open: Boolean, outstanding: Int)
