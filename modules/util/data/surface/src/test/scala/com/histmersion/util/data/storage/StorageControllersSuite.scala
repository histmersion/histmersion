package com.histmersion
package util.data.storage

import api.data.storage.StorageReport as WireReport
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import util.data.backup.{Backup, Restore}
import util.data.diagnostics.DiagnosticsService
import util.runtime.Live
import util.storage.Root

import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

final class StorageControllersSuite extends FunSuite:
  final private class Ticking(start: Instant) extends Clock:
    private val now = AtomicReference(start)
    def advance(by: Duration): Unit =
      val _ = now.updateAndGet(_.plus(by))
    def getZone: ZoneId = ZoneOffset.UTC
    override def withZone(zone: ZoneId): Clock = this
    def instant(): Instant = now.get()

  private enum During derives CanEqual:
    case Nothing, Restore, Failure

  final private class Counted(clock: Clock, cache: StorageCache[StorageReport], first: During) extends StorageReports:
    private val counter = AtomicInteger(0)
    def measured: Int = counter.get()
    def read()(using Granted.SettingsRead): StorageReport =
      val generation = counter.incrementAndGet()
      if generation == 1 then
        first match
          case During.Nothing => ()
          case During.Restore => cache.invalidate()
          case During.Failure => throw IllegalStateException("the volume went away")
      StorageReport(
        entries = Vector.empty,
        volumes = Vector.empty,
        problems = Vector.empty,
        database = None,
        tables = Vector.empty,
        backups = None,
        measured = StorageReport.Measured(
          StorageReport.Measured.At.now(clock),
          StorageReport.Measured.Millis.of(Duration.ofMillis(generation.toLong))
        )
      )

  private given DummyImplicit => Granted.SettingsRead = Granted.SettingsRead(Principal.Local)

  private val start = Instant.parse("2026-12-22T10:00:00Z")
  private val ttl = Duration.ofSeconds(60)
  private val cacheSettings = StorageCache.Settings(ttl = ttl, waiting = Duration.ZERO)

  private def measuredBy(clock: Clock, first: During = During.Nothing): (Counted, StorageControllers) =
    val cache = StorageCache[StorageReport](Live.fixed(cacheSettings), clock)
    val reports = Counted(clock, cache, first)
    val controllers = StorageControllers(
      reports,
      cache,
      Live.fixed(
        StorageBudgets(
          cache = cacheSettings,
          tables = DiagnosticsService.Limit(5),
          lowFree = StorageBudgets.LowFree(0L)
        )
      ),
      Live.fixed(
        Backup.Settings(
          directory = Root("backups"),
          tools = Root("tools"),
          timeout = ttl,
          waitForRequest = ttl,
          keep = Backup.Keep(2),
          drain = ttl,
          restore = Restore.Settings(timeout = ttl, jobs = Restore.Jobs(1))
        )
      )
    )
    (reports, controllers)

  private def generation(report: WireReport): Option[WireReport.Millis] = report.tookMillis

  private val measuring = WireReport.Measuring(literal = true)
  private val settled = WireReport.Measuring(literal = false)

  test("the periodic refresh measures a cold copy, leaves a fresh one alone and measures again once it is stale"):
    val clock = Ticking(start)
    val (reports, storage) = measuredBy(clock)
    storage.refresh()
    assertEquals(reports.measured, 1)
    clock.advance(Duration.ofSeconds(10))
    storage.refresh()
    assertEquals(reports.measured, 1)
    val fresh = storage.read()
    assertEquals(
      (generation(fresh), fresh.measuring, fresh.ageSeconds),
      (Some(WireReport.Millis(1L)), settled, Some(WireReport.Seconds(10L)))
    )
    clock.advance(ttl)
    val stale = storage.read()
    assertEquals((generation(stale), stale.measuring), (Some(WireReport.Millis(1L)), measuring))
    assertEquals(reports.measured, 1)
    storage.refresh()
    assertEquals(reports.measured, 2)
    val renewed = storage.read()
    assertEquals(
      (generation(renewed), renewed.measuring, renewed.ageSeconds),
      (Some(WireReport.Millis(2L)), settled, Some(WireReport.Seconds(0L)))
    )

  test("a cold read measures once, and later reads and refreshes within the lifetime answer from the cache"):
    val clock = Ticking(start)
    val (reports, storage) = measuredBy(clock)
    val first = storage.read()
    assertEquals((generation(first), first.measuring), (Some(WireReport.Millis(1L)), settled))
    clock.advance(Duration.ofSeconds(30))
    val cached = storage.read()
    storage.refresh()
    assertEquals(reports.measured, 1)
    assertEquals(
      (generation(cached), cached.measuring, cached.ageSeconds),
      (Some(WireReport.Millis(1L)), settled, Some(WireReport.Seconds(30L)))
    )

  test("a refresh is idempotent while its copy is fresh, however often the schedule fires"):
    val clock = Ticking(start)
    val (reports, storage) = measuredBy(clock)
    (1 to 5).foreach { _ =>
      storage.refresh()
      clock.advance(Duration.ofSeconds(1))
    }
    assertEquals(reports.measured, 1)

  test("after a restore's invalidation the next read measures the restored state"):
    val clock = Ticking(start)
    val (reports, storage) = measuredBy(clock)
    storage.refresh()
    storage.invalidate()
    val after = storage.read()
    assertEquals((generation(after), after.measuring), (Some(WireReport.Millis(2L)), settled))
    assertEquals(reports.measured, 2)

  test("figures measured across a restore are dropped; the next refresh measures again"):
    val clock = Ticking(start)
    val (reports, storage) = measuredBy(clock, During.Restore)
    storage.refresh()
    assertEquals(reports.measured, 1)
    storage.refresh()
    assertEquals(reports.measured, 2)
    assertEquals(generation(storage.read()), Some(WireReport.Millis(2L)))

  test("a measurement that fails releases its claim, so the next refresh measures"):
    val clock = Ticking(start)
    val (reports, storage) = measuredBy(clock, During.Failure)
    val _ = intercept[IllegalStateException](storage.refresh())
    storage.refresh()
    assertEquals(reports.measured, 2)
    assertEquals(generation(storage.read()), Some(WireReport.Millis(2L)))
