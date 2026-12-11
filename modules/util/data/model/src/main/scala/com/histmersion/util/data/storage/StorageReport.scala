package com.histmersion
package util.data.storage

import domain.kernel.problem.Problems
import util.data.registry.Contribution
import util.storage.Root
import util.storage.inspection.Measurement

final case class StorageReport(
    entries: Vector[StorageReport.Entry],
    volumes: Vector[Measurement.Volume],
    problems: Vector[StorageReport.Problem]
)

object StorageReport:
  final case class Entry(
      store: Contribution.Store,
      root: Root,
      measurement: Measurement,
      volume: Option[Measurement.Volume],
      details: Vector[Detail]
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
