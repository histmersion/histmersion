package com.histmersion
package domain.research

import io.github.iltotore.iron.constraint.any.Pure

enum CritiqueState(val wire: CritiqueState.Wire) derives CanEqual:
  case Addressed extends CritiqueState(CritiqueState.Wire("addressed"))
  case Reasoned extends CritiqueState(CritiqueState.Wire("reasoned"))
  case Open extends CritiqueState(CritiqueState.Wire("open"))

object CritiqueState:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]
