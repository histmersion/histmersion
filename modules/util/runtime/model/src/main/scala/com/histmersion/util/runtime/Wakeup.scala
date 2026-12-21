package com.histmersion
package util.runtime

import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock

final class Wakeup:
  private val lock = ReentrantLock()
  private val changed = lock.newCondition()
  private val pending = AtomicBoolean(false)

  def signal(): Unit =
    lock.lock()
    try
      pending.set(true)
      changed.signalAll()
    finally lock.unlock()

  def await(period: Duration): Unit =
    lock.lockInterruptibly()
    try
      if !pending.get() then
        val _ = changed.awaitNanos(period.toNanos.max(0L))
      pending.set(false)
    finally lock.unlock()
