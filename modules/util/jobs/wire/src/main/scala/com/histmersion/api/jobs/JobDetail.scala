package com.histmersion.api.jobs

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class JobDetail(
    about: Option[JobDetail.About],
    basemap: Option[JobDetail.Raw],
    eventImport: Option[JobDetail.Raw],
    eventRederive: Option[JobDetail.Raw],
    events: Option[JobDetail.Raw],
    init: Option[InitPlan],
    media: Option[JobDetail.Raw],
    planHash: Option[JobDetail.Raw],
    recheck: Option[JobDetail.Raw],
    skippedPeriodCount: JobDetail.SkippedCount,
    skippedPeriods: Vector[SkippedPeriod],
    vacuum: Option[JobDetail.Raw]
) derives KindlingsJsonValueCodec,
      KindlingsSchema,
      CanEqual

object JobDetail:
  type About = About.T
  object About extends Newtype[String, Pure]

  type Raw = Raw.T
  object Raw extends Newtype[String, Pure]

  type SkippedCount = SkippedCount.T
  object SkippedCount extends Newtype[Int, Pure]
