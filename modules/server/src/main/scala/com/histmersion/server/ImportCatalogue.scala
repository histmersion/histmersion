package com.histmersion
package server

import domain.catalogue.places.PictureCatalogueService
import domain.kernel.problem.Problems
import domain.library.findings.{Finding, FindingService}
import domain.media.assets.Asset
import domain.media.imports.{ImportSnapshot, ImportTarget, MediaJobs}
import util.database.SharedTransactor

import io.scalaland.chimney.dsl.*

final class ImportCatalogue(
    transactions: SharedTransactor,
    catalogue: PictureCatalogueService,
    findings: FindingService
) extends MediaJobs.Targets:
  def snapshot(query: ImportTarget.Query): Either[Problems, MediaJobs.Snapshot] =
    transactions.readOnly {
      for
        snapshot <- catalogue.snapshot
        evidence <- findings.forIds(snapshot.placements.map(placement => Finding.Id.lift.carried(placement.finding)))
        imported <- ImportSnapshot.from(
          snapshot,
          evidence.map { finding =>
            finding
              .into[ImportSnapshot.Evidence]
              .withFieldRenamed(_.id, _.finding)
              .withFieldComputed(_.source, finding => Asset.Source.lift.carried(finding.citekey))
              .withFieldUnused(_.uid)
              .withFieldUnused(_.citekey)
              .withFieldUnused(_.claim)
              .withFieldUnused(_.region)
              .withFieldUnused(_.point)
              .withFieldUnused(_.periodName)
              .withFieldUnused(_.tags)
              .withFieldUnused(_.confidence)
              .withFieldUnused(_.significance)
              .withFieldUnused(_.creator)
              .withFieldUnused(_.created)
              .withFieldUnused(_.updated)
              .withFieldUnused(_.origin)
              .transform
          }
        )
      yield imported.jobs
    }
