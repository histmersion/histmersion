package com.histmersion
package api.research
import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import sttp.tapir.Schema
import com.histmersion.api.WireEnumValues
import com.histmersion.api.WireEnum
import com.histmersion.api.given
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

enum DriftKind(val wire: DriftKind.Wire) derives CanEqual:
  case Unplaced extends DriftKind(DriftKind.Wire("unplaced"))

  case ReasonForCited extends DriftKind(DriftKind.Wire("reason-for-cited"))

  case ReasonOutside extends DriftKind(DriftKind.Wire("reason-outside-filter"))

@tolerated(LintRule.Derives, "pending G18 (derives instead of hand-written givens)")
object DriftKind:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure], EnumWire[DriftKind]:
    extension (wire: Wire) def enumWire: WireEnumValues.Wire = WireEnumValues.Wire(wire.value)
    extension (wire: Wire) def normalised: Wire = Wire(wire.value.trim.toLowerCase(java.util.Locale.ROOT))

  given WireEnumValues[DriftKind]:
    def all: Array[DriftKind] = values
    def wire(e: DriftKind): WireEnumValues.Wire = e.wire.enumWire
    def fromWire(s: WireEnumValues.Wire): Option[DriftKind] = values.find(_.wire == Wire.of(s).normalised)
  given JsonValueCodec[DriftKind] = WireEnum.codec
  given Schema[DriftKind] = WireEnum.schema
