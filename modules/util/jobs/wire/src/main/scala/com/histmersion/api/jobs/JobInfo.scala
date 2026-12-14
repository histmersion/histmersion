package com.histmersion
package api.jobs

import api.kernel.WireConfig.given
import api.kernel.operation.{Operation, Output}
import api.kernel.problem.Problem
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.model.StatusCode
import sttp.tapir.statusCode

import scala.util.Try

final case class JobInfo(
    id: JobInfo.Id,
    kind: JobInfo.Kind,
    status: JobInfo.Status,
    citekey: Option[JobInfo.Citekey],
    progress: Option[JobInfo.Progress],
    problems: Option[NonEmptyVector[Problem]],
    sha256: Option[JobInfo.Sha256],
    createdAt: JobInfo.CreatedAt,
    updatedAt: JobInfo.UpdatedAt,
    acquireItem: Option[JobInfo.AcquireItem],
    detail: Option[JobDetail]
) derives KindlingsJsonValueCodec,
      KindlingsSchema,
      CanEqual

object JobInfo:
  def started: Output[JobInfo] =
    Output.body(Operation.json[JobInfo]).precededBy(Output.fixedStatus(statusCode(StatusCode.Accepted)))

  type Subject = Subject.T
  object Subject extends Newtype[String, Pure]:
    def of(job: JobInfo): Option[Subject] =
      job.citekey
        .map(_.shown)
        .orElse(job.detail.flatMap { detail =>
          detail.init
            .map(initialization)
            .orElse(detail.planHash.map(hash => s"merge plan ${hash.shown}"))
            .orElse(detail.vacuum.flatMap(vacuum))
            .orElse(detail.recheck.map(recheck))
            .orElse(detail.about.map(_.shown))
            .orElse(detail.events.map(_.shown))
            .orElse(detail.media.map(_.shown))
        })
        .map(text => carry(text))

    private def initialization(plan: InitPlan): String =
      val bundled = Vector(
        Option.when(InitPlan.Gazetteer.rawOf(plan.gazetteer))("bundled gazetteer"),
        Option.when(InitPlan.Presets.rawOf(plan.periodPresets))("bundled period presets")
      ).flatten
      val fetched = Option.when(plan.fetch.nonEmpty) {
        val action = if InitPlan.Check.rawOf(plan.check) then "dry run of" else "fetch"
        s"$action ${plan.fetch.map(_.shown).mkString(", ")}"
      }
      val parts = bundled ++ fetched
      if parts.isEmpty then "nothing to import" else parts.mkString(", ")

    private def document(raw: JobDetail.Raw): Option[Json] = Try(readFromString[Json](raw.shown)).toOption

    private def strings(values: Vector[Json]): Option[Vector[String]] =
      val texts: Vector[String] = values.flatMap(_.asString)
      Option.when(texts.size == values.size)(texts)

    private def vacuum(raw: JobDetail.Raw): Option[String] =
      for
        fields <- document(raw).flatMap(_.asObject)
        analyze <- fields("analyze").flatMap(_.asBoolean)
        listed <- fields("tables").flatMap(_.asArray)
        tables <- strings(listed)
      yield
        val operation = if analyze then "VACUUM (ANALYZE)" else "VACUUM"
        s"$operation of ${tables.mkString(", ")}"

    private def recheck(plan: JobDetail.RecheckJob): String =
      val scope = if JobDetail.RecheckJob.All.enabled(plan.all) then "every open item with a DOI"
      else s"up to ${plan.upTo.shown} ${if plan.upTo == JobDetail.RecheckJob.UpTo(1) then "due item" else "due items"}"
      val resumed = plan.resumes.fold("")(id => s" (resuming job ${id.shown})")
      s"the acquisition list's legal re-check of $scope$resumed"

  final case class Ingest(citekey: Citekey, sha256: Sha256, acquireItem: Option[Ingest.Item])
      derives KindlingsJsonValueCodec

  object Ingest:
    type Item = Item.T
    object Item extends Newtype[Int, Pure]

  type Id = Id.T
  object Id extends Newtype[String, Pure]

  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]:
    val Init: Kind = Kind("init")
    val PlacesFetch: Kind = Kind("places-fetch")
    val PlacesHierarchy: Kind = Kind("places-hierarchy")
    val SiteTypes: Kind = Kind("site-types")
    val BasemapFetch: Kind = Kind("basemap-fetch")
    val EventsImport: Kind = Kind("events-import")
    val EventsRederive: Kind = Kind("events-rederive")
    val EventsCandidates: Kind = Kind("events-candidates")

  type Status = Status.T
  object Status extends Newtype[String, Pure]:
    val Queued: Status = Status("queued")
    val Running: Status = Status("running")
    val Paused: Status = Status("paused")
    val Done: Status = Status("done")
    val Failed: Status = Status("failed")
    val Cancelled: Status = Status("cancelled")

  type Citekey = Citekey.T
  object Citekey extends Newtype[String, Pure]

  type Progress = Progress.T
  object Progress extends Newtype[String, Pure]

  type Sha256 = Sha256.T
  object Sha256 extends Newtype[String, Pure]

  type CreatedAt = CreatedAt.T
  object CreatedAt extends Newtype[String, Pure]

  type UpdatedAt = UpdatedAt.T
  object UpdatedAt extends Newtype[String, Pure]

  type AcquireItem = AcquireItem.T
  object AcquireItem extends Newtype[String, Pure]
