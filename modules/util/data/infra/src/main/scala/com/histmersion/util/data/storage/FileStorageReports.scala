package com.histmersion
package util.data.storage

import domain.kernel.grant.Granted
import domain.kernel.problem.{Problem, Problems}
import util.data.registry.{Contribution, Registry}
import util.runtime.Live
import util.storage.{Files, Key, Location, Root, StorageProblem}
import util.storage.inspection.{Inspector, Measurement}

import java.time.Clock

import scala.annotation.tailrec

final class FileStorageReports(
    registry: Registry,
    targets: Vector[StorageReports.Target],
    discovery: StorageReports.Discovery,
    limits: Live[Measurement.Limits],
    clock: Clock
) extends StorageReports:
  import FileStorageReports.Found

  def read()(using granted: Granted.SettingsRead): StorageReport =
    val _ = granted
    val started = StorageReport.Measured.At.now(clock)
    val current = limits.current
    val budget = Inspector.Budget.started(current, clock)
    val limit = Files.Count.lift.carried(current.entries)
    val shown = StorageReport.ordered(targets.flatMap(target => target.store(registry).map(target -> _)))(_._1.location)
    val stores = Found.of(
      shown.map((target, store) =>
        measured(target, store, budget).left.map(StorageReport.Problem.Unavailable(store.name, _))
      )
    )
    val covering = stores.entries.map(_.root) ++ shown.map(_._1.root)
    val caches = discovery.caches.fold(Found.empty)(root => cachesAt(root, covering, budget, limit))
    val others =
      discovery.data.fold(Found.empty)(root => othersAt(root, covering ++ caches.entries.map(_.root), budget, limit))
    val found = StorageReport.nested(stores.entries ++ caches.entries ++ others.entries)
    val volumes = found.flatMap(_.volume).groupBy(_.id).valuesIterator.flatMap(_.headOption).toVector.sortBy(_.id)
    StorageReport(
      entries = found,
      volumes = volumes,
      problems = stores.problems ++ caches.problems ++ others.problems,
      database = None,
      tables = Vector.empty,
      backups = None,
      measured = StorageReport.Measured.since(started, clock)
    )

  private def listed(
      location: Location,
      directory: Root,
      covering: Vector[Root],
      limit: Files.Count
  ): Either[Problems, Option[StorageReport.Gathered]] =
    Files.existing(location, directory) match
      case Left(problems) if problems.forall(FileStorageReports.absent) => Right(None)
      case Left(problems)                                               => Left(problems)
      case Right(files)                                                 =>
        files.listed(Key.Root, limit).map { listing =>
          val rest = listing.rest match
            case Files.Listing.Rest.Complete  => StorageReport.Gathered.Rest.Complete
            case Files.Listing.Rest.Truncated => StorageReport.Gathered.Rest.Truncated
          Some(StorageReport.Gathered(StorageReport.uncovered(directory, listing.children, covering), rest))
        }

  private def cachesAt(root: Root, covering: Vector[Root], budget: Inspector.Budget, limit: Files.Count): Found =
    Inspector.sharing(Location.CacheDirectory, root, budget) match
      case Left(causes)     => Found.unlisted(root, causes)
      case Right(inspector) =>
        listed(Location.CacheDirectory, inspector.where, covering, limit).flatMap(found =>
          inspector.volume.map(volume => found -> volume)
        ) match
          case Left(causes)                 => Found.unlisted(root, causes)
          case Right((None, _))             => Found.empty
          case Right((Some(found), volume)) =>
            Found.of(found.names.map { name =>
              val store = StorageReport.cached(name)
              inspector
                .measure(name)
                .map(measurement =>
                  StorageReport.Entry(store, inspector.where / name, measurement, volume, Vector.empty, None)
                )
                .left
                .map(StorageReport.Problem.Unavailable(store.name, _))
            })

  private def othersAt(root: Root, covering: Vector[Root], budget: Inspector.Budget, limit: Files.Count): Found =
    val store = StorageReport.otherData
    Inspector.sharing(Location.DataDirectory, root, budget) match
      case Left(causes)     => Found.unlisted(root, causes)
      case Right(inspector) =>
        listed(Location.DataDirectory, inspector.where, covering, limit).flatMap(found =>
          inspector.volume.map(volume => found -> volume)
        ) match
          case Left(causes)                                         => Found.unlisted(root, causes)
          case Right((Some(found), volume)) if found.names.nonEmpty =>
            val measured = found.names.map(inspector.measure)
            val refused = measured.collect { case Left(causes) => causes }
            Found.of(Vector(refused.headOption match
              case Some(causes) => Left(StorageReport.Problem.Unavailable(store.name, causes))
              case None         =>
                Right(
                  StorageReport.Entry(
                    store,
                    inspector.where,
                    Measurement.total(measured.collect { case Right(measurement) => measurement }),
                    volume,
                    Vector.empty,
                    None,
                    Some(found)
                  )
                )))
          case Right(_) => Found.empty

  private def measured(
      target: StorageReports.Target,
      store: Contribution.Store,
      budget: Inspector.Budget
  ): Either[Problems, StorageReport.Entry] =
    for
      inspector <- Inspector.sharing(target.location, target.root, budget)
      measurement <- inspector.measure(Key.Root)
      volume <- inspector.volume
      details <- described(inspector, store)
    yield StorageReport.Entry(store, inspector.where, measurement, volume, details, None)

  private def described(
      inspector: Inspector,
      store: Contribution.Store
  ): Either[Problems, Vector[StorageReport.Detail]] =
    import FileStorageReports.Inspection
    val files = store.files.flatMap { file =>
      Vector(
        Inspection(
          file.key,
          Measurement.Kind.File,
          measurement => StorageReport.Detail.Archive(file.label, measurement)
        )
      ) ++
        file.unfinished.map(key =>
          Inspection(
            key,
            Measurement.Kind.Directory,
            measurement => StorageReport.Detail.Unfinished(file.label, measurement)
          )
        )
    }
    val caches = store.caches.map(cache =>
      Inspection(
        cache.key,
        Measurement.Kind.Directory,
        measurement => StorageReport.Detail.Cache(cache.label, measurement)
      )
    )
    @tailrec def loop(
        remaining: List[Inspection],
        found: List[StorageReport.Detail]
    ): Either[Problems, Vector[StorageReport.Detail]] = remaining match
      case head :: tail =>
        inspector.measure(head.key) match
          case Left(problems)     => Left(problems)
          case Right(measurement) =>
            val next = if measurement.kind == head.kind then head.describe(measurement) :: found else found
            loop(tail, next)
      case Nil => Right(found.reverse.toVector)
    loop((files ++ caches).toList, Nil)

object FileStorageReports:
  final private case class Inspection(
      key: Key,
      kind: Measurement.Kind,
      describe: Measurement => StorageReport.Detail
  )

  final private case class Found(entries: Vector[StorageReport.Entry], problems: Vector[StorageReport.Problem])

  private object Found:
    def empty: Found = Found(Vector.empty, Vector.empty)

    def unlisted(directory: Root, causes: Problems): Found =
      Found(Vector.empty, Vector(StorageReport.Problem.Unlisted(directory, causes)))

    def of(results: Vector[Either[StorageReport.Problem, StorageReport.Entry]]): Found =
      Found(
        entries = results.collect { case Right(entry) => entry },
        problems = results.flatMap {
          case Left(problem) => Vector(problem)
          case Right(entry)  => noted(entry)
        }
      )

    private def noted(entry: StorageReport.Entry): Vector[StorageReport.Problem] =
      val measurements = entry.measurement +: entry.details.map(_.measured)
      val unreadable = measurements
        .filter(_.unreadable != Measurement.Unreadable(0L))
        .map(measurement => StorageReport.Problem.Unreadable(entry.store.name, measurement.unreadable))
      val limited = Option.when(measurements.exists(_.partial == Measurement.Partial.Partial))(
        StorageReport.Problem.Limited(entry.store.name)
      )
      unreadable ++ limited

  private def absent(problem: Problem): Boolean = problem match
    case StorageProblem.Absent(_, _) => true
    case _                           => false
