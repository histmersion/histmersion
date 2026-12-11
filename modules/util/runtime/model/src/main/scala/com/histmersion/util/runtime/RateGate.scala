package com.histmersion
package util.runtime

import java.time.{Clock, Duration}
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock

final class RateGate(clock: Clock, gap: Duration):
  private val lock = ReentrantLock()
  private val changed = lock.newCondition()
  private val next = AtomicLong(0L)

  def enter(): Unit =
    lock.lockInterruptibly()
    try
      var left = next.get() - clock.millis()
      while left > 0L do
        val _ = changed.awaitNanos(TimeUnit.MILLISECONDS.toNanos(left))
        left = next.get() - clock.millis()
      next.set(clock.millis() + gap.toMillis)
    finally lock.unlock()

  def clockChanged(): Unit =
    lock.lock()
    try changed.signalAll()
    finally lock.unlock()

  def completed(): Unit =
    lock.lock()
    try next.set(next.get().max(clock.millis() + gap.toMillis))
    finally lock.unlock()
