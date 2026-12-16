package com.histmersion
package api.library.acquisition

import api.jobs.{JobDetail, JobInfo}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Rechecked(
    dryRun: Rechecked.DryRun,
    open: Candidate.Count,
    withDoi: Candidate.Count,
    due: Candidate.Count,
    allowance: Candidate.Count,
    closed: Candidate.Count,
    fetched: Candidate.Count,
    noCopy: Candidate.Count,
    failed: Candidate.Count,
    rows: Vector[Rechecked.Row],
    note: Option[Worklist.Label],
    job: Option[JobInfo]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Rechecked:
  type DryRun = DryRun.T
  object DryRun extends Newtype[Boolean, Pure]
  type All = All.T
  object All extends Newtype[Boolean, Pure]
  final case class Asked(
      dryRun: Option[DryRun],
      all: Option[All],
      limit: Option[Candidate.Limit],
      id: Option[Worklist.Id],
      by: Option[Worklist.Label]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Row(
      item: Worklist.Id,
      doi: Option[Candidate.Doi],
      action: Worklist.Label,
      detail: Worklist.Label,
      citekey: Option[Discovered.Citekey]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Detail(recheck: JobDetail.RecheckJob) derives KindlingsJsonValueCodec
  type Document = Document.T
  object Document extends Newtype[String, Pure]:
    def read(document: Document): Option[Detail] =
      try Some(readFromString[Detail](unwrap(document)))
      catch case _: JsonReaderException => None

    def of(detail: Detail): Document = carry(
      writeToString(
        JobDetail(
          about = None,
          basemap = None,
          eventImport = None,
          eventRederive = None,
          events = None,
          init = None,
          mergeApply = None,
          media = None,
          planHash = None,
          recheck = Some(detail.recheck),
          skippedPeriodCount = JobDetail.SkippedCount(0),
          skippedPeriods = Vector.empty,
          vacuum = None
        )
      )
    )
