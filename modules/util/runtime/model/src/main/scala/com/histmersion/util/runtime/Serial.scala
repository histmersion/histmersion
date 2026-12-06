package com.histmersion.util.runtime

import java.time.Duration
import java.util.concurrent.locks.ReentrantLock

final class Serial:
  private val lock = ReentrantLock()

  def apply[A](work: => A): A =
    lock.lockInterruptibly()
    try work
    finally lock.unlock()

object Serial:
  trait Pause:
    def await(duration: Duration): Unit

  object Pause:
    def waiting: Pause = new Pause:
      def await(duration: Duration): Unit =
        val lock = ReentrantLock()
        val changed = lock.newCondition()
        lock.lockInterruptibly()
        try
          var left = duration.toNanos
          while left > 0L do left = changed.awaitNanos(left)
        finally lock.unlock()
