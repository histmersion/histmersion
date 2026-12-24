package com.histmersion
package domain.catalogue.events

import api.jobs.JobDetail
import domain.kernel.contribution.Contribution
import domain.kernel.problem.Problems
import kernel.boundary.text.Show.shown
import util.jobs.{Job, JobService}

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec

import scala.util.Try

final class CatalogueStanding(contributions: Contribution.Directory, jobs: JobService):
  def of(provider: Event.Catalogue): Contribution.Standing =
    contributions.standing(Contribution(Contribution.Kind.Catalogue, Contribution.Id.lift.carried(provider)))

  private[events] def installed(provider: Event.Catalogue): Boolean = of(provider) match
    case Contribution.Standing.Installed(_)                                  => true
    case Contribution.Standing.Known(_) | Contribution.Standing.NotInstalled => false

  def reported: Either[Problems, Map[Event.Catalogue, CatalogueStanding.Terms]] =
    jobs.completed(CatalogueStanding.importKind).map(CatalogueStanding.reported)

object CatalogueStanding:
  final case class Terms(licence: Event.CatalogueInfo.Licence, citation: Event.CatalogueInfo.Citation)

  private[events] def importKind: Job.Kind = Job.Kind("events-import")

  def reported(newestFirst: Vector[Job]): Map[Event.Catalogue, Terms] =
    newestFirst
      .flatMap(job =>
        job.detail
          .flatMap(raw =>
            Try(readFromString[JobDetail](raw.shown)(using summon[KindlingsJsonValueCodec[JobDetail]])).toOption
          )
          .flatMap(_.eventImport)
          .map(report =>
            Event.Catalogue.lift.carried(report.provider) -> Terms(
              Event.CatalogueInfo.Licence.lift.carried(report.licence),
              Event.CatalogueInfo.Citation.lift.carried(report.citation)
            )
          )
      )
      .reverse
      .toMap
