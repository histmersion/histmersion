package com.histmersion.domain.catalogue.periods

import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem}
import com.histmersion.domain.kernel.time.Period
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

final case class HistoricalPeriod(
    id: HistoricalPeriod.Id,
    label: HistoricalPeriod.Label,
    authority: Option[HistoricalPeriod.Authority],
    period: Period,
    region: Option[HistoricalPeriod.Region],
    parentId: Option[HistoricalPeriod.Id],
    preset: Option[PresetRegion]
)

object HistoricalPeriod:
  type Id = Id.T
  object Id extends Newtype[String, Pure]:
    private[periods] def lifted(raw: String): Id = carry(raw)

  type Label = Label.T
  object Label extends Newtype[String, Pure]:
    private[periods] def lifted(raw: String): Label = carry(raw)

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
    case Orphaned(id: Id, parent: Id)
    case UnknownSource
    case UnreadableJson(detail: Malformed)
    case UnknownPreset(region: PresetRegion.Wire)
    case NotAYear(bound: Bound, reason: Malformed)
    case NoCollection(collections: Vector[Id], detail: Malformed)

    def outcome: Outcome = this match
      case Missing(_)         => Outcome.NotFound
      case Orphaned(_, _)     => Outcome.Usage
      case UnknownSource      => Outcome.Usage
      case UnreadableJson(_)  => Outcome.Usage
      case UnknownPreset(_)   => Outcome.Usage
      case NotAYear(_, _)     => Outcome.Usage
      case NoCollection(_, _) => Outcome.Usage
