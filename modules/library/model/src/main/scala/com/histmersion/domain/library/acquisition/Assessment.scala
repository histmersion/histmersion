package com.histmersion
package domain.library.acquisition

import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.sources.Source
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Instant, LocalDate}
import java.time.temporal.ChronoUnit
import java.util.Locale

final case class Assessment(
    asked: Work.Written,
    doi: Work.Doi,
    citekey: Option[Citekey],
    year: Option[Year],
    citedBy: Option[Work.Count],
    influential: Option[Source.Count],
    verdict: Assessment.Verdict,
    notices: Vector[Assessment.Notice],
    updates: Vector[Assessment.Update],
    checked: Option[Assessment.Checked],
    applied: Option[Source.Status],
    kept: Option[Source.Status]
):
  def recommendation: Assessment.Recommendation = Assessment.Recommendation.of(verdict, citedBy)
  def flagged: Assessment.Flag = verdict match
    case Assessment.Verdict.Retracted | Assessment.Verdict.Corrected => Assessment.Flag.Flagged
    case Assessment.Verdict.Current | Assessment.Verdict.LowImpact | Assessment.Verdict.Unassessed =>
      Assessment.Flag.Clear

object Assessment:
  enum Verdict(val wire: Verdict.Wire) derives CanEqual:
    case Retracted extends Verdict(Verdict.Wire("retracted"))
    case Corrected extends Verdict(Verdict.Wire("corrected"))
    case Current extends Verdict(Verdict.Wire("current"))
    case LowImpact extends Verdict(Verdict.Wire("low-impact"))
    case Unassessed extends Verdict(Verdict.Wire("unassessed"))

    def status: Option[Source.Status] = this match
      case Retracted              => Some(Source.Status.Retracted)
      case Corrected              => Some(Source.Status.Contested)
      case Current                => Some(Source.Status.Current)
      case LowImpact | Unassessed => None

  object Verdict:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

  enum Flag derives CanEqual:
    case Flagged, Clear

  enum Force derives CanEqual:
    case Force, Respect

  enum Recommendation derives CanEqual:
    case Exclude
    case Check
    case Keep(citedBy: Option[Work.Count])
    case Review(citedBy: Option[Work.Count])
    case Judge(citedBy: Option[Work.Count])

  object Recommendation:
    def of(verdict: Verdict, citedBy: Option[Work.Count]): Recommendation = verdict match
      case Verdict.Retracted  => Exclude
      case Verdict.Corrected  => Check
      case Verdict.Current    => Keep(citedBy)
      case Verdict.LowImpact  => Review(citedBy)
      case Verdict.Unassessed => Judge(citedBy)

  type Nature = Nature.T
  object Nature extends Newtype[String, Pure]:
    private[Assessment] def retracting(nature: Nature): Boolean =
      val word = unwrap(nature).toLowerCase(Locale.ROOT)
      word.contains("retraction") && !word.contains("reinstatement") || word.contains("withdrawal")

  type Reason = Reason.T
  object Reason extends Newtype[String, Pure]

  type Day = Day.T
  object Day extends Newtype[LocalDate, Pure]:
    def of(date: LocalDate): Day = carry(date)

  final case class Notice(nature: Option[Nature], reason: Option[Reason], date: Option[Day])

  final case class Update(kind: Option[Update.Kind], label: Option[Update.Label], doi: Option[Work.Doi])

  object Update:
    type Kind = Kind.T
    object Kind extends Newtype[String, Pure]:
      private val retracting = Set("retraction", "withdrawal", "removal")
      private val correcting = Set(
        "correction",
        "corrigendum",
        "erratum",
        "addendum",
        "expression_of_concern",
        "expression of concern",
        "partial_retraction",
        "partial retraction"
      )
      private[Assessment] def retracts(kind: Kind): Boolean =
        retracting.contains(unwrap(kind).trim.toLowerCase(Locale.ROOT))
      private[Assessment] def corrects(kind: Kind): Boolean =
        correcting.contains(unwrap(kind).trim.toLowerCase(Locale.ROOT))

    type Label = Label.T
    object Label extends Newtype[String, Pure]

  type Checked = Checked.T
  object Checked extends Newtype[Instant, Pure]:
    def of(clock: Clock): Checked = carry(clock.instant().truncatedTo(ChronoUnit.MICROS))

  final case class Settings(wellCited: Work.Count, lowCited: Work.Count, staleBefore: Year)

  final case class Record(
      citekey: Citekey,
      verdict: Verdict,
      notices: Vector[Notice],
      updates: Vector[Update],
      citedBy: Option[Work.Count],
      influential: Option[Source.Count],
      retracted: Flag
  )

  object Record:
    def apply(
        citekey: Citekey,
        verdict: Verdict,
        notices: Vector[Notice],
        updates: Vector[Update],
        citedBy: Option[Work.Count],
        influential: Option[Source.Count]
    ): Record = new Record(
      citekey,
      verdict,
      notices,
      updates,
      citedBy,
      influential,
      if verdict == Verdict.Retracted then Flag.Flagged else Flag.Clear
    )

  final case class Recorded(record: Record, checked: Checked)

  def verdict(
      notices: Vector[Notice],
      updates: Vector[Update],
      standing: Work.Standing,
      citedBy: Option[Work.Count],
      year: Option[Year],
      settings: Settings
  ): Verdict =
    val kinds = updates.flatMap(_.kind)
    if standing == Work.Standing.Retracted || notices.exists(_.nature.exists(Nature.retracting)) ||
      kinds.exists(Update.Kind.retracts)
    then Verdict.Retracted
    else if notices.nonEmpty || kinds.exists(Update.Kind.corrects) then Verdict.Corrected
    else
      citedBy match
        case None                                                     => Verdict.Unassessed
        case Some(count) if count.number >= settings.wellCited.number => Verdict.Current
        case Some(count) if count.number < settings.lowCited.number && year.exists(settings.staleBefore.follows) =>
          Verdict.LowImpact
        case Some(_) => Verdict.Current

  def decision(verdict: Verdict, current: Source.Status, force: Force): Option[Either[Source.Status, Source.Status]] =
    verdict.status.map(target =>
      if target == Source.Status.Retracted || force == Force.Force || current == Source.Status.Unassessed ||
        current == target
      then Right(target)
      else Left(current)
    )
