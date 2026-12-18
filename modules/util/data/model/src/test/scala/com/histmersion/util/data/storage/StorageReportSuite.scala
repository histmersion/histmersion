package com.histmersion
package util.data.storage

import util.data.backup.Backup
import util.data.diagnostics.Figure
import util.data.registry.Contribution
import util.storage.{Key, Location, Root}
import util.storage.inspection.Measurement

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class StorageReportSuite extends FunSuite:
  private def store(location: Location, name: Contribution.Store.Name): Contribution.Store =
    Contribution.Store(
      location,
      name,
      Contribution.Store.Label("label"),
      Contribution.Store.Group("group"),
      None,
      Vector.empty,
      Vector.empty
    )

  private def missing: Measurement = Measurement(
    bytes = Measurement.Bytes(0L),
    files = Measurement.Files(0L),
    kind = Measurement.Kind.Missing,
    partial = Measurement.Partial.Whole,
    unreadable = Measurement.Unreadable(0L)
  )

  private def entry(location: Location, name: Contribution.Store.Name, root: Root): StorageReport.Entry =
    StorageReport.Entry(store(location, name), root, missing, None, Vector.empty, None)

  private def at(text: String): Backup.Time = Backup.Time.now(Clock.fixed(Instant.parse(text), ZoneOffset.UTC))

  private val data = Contribution.Store.Name("gazetteer-data")
  private val drop = Contribution.Store.Name("gazetteer-lpf")
  private val agents = Contribution.Store.Name("agents")
  private val codex = Contribution.Store.Name("codex-home")
  private val logs = Contribution.Store.Name("logs")

  test("a store inside another store's path is within the nearest one, never within itself or a sibling"):
    val entries = Vector(
      entry(Location.GazetteerFolder, data, Root("/tmp/work-data/gazetteer")),
      entry(Location.GazetteerDrop, drop, Root("/tmp/work-data/gazetteer/lpf")),
      entry(Location.AgentHomes, agents, Root("/tmp/work-data/agents")),
      entry(Location.CodexSessions, codex, Root("/tmp/work-data/agents/codex/home")),
      entry(Location.Logs, logs, Root("/tmp/work-data/logs")),
      entry(Location.Plugins, Contribution.Store.Name("near"), Root("/tmp/work-data/gazetteerx"))
    )
    assertEquals(
      StorageReport.nested(entries).map(_.within),
      Vector(None, Some(data), None, Some(agents), None, None)
    )

  test("of two stores at one path the first holds the second, and of tied nearest parents the first wins"):
    val first = Contribution.Store.Name("first")
    val second = Contribution.Store.Name("second")
    val outer = Contribution.Store.Name("outer")
    val entries = Vector(
      entry(Location.Install, outer, Root("/tmp/a")),
      entry(Location.Backups, first, Root("/tmp/a/b")),
      entry(Location.Bundles, second, Root("/tmp/a/b/")),
      entry(Location.Logs, logs, Root("/tmp/a/b/c"))
    )
    assertEquals(StorageReport.nested(entries).map(_.within), Vector(None, Some(outer), Some(first), Some(first)))

  test("the gathered rest of the data directory is never within a store nor holds one"):
    val other = entry(Location.DataDirectory, StorageReport.otherData.name, Root("/tmp/work-data"))
    val gathered = StorageReport.Entry(
      other.store,
      other.root,
      other.measurement,
      None,
      Vector.empty,
      None,
      Some(StorageReport.Gathered(Vector(Key("notes")), StorageReport.Gathered.Rest.Complete))
    )
    val entries = Vector(
      entry(Location.Logs, logs, Root("/tmp/work-data/logs")),
      gathered,
      entry(Location.Install, Contribution.Store.Name("outer"), Root("/tmp"))
    )
    assertEquals(
      StorageReport.nested(entries).map(_.within),
      Vector(Some(Contribution.Store.Name("outer")), None, None)
    )
    assertEquals(StorageReport.nested(entries).map(_.gathered), entries.map(_.gathered))

  test("a discovered child is covered by a store inside it or around it, not by a sibling"):
    val shown = Vector(Root("/tmp/cache/histmersion/gazetteer"), Root("/tmp/data/agents/codex"))
    assertEquals(
      StorageReport.uncovered(
        Root("/tmp/cache/histmersion"),
        Vector(Key("gazetteer"), Key("gazetteerx"), Key("pip")),
        shown
      ),
      Vector(Key("gazetteerx"), Key("pip"))
    )
    assertEquals(
      StorageReport.uncovered(Root("/tmp/data"), Vector(Key("agents"), Key("notes")), shown),
      Vector(Key("notes"))
    )
    assertEquals(StorageReport.uncovered(Root("/tmp"), Vector(Key("cache"), Key("other")), shown), Vector(Key("other")))

  test("a cache directory's child is shown as master's cache:<name> in the caches group"):
    val store = StorageReport.cached(Key("pip"))
    assertEquals(
      (store.location, store.name, store.label, store.group),
      (
        Location.CacheDirectory,
        Contribution.Store.Name("cache:pip"),
        Contribution.Store.Label("cache: pip"),
        Contribution.Store.Group("caches")
      )
    )
    assertEquals(
      (StorageReport.otherData.name, StorageReport.otherData.label, StorageReport.otherData.group),
      (
        Contribution.Store.Name("data-other"),
        Contribution.Store.Label("other files in the data directory"),
        Contribution.Store.Group("other")
      )
    )

  test("stores are shown in master's order, unknown locations last in the order given"):
    val shuffled = Vector(Location.Logs, Location.Recordings, Location.Backups, Location.Scratch, Location.Basemap)
    assertEquals(
      StorageReport.ordered(shuffled)(location => location),
      Vector(Location.Backups, Location.Basemap, Location.Logs, Location.Recordings, Location.Scratch)
    )

  test("the backups' usage counts, totals and names the newest archive with the configured keep"):
    val older = Backup.Info(
      Backup.File("histmersion-20261201-0100.dump"),
      Backup.Bytes(100L),
      at("2026-12-01T01:00:00Z")
    )
    val newer = Backup.Info(
      Backup.File("histmersion-20261202-0100.dump"),
      Backup.Bytes(250L),
      at("2026-12-02T01:00:00Z")
    )
    assertEquals(
      StorageReport.Backups.of(Vector(older, newer), Backup.Keep(2)),
      StorageReport.Backups(
        count = Figure.Count(2L),
        bytes = Backup.Bytes(350L),
        newest = Some(newer.file),
        keep = Backup.Keep(2)
      )
    )
    assertEquals(
      StorageReport.Backups.of(Vector.empty, Backup.Keep(2)),
      StorageReport.Backups(count = Figure.Count(0L), bytes = Backup.Bytes(0L), newest = None, keep = Backup.Keep(2))
    )
