package com.histmersion.domain.library.findings

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.database.ReadTx
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.geo.LatLon
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.kernel.time.Period
import com.histmersion.domain.library.Citekey
import com.histmersion.kernel.Newtype
import com.histmersion.util.identity.{Origin, Record}
import io.github.iltotore.iron.constraint.any.Pure
import java.time.Instant
import java.time.temporal.ChronoUnit

final case class Finding(
    id: Finding.Id,
    uid: Id[Record],
    citekey: Citekey,
    claim: Finding.Claim,
    region: Option[Finding.Region],
    point: Option[LatLon],
    period: Option[Period],
    periodName: Option[Finding.PeriodName],
    tags: Vector[Finding.Tag],
    confidence: Option[Finding.Confidence],
    significance: Option[Finding.Significance],
    creator: Creator,
    created: Option[Finding.Time],
    updated: Finding.Time,
    origin: Id[Origin]
)

object Finding:
  type Id = Id.T
  object Id extends Newtype[String, Pure]

  type Claim = Claim.T
  object Claim extends Newtype[String, Pure]

  type Region = Region.T
  object Region extends Newtype[String, Pure]

  type PeriodName = PeriodName.T
  object PeriodName extends Newtype[String, Pure]

  type Tag = Tag.T
  object Tag extends Newtype[String, Pure]

  type Time = Time.T
  object Time extends Newtype[Instant, Pure]:
    extension (time: Time) def toTheSecond: Time = carry(unwrap(time).truncatedTo(ChronoUnit.SECONDS))

  enum Confidence derives CanEqual:
    case High, Medium, Low, Contested

  enum Significance derives CanEqual:
    case Mention, Discussion, Analysis, PrimaryTopic

  trait Repository:
    def ofSource(citekey: Citekey)(using ReadTx): Either[Problems, Vector[Finding]]
