package com.histmersion
package domain.catalogue.periods

import domain.kernel.problem.{Outcome, Problem as KernelProblem}
import domain.kernel.time.Period
import kernel.Newtype
import util.data.exchange.{Fingerprint, Span}

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

final case class HistoricalPeriod(
    id: HistoricalPeriod.Id,
    label: HistoricalPeriod.Label,
    authority: Option[HistoricalPeriod.Authority],
    period: Span,
    region: Option[HistoricalPeriod.Region],
    parentId: Option[HistoricalPeriod.Id],
    preset: Option[PresetRegion]
):
  def matches(other: HistoricalPeriod): HistoricalPeriod.Match =
    if HistoricalPeriod.Label.matchKey(label) == HistoricalPeriod.Label.matchKey(other.label) &&
      period.overlaps(other.period) == Span.Overlap.Yes
    then HistoricalPeriod.Match.Same
    else HistoricalPeriod.Match.Different

  def equivalent(other: HistoricalPeriod): HistoricalPeriod.Match =
    if period == other.period && Fingerprint.of(Fingerprint.Text.lift.carried(label)) == Fingerprint.of(
        Fingerprint.Text.lift.carried(other.label)
      )
    then HistoricalPeriod.Match.Same
    else HistoricalPeriod.Match.Different

object HistoricalPeriod:
  def apply(
      id: Id,
      label: Label,
      authority: Option[Authority],
      period: Period,
      region: Option[Region],
      parentId: Option[Id],
      preset: Option[PresetRegion]
  ): HistoricalPeriod = new HistoricalPeriod(id, label, authority, Span.of(period), region, parentId, preset)

  enum Match derives CanEqual:
    case Same, Different
  type Id = Id.T
  object Id extends Newtype[String, Pure]:
    private[periods] def lifted(raw: String): Id = carry(raw)

  type Label = Label.T
  object Label extends Newtype[String, Pure]:
    private[periods] def lifted(raw: String): Label = carry(raw)
    private[periods] def compare(left: Label, right: Label): Int =
      val a = unwrap(left).codePoints().iterator()
      val b = unwrap(right).codePoints().iterator()
      var result = 0
      while result == 0 && a.hasNext && b.hasNext do result = Integer.compare(a.nextInt(), b.nextInt())
      if result != 0 then result else if a.hasNext then 1 else if b.hasNext then -1 else 0

    private[periods] def matchKey(label: Label): Label =
      carry(unwrap(label).toLowerCase(Locale.ROOT).replaceAll("\\b(of|the|and)\\b", "").replaceAll("[^a-z0-9]+", ""))

  type Authority = Authority.T
  object Authority extends Newtype[String, Pure]:
    private[periods] def lifted(raw: String): Authority = carry(raw)

  type Region = Region.T
  object Region extends Newtype[String, Pure]:
    private[periods] def lifted(raw: String): Region = carry(raw)

  type Malformed = Malformed.T
  object Malformed extends Newtype[String, Pure]:
    private[periods] def lifted(raw: String): Malformed = carry(raw)

  type Bound = Bound.T
  object Bound extends Newtype[String, Pure]:
    private[periods] def lifted(raw: String): Bound = carry(raw)

  enum Problem extends KernelProblem derives CanEqual:
    case Missing(id: Id)
    case Unbounded(id: Id)
    case Orphaned(id: Id, parent: Id)
    case UnknownSource
    case UnreadableJson(detail: Malformed)
    case UnknownPreset(region: PresetRegion.Wire)
    case NotAYear(bound: Bound, reason: Malformed)
    case NoCollection(collections: Vector[Id], detail: Malformed)

    def outcome: Outcome = this match
      case Missing(_)         => Outcome.NotFound
      case Unbounded(_)       => Outcome.Refused
      case Orphaned(_, _)     => Outcome.Usage
      case UnknownSource      => Outcome.Usage
      case UnreadableJson(_)  => Outcome.Usage
      case UnknownPreset(_)   => Outcome.Usage
      case NotAYear(_, _)     => Outcome.Usage
      case NoCollection(_, _) => Outcome.Usage
