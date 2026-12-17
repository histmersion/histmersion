package com.histmersion
package util.data.storage

import util.runtime.{Live, Scope}

import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

final class StorageCacheSuite extends FunSuite:
  final private class Ticking(start: Instant) extends Clock:
    private val now = AtomicReference(start)
    def advance(by: Duration): Unit =
      val _ = now.updateAndGet(_.plus(by))
    def getZone: ZoneId = ZoneOffset.UTC
    override def withZone(zone: ZoneId): Clock = this
    def instant(): Instant = now.get()

  private val start = Instant.parse("2026-12-18T10:00:00Z")
  private val settings = StorageCache.Settings(ttl = Duration.ofSeconds(60), waiting = Duration.ZERO)

  private def measured(cache: StorageCache[String], value: String): StorageCache.Refreshed =
    cache.claim().fold(fail("no claim while the copy is due"))(claim => cache.keep(claim, value))

  test("cold until measured, then the same copy is fresh, then stale after its time to live"):
    val clock = Ticking(start)
    val cache = StorageCache[String](Live.fixed(settings), clock)
    assertEquals(cache.read(), StorageCache.Read.Cold[String]())
    assertEquals(measured(cache, "report 1"), StorageCache.Refreshed.Measured)
    clock.advance(Duration.ofSeconds(10))
    assertEquals(cache.read(), StorageCache.Read.Fresh("report 1", start, Duration.ofSeconds(10)))
    assert(cache.claim().isEmpty)
    clock.advance(Duration.ofSeconds(50))
    assertEquals(cache.read(), StorageCache.Read.Stale("report 1", start, Duration.ofSeconds(60)))
    assertEquals(measured(cache, "report 2"), StorageCache.Refreshed.Measured)
    assertEquals(cache.read(), StorageCache.Read.Fresh("report 2", start.plusSeconds(60), Duration.ZERO))

  test("a restore invalidates the copy, and a measurement under way when it does is not kept"):
    val clock = Ticking(start)
    val cache = StorageCache[String](Live.fixed(settings), clock)
    assertEquals(measured(cache, "before"), StorageCache.Refreshed.Measured)
    cache.invalidate()
    assertEquals(cache.read(), StorageCache.Read.Cold[String]())
    val claim = cache.claim().getOrElse(fail("no claim on a cold copy"))
    cache.invalidate()
    assertEquals(cache.keep(claim, "measured across the restore"), StorageCache.Refreshed.Invalidated)
    assertEquals(cache.read(), StorageCache.Read.Cold[String]())
    assertEquals(measured(cache, "after"), StorageCache.Refreshed.Measured)
    assertEquals(cache.read(), StorageCache.Read.Fresh("after", start, Duration.ZERO))

  test("one measurement at a time; a released claim frees the next, and a reader never measures"):
    val clock = Ticking(start)
    val cache = StorageCache[String](Live.fixed(settings), clock)
    val first = cache.claim().getOrElse(fail("no first claim"))
    assert(cache.claim().isEmpty)
    val started = System.nanoTime()
    assertEquals(cache.read(), StorageCache.Read.Cold[String]())
    assert(Duration.ofNanos(System.nanoTime() - started).toMillis < 100L)
    cache.release(first)
    assert(cache.claim().nonEmpty)

  test("a cold reader waits up to its patience for the first measurement, then gives up"):
    val clock = Ticking(start)
    val patient = StorageCache[String](
      Live.fixed(StorageCache.Settings(ttl = Duration.ofSeconds(60), waiting = Duration.ofSeconds(5))),
      clock
    )
    val claim = patient.claim().getOrElse(fail("no claim"))
    val reading = Scope.supervised {
      val reader = Scope.fork(patient.read())
      Scope.sleep(Duration.ofMillis(50))
      assertEquals(patient.keep(claim, "first"), StorageCache.Refreshed.Measured)
      reader.join()
    }
    assertEquals(reading, StorageCache.Read.Fresh("first", start, Duration.ZERO))
    val brief = StorageCache[String](
      Live.fixed(StorageCache.Settings(ttl = Duration.ofSeconds(60), waiting = Duration.ofMillis(20))),
      clock
    )
    assertEquals(brief.read(), StorageCache.Read.Cold[String]())
