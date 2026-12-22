package com.histmersion
package util.plugins.guard

import plugin.api.Pacing
import util.runtime.Scope

import java.time.{Clock as Instants, Duration}
import java.util.concurrent.atomic.{AtomicLong, AtomicReference}

final class HostPacing(clock: HostPacing.Clock) extends Pacing:
  private val slots: AtomicReference[Map[Pacing.Key, Long]] = AtomicReference(Map.empty[Pacing.Key, Long])

  def await(key: Pacing.Key, interval: Pacing.Interval): Pacing.Waited =
    val now = clock.now
    val step = interval.plain.max(0L)
    val before =
      slots.getAndUpdate(taken => taken.updated(key, HostPacing.next(taken.get(key), now = now, step = step)))
    val wait = before.get(key).fold(0L)(slot => (slot - now).max(0L))
    if wait > 0L then clock.waitFor(wait)
    Pacing.Waited.of(wait)

object HostPacing:
  trait Clock:
    def now: Long
    def waitFor(milliseconds: Long): Unit

  object Clock:
    def live(clock: Instants): Clock = new Clock:
      def now: Long = clock.millis()
      def waitFor(milliseconds: Long): Unit = Scope.sleep(Duration.ofMillis(milliseconds))

  final class Virtual(start: Long) extends Clock:
    private val current = AtomicLong(start)
    private val waited: AtomicReference[Vector[Long]] = AtomicReference(Vector.empty[Long])

    def now: Long = current.get()

    def waitFor(milliseconds: Long): Unit =
      val _ = waited.updateAndGet(_ :+ milliseconds)
      val _ = current.addAndGet(milliseconds)

    def waits: Vector[Duration] = waited.get().map(Duration.ofMillis)

  def next(slot: Option[Long], now: Long, step: Long): Long = slot.fold(now)(_.max(now)) + step
