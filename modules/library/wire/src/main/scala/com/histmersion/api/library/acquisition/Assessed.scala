package com.histmersion.api.library.acquisition

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.api.kernel.time.Year
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import java.time.{Instant, LocalDate}

final case class Assessed(
    applied: Option[Discovered.Text],
    checkedAt: Option[Assessed.Checked],
    citedByCount: Option[Discovered.Count],
    citekey: Option[Discovered.Citekey],
    crossrefUpdates: Vector[Assessed.Update],
    doi: Option[Discovered.Doi],
    flagged: Assessed.Flagged,
    influentialCitations: Option[Discovered.Count],
    isRetracted: Discovered.Retracted,
    kept: Option[Discovered.Text],
    recommendation: Discovered.Text,
    retractionWatch: Vector[Assessed.Notice],
    target: Discovered.Text,
    verdict: Assessed.Verdict,
    year: Option[Year]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Assessed:
  enum Verdict derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("retracted") case Retracted
    @named("corrected") case Corrected
    @named("current") case Current
    @named("low-impact") case LowImpact
    @named("unassessed") case Unassessed

  type Checked = Checked.T
  object Checked extends Newtype[Instant, Pure]
  type Day = Day.T
  object Day extends Newtype[LocalDate, Pure]
  type Flagged = Flagged.T
  object Flagged extends Newtype[Boolean, Pure]
  type Force = Force.T
  object Force extends Newtype[Boolean, Pure]
  type Running = Running.T
  object Running extends Newtype[Boolean, Pure]

  final case class Update(doi: Option[Discovered.Doi], kind: Option[Discovered.Text], label: Option[Discovered.Text])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Notice(date: Option[Day], nature: Option[Discovered.Text], reason: Option[Discovered.Text])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Mirror(
      error: Option[Discovered.Text],
      rows: Discovered.Count,
      running: Running,
      source: Discovered.Text
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
