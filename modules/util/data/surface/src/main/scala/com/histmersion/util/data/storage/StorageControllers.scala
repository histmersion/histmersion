package com.histmersion
package util.data.storage

import api.data.storage.StorageReport as WireReport
import domain.kernel.grant.Granted
import util.data.backup.Backup
import util.database.PhysicalStats
import util.runtime.Live
import util.storage.inspection.Measurement

import java.time.Duration

import scala.caps.SharedCapability

final class StorageControllers(
    reports: StorageReports,
    cache: StorageCache[StorageReport],
    budgets: Live[StorageBudgets],
    backups: Live[Backup.Settings]
) extends SharedCapability:
  def read()(using Granted.SettingsRead): WireReport =
    cache.peek() match
      case StorageCache.Read.Fresh(report, _, age) => wire(report, measuring = false, age)
      case StorageCache.Read.Stale(report, _, age) => wire(report, measuring = true, age)
      case StorageCache.Read.Cold                  =>
        measuredNow() match
          case Some(report) => wire(report, measuring = false, Duration.ZERO)
          case None         =>
            cache.read() match
              case StorageCache.Read.Fresh(report, _, age) => wire(report, measuring = false, age)
              case StorageCache.Read.Stale(report, _, age) => wire(report, measuring = true, age)
              case StorageCache.Read.Cold                  => unmeasured

  def refresh()(using Granted.SettingsRead): Unit =
    val _ = measuredNow()

  def invalidate(): Unit = cache.invalidate()

  private def measuredNow()(using Granted.SettingsRead): Option[StorageReport] =
    cache.claim().map { claim =>
      var kept = false
      try
        val report = reports.read()
        val _ = cache.keep(claim, report)
        kept = true
        report
      finally if !kept then cache.release(claim)
    }

  private def lowFree: WireReport.Entry.Bytes = WireReport.Entry.Bytes.lift.carried(budgets.current.lowFree)

  private def keep: WireReport.Backups.Keep = WireReport.Backups.Keep.lift.carried(backups.current.keep)

  def withheld: WireReport = empty(WireReport.Measuring(literal = false))

  private def unmeasured: WireReport = empty(WireReport.Measuring(literal = true))

  private def empty(measuring: WireReport.Measuring): WireReport = WireReport(
    measuring = measuring,
    measuredAt = None,
    tookMillis = None,
    ageSeconds = None,
    entries = Vector.empty,
    tables = Vector.empty,
    volumes = Vector.empty,
    backups = None,
    lowFreeBytes = lowFree,
    hints = Vector.empty,
    problems = Vector.empty
  )

  private def wire(report: StorageReport, measuring: Boolean, age: Duration): WireReport =
    val stores = report.entries.map(entry)
    val entries = report.database.fold(stores)(found => database(found, stores) +: stores)
    val volumes = report.volumes.map(volume)
    WireReport(
      measuring = if measuring then WireReport.Measuring(literal = true) else WireReport.Measuring(literal = false),
      measuredAt = Some(WireReport.At.lift.carried(report.measured.at)),
      tookMillis = Some(WireReport.Millis.lift.carried(report.measured.took)),
      ageSeconds = Some(WireReport.Seconds.lift.carried(StorageReport.Measured.Age.of(age))),
      entries = entries,
      tables = report.tables.map(table =>
        WireReport.TableSize(
          name = WireReport.TableSize.Name.lift.carried(table.name),
          bytes = WireReport.Entry.Bytes.lift.carried(table.bytes)
        )
      ),
      volumes = volumes,
      backups = report.backups.map(found =>
        WireReport.Backups(
          count = WireReport.Backups.Count.lift.carried(found.count),
          bytes = WireReport.Entry.Bytes.lift.carried(found.bytes),
          newest = found.newest.map(WireReport.Backups.File.lift.carried(_)),
          keep = WireReport.Backups.Keep.lift.carried(found.keep)
        )
      ),
      lowFreeBytes = lowFree,
      hints = WireReport.Hint.of(entries, volumes, lowFree),
      problems = report.problems.map(problem)
    )

  private def database(found: PhysicalStats.Database, stores: Vector[WireReport.Entry]): WireReport.Entry =
    val key = WireReport.Entry.Key("database")
    val cluster = WireReport.Entry.Key("database-cluster")
    WireReport.Entry(
      key = key,
      label = WireReport.Entry.Label("database (Postgres)"),
      group = WireReport.Entry.Group("database"),
      path = None,
      bytes = Some(WireReport.Entry.Bytes.lift.carried(found.bytes)),
      files = None,
      exists = WireReport.Entry.Exists(literal = true),
      partial = WireReport.Entry.Partial(literal = false),
      within = Option.when(
        stores.exists(entry => entry.key == cluster && entry.exists == WireReport.Entry.Exists(literal = true))
      )(cluster),
      detail = Some(WireReport.Entry.Detail.lift.carried(found.name)),
      shrink = WireReport.Entry.Advice.shrink(key, keep),
      volume = None,
      host = WireReport.Entry.Host("server")
    )

  private def volume(measured: Measurement.Volume): WireReport.Volume = WireReport.Volume(
    id = WireReport.Volume.Id.lift.carried(measured.id),
    totalBytes = WireReport.Entry.Bytes.lift.carried(measured.total),
    freeBytes = WireReport.Entry.Bytes.lift.carried(measured.usable)
  )

  private def entry(measured: StorageReport.Entry): WireReport.Entry =
    val present = measured.measurement.kind != Measurement.Kind.Missing
    val partial = (measured.measurement +: measured.details.map(_.measured))
      .exists(_.partial == Measurement.Partial.Partial)
    val key = WireReport.Entry.Key.lift.carried(measured.store.name)
    val path = WireReport.Entry.Path.lift.carried(measured.root)
    val listed = measured.gathered.map(found =>
      WireReport.Entry.Detail.listed(
        path,
        found.names.map(WireReport.Entry.Path.lift.carried(_)),
        found.rest match
          case StorageReport.Gathered.Rest.Complete  => WireReport.Entry.Detail.Listing.Complete
          case StorageReport.Gathered.Rest.Truncated => WireReport.Entry.Detail.Listing.Truncated
      )
    )
    WireReport.Entry(
      key = key,
      label = WireReport.Entry.Label.lift.carried(measured.store.label),
      group = WireReport.Entry.Group.lift.carried(measured.store.group),
      path = Option.when(measured.gathered.isEmpty)(path),
      bytes = Option.when(present)(WireReport.Entry.Bytes.lift.carried(measured.measurement.bytes)),
      files = Option.when(present)(WireReport.Entry.Files.lift.carried(measured.measurement.files)),
      exists = if present then WireReport.Entry.Exists(literal = true) else WireReport.Entry.Exists(literal = false),
      partial = if partial then WireReport.Entry.Partial(literal = true) else WireReport.Entry.Partial(literal = false),
      within = measured.within.map(WireReport.Entry.Key.lift.carried(_)),
      detail = WireReport.Entry.Detail.of(listed.toVector ++ measured.details.map(detail)),
      shrink = WireReport.Entry.Advice
        .shrink(key, keep)
        .orElse(measured.store.shrink.map(WireReport.Entry.Advice.lift.carried(_))),
      volume = measured.volume.map(value => WireReport.Volume.Id.lift.carried(value.id)),
      host = WireReport.Entry.Host("server")
    )

  private def detail(part: StorageReport.Detail): WireReport.Entry.Detail =
    val bytes = WireReport.Entry.Bytes.lift.carried(part.measured.bytes)
    part match
      case StorageReport.Detail.Archive(label, _) =>
        WireReport.Entry.Detail.named(WireReport.Entry.Label.lift.carried(label), bytes)
      case StorageReport.Detail.Unfinished(label, _) =>
        WireReport.Entry.Detail.unfinished(WireReport.Entry.Label.lift.carried(label), bytes)
      case StorageReport.Detail.Cache(label, _) =>
        WireReport.Entry.Detail.named(WireReport.Entry.Label.lift.carried(label), bytes)

  private def problem(found: StorageReport.Problem): WireReport.Problem = found match
    case StorageReport.Problem.Unavailable(store, _) =>
      WireReport.Problem.unavailable(WireReport.Entry.Key.lift.carried(store))
    case StorageReport.Problem.Unreadable(store, count) =>
      WireReport.Problem.unreadable(
        WireReport.Entry.Key.lift.carried(store),
        WireReport.Problem.Unreadable.lift.carried(count)
      )
    case StorageReport.Problem.Limited(store) =>
      WireReport.Problem.limited(WireReport.Entry.Key.lift.carried(store))
    case StorageReport.Problem.Database(_)            => WireReport.Problem.database
    case StorageReport.Problem.Tables(_)              => WireReport.Problem.tables
    case StorageReport.Problem.Listing(_)             => WireReport.Problem.backups
    case StorageReport.Problem.Unlisted(directory, _) =>
      WireReport.Problem.unlisted(WireReport.Entry.Path.lift.carried(directory))
