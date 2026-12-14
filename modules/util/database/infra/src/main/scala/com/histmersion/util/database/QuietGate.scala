package com.histmersion
package util.database

import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock

final private[database] class QuietGate:
  private val lock = ReentrantLock()
  private val active = AtomicBoolean(true)

  def apply[A](work: => A): Either[Problems, A] =
    lock.lock()
    try
      if active.get() then Right(work)
      else Left(NonEmptyVector.one(DatabaseProblem.Fenced))
    finally lock.unlock()

  def retire(): Unit =
    lock.lock()
    try active.set(false)
    finally lock.unlock()
