package com.histmersion
package api.research
import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import sttp.tapir.Schema
import com.histmersion.api.WireEnumValues
import com.histmersion.api.WireEnum
import com.histmersion.api.given
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

enum CritiqueState(val wire: CritiqueState.Wire) derives CanEqual:
  case Addressed extends CritiqueState(CritiqueState.Wire("addressed"))
  case Reasoned extends CritiqueState(CritiqueState.Wire("reasoned"))
  case Open extends CritiqueState(CritiqueState.Wire("open"))

@tolerated(LintRule.Derives, "pending G18 (derives instead of hand-written givens)")
object CritiqueState:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure], EnumWire[CritiqueState]:
    extension (wire: Wire) def normalised: Wire = Wire(wire.value.trim.toLowerCase(java.util.Locale.ROOT))
    extension (wire: Wire) def enumWire: WireEnumValues.Wire = WireEnumValues.Wire(wire.value)

  def parse(s: Wire): Option[CritiqueState] = values.find(_.wire == s.normalised)
  given WireEnumValues[CritiqueState]:
    def all: Array[CritiqueState] = values
    def wire(e: CritiqueState): WireEnumValues.Wire = e.wire.enumWire
    def fromWire(s: WireEnumValues.Wire): Option[CritiqueState] = parse(Wire.of(s))
  given JsonValueCodec[CritiqueState] = WireEnum.codec
  given Schema[CritiqueState] = WireEnum.schema
