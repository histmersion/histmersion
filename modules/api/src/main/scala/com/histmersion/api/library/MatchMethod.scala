package com.histmersion
package api.library

import com.histmersion.api.WireEnumValues
import io.github.iltotore.iron.constraint.any.Pure

enum MatchMethod:
  case Uid

  case Ledger

  case StrongKey

  case Score

  case Unmatched

object MatchMethod:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]

  given WireEnumValues[MatchMethod]:
    def all: Array[MatchMethod] = values
    def wire(e: MatchMethod): WireEnumValues.Wire = WireEnumValues.Wire.ofName(e)
    def fromWire(s: WireEnumValues.Wire): Option[MatchMethod] = values.find(s.trimmed.spells(_))
