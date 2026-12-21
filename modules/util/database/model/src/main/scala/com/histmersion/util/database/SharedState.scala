package com.histmersion
package util.database

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems

import java.util.concurrent.atomic.AtomicReference

import scala.util.NotGiven

final class SharedState[A] private[database] (memory: SharedMemory, initial: A):
  def this(initial: A) = this(SharedMemory(), initial)

  private val committed = AtomicReference(initial)
  private val staged = AtomicReference(Option.empty[AtomicReference[A]])
  private val checkpoints = AtomicReference(List.empty[Option[A]])

  def get(): A = memory.locked(staged.get().getOrElse(committed).get())

  def joined[B](work: => Either[Problems, B]): Either[Problems, B] = memory.joined(work)

  def readOnly[B](work: => Either[Problems, B])(using NotGiven[ReadTx]): Either[Problems, B] = memory.readOnly(work)

  def atomically[B](work: => Either[Problems, B])(using NotGiven[ReadTx]): Either[Problems, B] = memory.atomically(work)

  def set(value: A): Unit = memory.locked {
    writable.set(value)
  }

  def getAndSet(value: A): A = memory.locked(writable.getAndSet(value))

  def updateAndGet(step: A -> A): A = memory.locked {
    val next = step(get())
    set(next)
    next
  }

  def getAndUpdate(step: A -> A): A = memory.locked {
    val before = get()
    set(step(before))
    before
  }

  private[histmersion] def compareAndSet(before: A, after: A): Boolean = memory.locked {
    writable.compareAndSet(before, after)
  }

  private def writable: AtomicReference[A] =
    if memory.enlisted(this) then
      staged.get() match
        case Some(reference) => reference
        case None            =>
          val reference = AtomicReference(committed.get())
          staged.set(Some(reference))
          reference
    else committed

  private[database] def publish(): Unit = staged.get().foreach(reference => committed.set(reference.get()))
  private[database] def discard(): Unit = staged.set(None)

  private[database] def checkpoint(): Unit =
    val _ = checkpoints.updateAndGet(staged.get().map(_.get()) :: _)

  private[database] def restoreCheckpoint(): Unit =
    checkpoints.get() match
      case before :: rest =>
        staged.set(before.map(AtomicReference(_)))
        checkpoints.set(rest)
      case Nil => throw IllegalStateException("no shared-state savepoint to restore")

  private[database] def releaseCheckpoint(): Unit =
    checkpoints.get() match
      case _ :: rest => checkpoints.set(rest)
      case Nil       => throw IllegalStateException("no shared-state savepoint to release")

object SharedState:
  def apply[A](initial: A): SharedState[A] = new SharedState(initial)
