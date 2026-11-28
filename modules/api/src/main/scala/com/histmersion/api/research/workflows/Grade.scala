package com.histmersion
package api.research.workflows

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import com.histmersion.api.{WireEnum, WireEnumValues}
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema

enum Grade(val wire: Grade.Wire) derives CanEqual:
  case Pass extends Grade(Grade.Wire("PASS"))
  case Minor extends Grade(Grade.Wire("MINOR"))
  case Major extends Grade(Grade.Wire("MAJOR"))

object Grade:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]

  given WireEnumValues[Grade]:
    def all: Array[Grade] = values
    def wire(e: Grade): WireEnumValues.Wire = WireEnumValues.Wire.of(e.wire)
    def fromWire(s: WireEnumValues.Wire): Option[Grade] =
      values.find(e => WireEnumValues.Wire.of(e.wire) == s.uppered)
  given JsonValueCodec[Grade] = WireEnum.codec
  given Schema[Grade] = WireEnum.schema
