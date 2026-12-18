package com.histmersion
package util.data.storage

import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.data.registry.{Contribution, Registry}
import util.runtime.Live
import util.storage.Key
import util.storage.inspection.{Inspector, Measurement}

import java.time.Clock

import scala.annotation.tailrec

final class FileStorageReports(
    registry: Registry,
    targets: Vector[StorageReports.Target],
    limits: Live[Measurement.Limits],
    clock: Clock
) extends StorageReports:
  def read()(using granted: Granted.SettingsRead): StorageReport =
    val _ = granted
    val started = StorageReport.Measured.At.now(clock)
    val budget = Inspector.Budget.started(limits.current, clock)
    val shown = StorageReport.ordered(targets.flatMap(target => target.store(registry).map(target -> _)))(_._1.location)
    val entries = Vector.newBuilder[StorageReport.Entry]
    val problems = Vector.newBuilder[StorageReport.Problem]
    shown.foreach { (target, store) =>
      measured(target, store, budget) match
        case Left(causes) =>
          val _ = problems += StorageReport.Problem.Unavailable(store.name, causes)
        case Right(entry) =>
          val _ = entries += entry
          val measurements = entry.measurement +: entry.details.map(_.measured)
          measurements.filter(_.unreadable != Measurement.Unreadable(0L)).foreach { measurement =>
            val _ = problems += StorageReport.Problem.Unreadable(store.name, measurement.unreadable)
          }
          if measurements.exists(_.partial == Measurement.Partial.Partial) then
            val _ = problems += StorageReport.Problem.Limited(store.name)
    }
    val found = StorageReport.nested(entries.result())
    val volumes = found.flatMap(_.volume).groupBy(_.id).valuesIterator.flatMap(_.headOption).toVector.sortBy(_.id)
    StorageReport(
      entries = found,
      volumes = volumes,
      problems = problems.result(),
      database = None,
      tables = Vector.empty,
      backups = None,
      measured = StorageReport.Measured.since(started, clock)
    )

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
