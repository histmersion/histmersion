package com.histmersion
package util.data.storage

import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.backup.Backup
import util.data.diagnostics.Figure
import util.data.registry.Contribution
import util.database.PhysicalStats
import util.storage.{Key, Location, Root}
import util.storage.inspection.Measurement

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Duration, Instant}

final case class StorageReport(
    entries: Vector[StorageReport.Entry],
    volumes: Vector[Measurement.Volume],
    problems: Vector[StorageReport.Problem],
    database: Option[PhysicalStats.Database],
    tables: Vector[PhysicalStats.Table],
    backups: Option[StorageReport.Backups],
    measured: StorageReport.Measured
)

object StorageReport:
  final case class Entry(
      store: Contribution.Store,
      root: Root,
      measurement: Measurement,
      volume: Option[Measurement.Volume],
      details: Vector[Detail],
      within: Option[Contribution.Store.Name],
      gathered: Option[Gathered] = None
  )

  final case class Gathered(names: Vector[Key], rest: Gathered.Rest) derives CanEqual

  object Gathered:
    enum Rest derives CanEqual:
      case Complete, Truncated

  def cached(found: Key): Contribution.Store = Contribution.Store(
    Location.CacheDirectory,
    Contribution.Store.Name.cache(found),
    Contribution.Store.Label.cache(found),
    Contribution.Store.Group("caches"),
    None,
    Vector.empty,
    Vector.empty
  )

  def uncovered(directory: Root, children: Vector[Key], shown: Vector[Root]): Vector[Key] =
    children.filterNot { name =>
      val child = directory / name
      shown.exists(store =>
        store.placing(child) == Root.Placement.Inside || child.placing(store) == Root.Placement.Inside
      )
    }

  def otherData: Contribution.Store = Contribution.Store(
    Location.DataDirectory,
    Contribution.Store.Name("data-other"),
    Contribution.Store.Label("other files in the data directory"),
    Contribution.Store.Group("other"),
    None,
    Vector.empty,
    Vector.empty
  )

  final case class Measured(at: Measured.At, took: Measured.Millis) derives CanEqual

  object Measured:
    def since(started: At, clock: Clock): Measured =
      Measured(started, Millis.of(Duration.between(At.instant(started), clock.instant())))

    type At = At.T
    object At extends Newtype[Instant, Pure]:
      def now(clock: Clock): At = carry(clock.instant())
      private[storage] def instant(at: At): Instant = unwrap(at)

    type Millis = Millis.T
    object Millis extends Newtype[Long, Pure]:
      def of(period: Duration): Millis = carry(period.toMillis)

    type Age = Age.T
    object Age extends Newtype[Long, Pure]:
      def of(period: Duration): Age = carry(period.getSeconds.max(0L))

  final case class Backups(count: Figure.Count, bytes: Backup.Bytes, newest: Option[Backup.File], keep: Backup.Keep)
      derives CanEqual

  object Backups:
    def of(found: Vector[Backup.Info], keep: Backup.Keep): Backups =
      Backups(
        count = Figure.Count.size(found),
        bytes = Backup.Bytes.total(found.map(_.bytes)),
        newest = Backup.Info.newest(found).headOption.map(_.file),
        keep = keep
      )

  enum Detail:
    case Archive(label: Contribution.Store.File.Label, measurement: Measurement)
    case Unfinished(label: Contribution.Store.File.Label, measurement: Measurement)
    case Cache(label: Contribution.Cache.Label, measurement: Measurement)

    def measured: Measurement = this match
      case Archive(_, measurement)    => measurement
      case Unfinished(_, measurement) => measurement
      case Cache(_, measurement)      => measurement

  enum Problem:
    case Unavailable(store: Contribution.Store.Name, causes: Problems)
    case Unreadable(store: Contribution.Store.Name, count: Measurement.Unreadable)
    case Limited(store: Contribution.Store.Name)
    case Database(causes: Problems)
    case Tables(causes: Problems)
    case Listing(causes: Problems)
    case Unlisted(directory: Root, causes: Problems)

  def shown: Vector[Location] = Vector(
    Location.DatabaseCluster,
    Location.Backups,
    Location.IngestOriginals,
    Location.Spool,
    Location.CorpusFolder,
    Location.Bundles,
    Location.GazetteerExtracts,
    Location.GazetteerFolder,
    Location.GazetteerDrop,
    Location.Basemap,
    Location.Install,
    Location.Converter,
    Location.RelinkKit,
    Location.Toolchain,
    Location.Plugins,
    Location.AgentHomes,
    Location.CodexSessions,
    Location.Logs
  )

  def ordered[A](found: Vector[A])(location: A -> Location): Vector[A] =
    val order = shown
    found.zipWithIndex
      .sortBy((value, index) =>
        val rank = order.indexOf(location(value))
        (if rank < 0 then order.size else rank, index)
      )
      .map(_._1)

  def nested(entries: Vector[Entry]): Vector[Entry] =
    entries.zipWithIndex.map { (entry, index) =>
      val parents = entries.zipWithIndex.filter { (other, at) =>
        at != index && entry.gathered.isEmpty && other.gathered.isEmpty &&
        other.root.placing(entry.root) == Root.Placement.Inside &&
        (entry.root.placing(other.root) == Root.Placement.Apart || at < index)
      }
      val nearest = parents.find((candidate, _) =>
        parents.forall((other, _) => other.root.placing(candidate.root) == Root.Placement.Inside)
      )
      Entry(
        store = entry.store,
        root = entry.root,
        measurement = entry.measurement,
        volume = entry.volume,
        details = entry.details,
        within = entry.within.orElse(nearest.map(_._1.store.name)),
        gathered = entry.gathered
      )
    }
