package com.histmersion.domain.catalogue.periods

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

final case class SkippedPeriod(
    id: HistoricalPeriod.Id,
    label: HistoricalPeriod.Label,
    reason: SkippedPeriod.Reason,
    detail: SkippedPeriod.Detail
)

object SkippedPeriod:
  enum Reason derives CanEqual:
    case NoSpan, EndsBeforeStart, OutOfRange, ImplausibleSpan

  type Detail = Detail.T
  object Detail extends Newtype[String, Pure]:
    private[periods] def lifted(raw: String): Detail = carry(raw)
