package com.histmersion
package util.data.storage

import api.data.storage.StorageReport as WireReport
import domain.kernel.grant.Granted
import util.storage.inspection.Measurement

import scala.caps.SharedCapability

final class StorageControllers(reports: StorageReports) extends SharedCapability:
  def read()(using Granted.SettingsRead): WireReport =
    val report = reports.read()
    WireReport(report.entries.map(entry), report.volumes.map(volume), report.problems.map(problem))

  private def volume(measured: Measurement.Volume): WireReport.Volume = WireReport.Volume(
    id = WireReport.Volume.Id.lift.carried(measured.id),
    totalBytes = WireReport.Entry.Bytes.lift.carried(measured.total),
    freeBytes = WireReport.Entry.Bytes.lift.carried(measured.usable)
  )

  private def entry(measured: StorageReport.Entry): WireReport.Entry =
    val present = measured.measurement.kind != Measurement.Kind.Missing
    val partial = (measured.measurement +: measured.details.map(_.measured))
      .exists(_.partial == Measurement.Partial.Partial)
    WireReport.Entry(
      key = WireReport.Entry.Key.lift.carried(measured.store.name),
      label = WireReport.Entry.Label.lift.carried(measured.store.label),
      group = WireReport.Entry.Group.lift.carried(measured.store.group),
      path = Some(WireReport.Entry.Path.lift.carried(measured.root)),
      bytes = Option.when(present)(WireReport.Entry.Bytes.lift.carried(measured.measurement.bytes)),
      files = Option.when(present)(WireReport.Entry.Files.lift.carried(measured.measurement.files)),
      exists = if present then WireReport.Entry.Exists(literal = true) else WireReport.Entry.Exists(literal = false),
      partial = if partial then WireReport.Entry.Partial(literal = true) else WireReport.Entry.Partial(literal = false),
      within = None,
      detail = WireReport.Entry.Detail.of(measured.details.map(detail)),
      shrink = measured.store.shrink.map(WireReport.Entry.Advice.lift.carried(_)),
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
