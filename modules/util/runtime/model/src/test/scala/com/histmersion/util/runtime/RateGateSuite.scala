package com.histmersion.util.runtime

import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.concurrent.{CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.AtomicLong
import munit.FunSuite

final class RateGateSuite extends FunSuite:
  test("a waiting request is released by advancing the injected clock"):
    val ticks = AtomicLong(1000L)
    val clock = new Clock:
      def getZone(): ZoneId = ZoneOffset.UTC
      override def withZone(zone: ZoneId): Clock =
        val _ = zone
        this
      def instant(): Instant = Instant.ofEpochMilli(ticks.get())
      override def millis(): Long = ticks.get()
    val gate = RateGate(clock, Duration.ofMillis(100L))
    gate.enter()
    val started = CountDownLatch(1)
    val entered = CountDownLatch(1)
    Scope.supervised {
      val waiting = Scope.fork {
        started.countDown()
        gate.enter()
        entered.countDown()
      }
      assert(started.await(1L, TimeUnit.SECONDS))
      assertEquals(entered.getCount, 1L)
      ticks.set(1100L)
      gate.clockChanged()
      assert(entered.await(1L, TimeUnit.SECONDS))
      waiting.join()
    }
