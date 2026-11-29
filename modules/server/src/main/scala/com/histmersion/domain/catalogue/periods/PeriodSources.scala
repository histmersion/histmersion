package com.histmersion
package domain.catalogue.periods

import io.github.iltotore.iron.constraint.any.Pure

final case class PeriodSources(periodoUrl: PeriodSources.PeriodoUrl, collections: List[PeriodSources.Collections])

object PeriodSources:
  type PeriodoUrl = PeriodoUrl.T
  object PeriodoUrl extends Newtype[String, Pure]
  type Collections = Collections.T
  object Collections extends Newtype[String, Pure]
