package com.histmersion
package util.database

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems

import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock

import scala.util.NotGiven
import scala.util.control.NonFatal

final class SharedMemory extends SharedTransactor:
  private val current = ScopedValue.newInstance[SharedMemory.Scope]()
  private val lock = ReentrantLock()

  def cell[A](initial: A): SharedState[A] = new SharedState(this, initial)

  def atomically[A](work: => Either[Problems, A])(using NotGiven[ReadTx]): Either[Problems, A] =
    shared(SharedMemory.Mode.Write)(work)

  def readOnly[A](work: => Either[Problems, A])(using NotGiven[ReadTx]): Either[Problems, A] =
    shared(SharedMemory.Mode.ReadOnly)(work)

  private[database] def joined[A](work: => Either[Problems, A]): Either[Problems, A] =
    check()
    if current.isBound then
      val scope = current.get()
      if scope.mode == SharedMemory.Mode.ReadOnly then
        throw IllegalStateException("a shared read-only transaction cannot be upgraded")
      scope.joined(work)
    else work

  private def shared[A](mode: SharedMemory.Mode)(work: => Either[Problems, A]): Either[Problems, A] =
    if current.isBound then
      val scope = current.get()
      check()
      if mode == SharedMemory.Mode.Write && scope.mode == SharedMemory.Mode.ReadOnly then
        throw IllegalStateException("a shared read-only transaction cannot be upgraded")
      scope.joined(work)
    else
      locked {
        val scope = SharedMemory.Scope(mode)
        try
          ScopedValue
            .where(current, scope)
            .call(() =>
              val answer = scope.joined(work)
              scope.exception.get().foreach(error => throw error)
              scope.failure.get() match
                case Some(problems) => Left(problems)
                case None           =>
                  scope.cells.get().foreach(_.publish())
                  answer
            )
        finally scope.cells.get().foreach(_.discard())
      }

  private def check(): Unit =
    if current.isBound && !lock.isHeldByCurrentThread then
      throw IllegalStateException("a shared transaction belongs to its opening thread")

  private[database] def locked[A](work: => A): A =
    check()
    lock.lock()
    try work
    finally lock.unlock()

  private[database] def enlisted(cell: SharedState[?]): Boolean =
    if !current.isBound then false
    else
      val scope = current.get()
      if scope.mode == SharedMemory.Mode.ReadOnly then
        throw IllegalStateException("a shared read-only transaction cannot be upgraded")
      if !scope.cells.get().exists(_ eq cell) then
        val _ = scope.cells.updateAndGet(cell :: _)
      true

object SharedMemory:
  private enum Mode derives CanEqual:
    case ReadOnly, Write

  final private class Scope(val mode: Mode):
    val cells = AtomicReference(List.empty[SharedState[?]])
    val failure = AtomicReference(Option.empty[Problems])
    val exception = AtomicReference(Option.empty[Throwable])

    def joined[A](work: => Either[Problems, A]): Either[Problems, A] =
      try
        val answer = work
        answer.left.foreach(problems =>
          val _ = failure.compareAndSet(None, Some(problems))
        )
        answer
      catch
        case error: InterruptedException =>
          val _ = exception.compareAndSet(None, Some(error))
          throw error
        case NonFatal(error) =>
          val _ = exception.compareAndSet(None, Some(error))
          throw error
