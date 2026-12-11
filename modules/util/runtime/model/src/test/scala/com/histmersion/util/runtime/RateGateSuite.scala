package com.histmersion
package util.runtime

import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.concurrent.{CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.AtomicLong

final class RateGateSuite extends FunSuite:
  private def clock(ticks: AtomicLong): Clock = new Clock:
    def getZone(): ZoneId = ZoneOffset.UTC
    override def withZone(zone: ZoneId): Clock =
      val _ = zone
      this
    def instant(): Instant = Instant.ofEpochMilli(ticks.get())
    override def millis(): Long = ticks.get()

  test("a waiting request is released by advancing the injected clock"):
    val ticks = AtomicLong(1000L)
    val gate = RateGate(clock(ticks), Duration.ofMillis(100L))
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

  test("completion can defer the next request beyond the interval reserved at its start"):
    val ticks = AtomicLong(1000L)
    val gate = RateGate(clock(ticks), Duration.ofMillis(100L))
    gate.enter()
    ticks.set(1200L)
    gate.completed()
    val started = CountDownLatch(1)
    val entered = CountDownLatch(1)
    Scope.supervised {
      val waiting = Scope.fork {
        started.countDown()
        gate.enter()
        entered.countDown()
      }
      assert(started.await(1L, TimeUnit.SECONDS))
      ticks.set(1299L)
      gate.clockChanged()
      assert(!entered.await(20L, TimeUnit.MILLISECONDS))
      ticks.set(1300L)
      gate.clockChanged()
      assert(entered.await(1L, TimeUnit.SECONDS))
      waiting.join()
    }
