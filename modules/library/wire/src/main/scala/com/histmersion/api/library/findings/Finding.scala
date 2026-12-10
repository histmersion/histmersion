package com.histmersion.api.library.findings

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.api.kernel.creator.Creation
import com.histmersion.api.kernel.time.Year
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import java.time.Instant
import java.util.UUID

final case class Finding(
    uid: Finding.Uid,
    claim: Finding.Claim,
    regionName: Option[Finding.Region],
    lat: Option[Finding.Degrees],
    lon: Option[Finding.Degrees],
    periodStart: Option[Year],
    periodEnd: Option[Year],
    periodName: Option[Finding.PeriodName],
    tags: Vector[Finding.Tag],
    confidence: Option[Finding.Confidence],
    significance: Option[Finding.Significance],
    creator: Creation,
    createdAt: Option[Finding.At]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Finding:
  import com.histmersion.api.kernel.WireConfig.Strict.given

  final case class Input(
      claim: Claim,
      region: Option[Region],
      lon: Option[Degrees],
      lat: Option[Degrees],
      periodStart: Option[Year],
      periodEnd: Option[Year],
      periodName: Option[PeriodName],
      tags: Option[Vector[Tag]],
      confidence: Option[Confidence],
      significance: Option[Significance]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  type Id = Id.T
  object Id extends Newtype[String, Pure]

  type Uid = Uid.T
  object Uid extends Newtype[UUID, Pure]

  type Claim = Claim.T
  object Claim extends Newtype[String, Pure]

  type Region = Region.T
  object Region extends Newtype[String, Pure]

  type Degrees = Degrees.T
  object Degrees extends Newtype[Double, Pure]

  type PeriodName = PeriodName.T
  object PeriodName extends Newtype[String, Pure]

  type Tag = Tag.T
  object Tag extends Newtype[String, Pure]

  type At = At.T
  object At extends Newtype[Instant, Pure]

  enum Confidence derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("high") case High
    @named("medium") case Medium
    @named("low") case Low
    @named("contested") case Contested

  enum Significance derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("mention") case Mention
    @named("discussion") case Discussion
    @named("analysis") case Analysis
    @named("primary_topic") case PrimaryTopic
