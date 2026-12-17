package com.histmersion
package util.data.storage

import util.runtime.Live

import java.time.{Clock, Duration, Instant}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicReference}
import java.util.concurrent.locks.ReentrantLock

import scala.annotation.tailrec

final class StorageCache[A](settings: Live[StorageCache.Settings], clock: Clock):
  private val held = AtomicReference[StorageCache.State[A]](StorageCache.State.Cold(0L))
  private val measuring = AtomicBoolean(false)
  private val waiting = ReentrantLock()
  private val arrived = waiting.newCondition()

  def read(): StorageCache.Read[A] =
    held.get() match
      case StorageCache.State.Kept(value, at, _) => answered(value, at)
      case StorageCache.State.Cold(_)            => waited(settings.current.waiting)

  def claim(): Option[StorageCache.Claim] =
    val state = held.get()
    Option.when(due(state) && measuring.compareAndSet(false, true))(StorageCache.Claim(state.stamp))

  def keep(claim: StorageCache.Claim, value: A): StorageCache.Refreshed =
    val kept = StorageCache.State.Kept(value, clock.instant(), claim.generation)
    val before = held.getAndUpdate(state => if state.stamp == claim.generation then kept else state)
    val outcome =
      if before.stamp == claim.generation then StorageCache.Refreshed.Measured
      else StorageCache.Refreshed.Invalidated
    measuring.set(false)
    waiting.lock()
    try arrived.signalAll()
    finally waiting.unlock()
    outcome

  def release(claim: StorageCache.Claim): Unit =
    val _ = claim
    measuring.set(false)

  def invalidate(): Unit =
    val _ = held.updateAndGet(state => StorageCache.State.Cold(state.stamp + 1L))

  private def due(state: StorageCache.State[A]): Boolean = state match
    case StorageCache.State.Cold(_)        => true
    case StorageCache.State.Kept(_, at, _) =>
      !Duration.between(at, clock.instant()).minus(settings.current.ttl).isNegative

  private def answered(value: A, at: Instant): StorageCache.Read[A] =
    val age = Duration.between(at, clock.instant())
    if age.compareTo(settings.current.ttl) < 0 then StorageCache.Read.Fresh(value, at, age)
    else StorageCache.Read.Stale(value, at, age)

  private def waited(patience: Duration): StorageCache.Read[A] =
    @tailrec def loop(remaining: Long): StorageCache.Read[A] =
      held.get() match
        case StorageCache.State.Kept(value, at, _)         => answered(value, at)
        case StorageCache.State.Cold(_) if remaining <= 0L => StorageCache.Read.Cold()
        case StorageCache.State.Cold(_)                    => loop(arrived.awaitNanos(remaining))
    if patience.isZero || patience.isNegative then current
    else
      waiting.lock()
      try loop(patience.toNanos)
      finally waiting.unlock()

  private def current: StorageCache.Read[A] = held.get() match
    case StorageCache.State.Kept(value, at, _) => answered(value, at)
    case StorageCache.State.Cold(_)            => StorageCache.Read.Cold()

object StorageCache:
  final case class Settings(ttl: Duration, waiting: Duration) derives CanEqual

  final class Claim private[StorageCache] (private[StorageCache] val generation: Long)

  enum Read[A] derives CanEqual:
    case Fresh(value: A, measuredAt: Instant, age: Duration)
    case Stale(value: A, measuredAt: Instant, age: Duration)
    case Cold()

  enum Refreshed derives CanEqual:
    case Measured, Invalidated

  private enum State[A]:
    case Cold(generation: Long)
    case Kept(value: A, at: Instant, generation: Long)

    private[StorageCache] def stamp: Long = this match
      case Cold(number)       => number
      case Kept(_, _, number) => number
