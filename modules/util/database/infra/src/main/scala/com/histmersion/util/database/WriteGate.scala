package com.histmersion
package util.database

import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import java.time.Duration
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock

final class WriteGate private[database] ():
  private val state = AtomicReference(WriteGate.State(open = true, outstanding = 0, epoch = WriteGate.Epoch()))
  private val lock = ReentrantLock()
  private val drained = lock.newCondition()

  def lease(): WriteGate.Lease = WriteGate.Lease(this, state.get().epoch)

  def admit[A](work: => A): Either[Problems, A] = admitted(None)(work)

  private def admitted[A](epoch: Option[WriteGate.Epoch])(work: => A): Either[Problems, A] =
    val entered = locked {
      val now = state.get()
      if epoch.exists(_ ne now.epoch) then Left(NonEmptyVector.one(DatabaseProblem.Fenced))
      else if !now.open then Left(NonEmptyVector.one(DatabaseProblem.Quiescing))
      else
        state.set(now.modify(_.outstanding).setTo(now.outstanding + 1))
        Right(())
    }
    entered.map { _ =>
      try Right(work)
      finally
        locked {
          val now = state.get()
          state.set(now.modify(_.outstanding).setTo(now.outstanding - 1))
          drained.signalAll()
        }
    }.flatten

  def quiesce[A](patience: Duration)(work: => A): Either[Problems, A] =
    val closed = locked {
      val now = state.get()
      if !now.open then Left(NonEmptyVector.one(DatabaseProblem.Quiescing))
      else
        state.set(now.modify(_.open).setTo(false))
        Right(())
    }
    closed.flatMap { _ =>
      try
        val ready = locked {
          val outstanding = awaitDrained(patience.toNanos)
          if outstanding == 0 then
            state.set(state.get().modify(_.epoch).setTo(WriteGate.Epoch()))
            Right(())
          else Left(NonEmptyVector.one(DatabaseProblem.WritesInFlight(Writes.Outstanding.counted(outstanding))))
        }
        ready.map(_ => work)
      finally
        locked {
          state.set(state.get().modify(_.open).setTo(true))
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
  final private class Epoch
  final private case class State(open: Boolean, outstanding: Int, epoch: Epoch)

  final class Lease private[WriteGate] (gate: WriteGate, epoch: Epoch):
    def apply[A](work: => A): Either[Problems, A] = gate.admitted(Some(epoch))(work)
