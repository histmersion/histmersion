package com.histmersion
package api.jobs

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.encodedName

final case class JobDetail(
    about: Option[JobDetail.About],
    basemap: Option[JobDetail.Raw],
    eventImport: Option[EventImportReport],
    eventRederive: Option[EventRederiveReport],
    events: Option[JobDetail.Raw],
    init: Option[InitPlan],
    mergeApply: Option[JobDetail.Raw],
    media: Option[JobDetail.Raw],
    planHash: Option[JobDetail.Raw],
    recheck: Option[JobDetail.RecheckJob],
    skippedPeriodCount: JobDetail.SkippedCount,
    skippedPeriods: Vector[SkippedPeriod],
    vacuum: Option[JobDetail.Vacuum]
) derives KindlingsJsonValueCodec,
      KindlingsSchema,
      CanEqual

object JobDetail:
  @encodedName("VacuumPlan")
  final case class Vacuum(
      analyze: Vacuum.Analyze,
      tables: Vector[Vacuum.Table]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema,
        CanEqual

  object Vacuum:
    type Analyze = Analyze.T
    object Analyze extends Newtype[Boolean, Pure]
    type Table = Table.T
    object Table extends Newtype[String, Pure]

  final case class RecheckJob(
      all: RecheckJob.All,
      upTo: RecheckJob.UpTo,
      since: RecheckJob.Since,
      by: RecheckJob.By,
      resumes: Option[RecheckJob.Resumes]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema,
        CanEqual
  object RecheckJob:
    type All = All.T
    object All extends Newtype[Boolean, Pure]:
      private[jobs] def enabled(all: All): Boolean = unwrap(all)
    type UpTo = UpTo.T
    object UpTo extends Newtype[Long, Pure]:
      def counted(count: Count): UpTo = carry(Count.widened(count))
      def count(value: UpTo): Option[Count] =
        Option.when(unwrap(value) >= 0L && unwrap(value) <= Int.MaxValue.toLong)(Count.narrowed(unwrap(value)))
      type Count = Count.T
      object Count extends Newtype[Int, Pure]:
        private[UpTo] def widened(count: Count): Long = unwrap(count).toLong
        private[UpTo] def narrowed(value: Long): Count = carry(value.toInt)
    type Since = Since.T
    object Since extends Newtype[String, Pure]
    type By = By.T
    object By extends Newtype[String, Pure]
    type Resumes = Resumes.T
    object Resumes extends Newtype[String, Pure]

  type About = About.T
  object About extends Newtype[String, Pure]

  type Raw = Raw.T
  object Raw extends Newtype[String, Pure]

  type SkippedCount = SkippedCount.T
  object SkippedCount extends Newtype[Int, Pure]
