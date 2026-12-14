package com.histmersion
package util.database

import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import java.time.Duration
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock

final class WriteGate private[database] ():
  private val state = AtomicReference(
    WriteGate.State(open = true, connectionsOpen = true, outstanding = 0, connections = 0, epoch = WriteGate.Epoch())
  )
  private val lock = ReentrantLock()
  private val drained = lock.newCondition()

  def lease(): WriteGate.Lease = WriteGate.Lease(this, state.get().epoch)

  def admit[A](work: => A): Either[Problems, A] = admitted(None, WriteGate.Wait.Immediate, WriteGate.Access.Work)(work)

  def connected[A](work: => A): Either[Problems, A] =
    admitted(None, WriteGate.Wait.Immediate, WriteGate.Access.Connection)(work)

  private def admitted[A](epoch: Option[WriteGate.Epoch], waiting: WriteGate.Wait, access: WriteGate.Access)(
      work: => A
  ): Either[Problems, A] =
    val entered = locked {
      if waiting == WriteGate.Wait.Reopen then
        while !state.get().open && epoch.forall(_ eq state.get().epoch) do drained.await()
      val now = state.get()
      if epoch.exists(_ ne now.epoch) then Left(NonEmptyVector.one(DatabaseProblem.Fenced))
      else if (access == WriteGate.Access.Work && !now.open) || (access == WriteGate.Access.Connection && !now.connectionsOpen)
      then Left(NonEmptyVector.one(DatabaseProblem.Quiescing))
      else
        state.set(access match
          case WriteGate.Access.Work       => now.modify(_.outstanding).setTo(now.outstanding + 1)
          case WriteGate.Access.Connection => now.modify(_.connections).setTo(now.connections + 1))
        Right(())
    }
    entered.map { _ =>
      try Right(work)
      finally
        locked {
          val now = state.get()
          state.set(access match
            case WriteGate.Access.Work       => now.modify(_.outstanding).setTo(now.outstanding - 1)
            case WriteGate.Access.Connection => now.modify(_.connections).setTo(now.connections - 1))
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
          val (remaining, outstanding) = awaitDrained(patience.toNanos, _.outstanding)
          if outstanding == 0 then
            state.set(state.get().modify(_.connectionsOpen).setTo(false))
            val (_, connections) = awaitDrained(remaining, _.connections)
            if connections == 0 then
              state.set(state.get().modify(_.epoch).setTo(WriteGate.Epoch()))
              drained.signalAll()
              Right(())
            else Left(NonEmptyVector.one(DatabaseProblem.WritesInFlight(Writes.Outstanding.counted(connections))))
          else Left(NonEmptyVector.one(DatabaseProblem.WritesInFlight(Writes.Outstanding.counted(outstanding))))
        }
        ready.map(_ => work)
      finally
        locked {
          state.set(state.get().modify(_.open).setTo(true).modify(_.connectionsOpen).setTo(true))
          drained.signalAll()
        }
    }

  def open: Boolean = state.get().open

  private def awaitDrained(nanos: Long, count: WriteGate.State -> Int): (Long, Int) =
    var remaining = nanos
    while count(state.get()) > 0 && remaining > 0 do remaining = drained.awaitNanos(remaining)
    (remaining, count(state.get()))

  private def locked[A](work: => A): A =
    lock.lock()
    try work
    finally lock.unlock()

object WriteGate:
  private enum Access derives CanEqual:
    case Work, Connection

  private enum Wait derives CanEqual:
    case Immediate, Reopen

  final private class Epoch
  final private case class State(
      open: Boolean,
      connectionsOpen: Boolean,
      outstanding: Int,
      connections: Int,
      epoch: Epoch
  )

  final class Lease private[WriteGate] (gate: WriteGate, epoch: Epoch) extends Writes.Lease:
    def apply[A](work: => A): Either[Problems, A] = gate.admitted(Some(epoch), Wait.Reopen, Access.Work)(work)
