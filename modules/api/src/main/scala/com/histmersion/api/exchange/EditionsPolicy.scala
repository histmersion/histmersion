package com.histmersion
package api.exchange

import com.histmersion.api.WireEnumValues
import io.github.iltotore.iron.constraint.any.Pure

enum EditionsPolicy:
  /** Merge them (the year issue then takes the earliest year). */
  case Merge

  /** Keep them as two sources. */
  case Separate

object EditionsPolicy:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]

  given WireEnumValues[EditionsPolicy]:
    def all: Array[EditionsPolicy] = values
    def wire(e: EditionsPolicy): WireEnumValues.Wire = WireEnumValues.Wire.ofName(e)
    def fromWire(s: WireEnumValues.Wire): Option[EditionsPolicy] =
      values.find(s.trimmed.spells(_))
