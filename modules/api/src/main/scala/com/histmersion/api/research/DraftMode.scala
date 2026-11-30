package com.histmersion
package api.research

import com.histmersion.api.WireEnumValues
import io.github.iltotore.iron.constraint.any.Pure

enum DraftMode(val wire: DraftMode.Wire) derives CanEqual:
  case Create extends DraftMode(DraftMode.Wire("create"))
  case Extend extends DraftMode(DraftMode.Wire("extend"))

object DraftMode:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure], EnumWire[DraftMode]:
    extension (wire: Wire) def normalised: Wire = Wire(wire.value.trim.toLowerCase(java.util.Locale.ROOT))
    extension (wire: Wire) def enumWire: WireEnumValues.Wire = WireEnumValues.Wire(wire.value)

  def parse(s: Wire): Option[DraftMode] = values.find(_.wire == s.normalised)
  given WireEnumValues[DraftMode]:
    def all: Array[DraftMode] = values
    def wire(e: DraftMode): WireEnumValues.Wire = e.wire.enumWire
    def fromWire(s: WireEnumValues.Wire): Option[DraftMode] = parse(Wire.of(s))
