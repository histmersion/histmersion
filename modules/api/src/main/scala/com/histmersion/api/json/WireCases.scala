package com.histmersion
package api.json

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import com.histmersion.api.{WireEnum, WireEnumValues}
import sttp.tapir.Schema

trait WireCases[E <: reflect.Enum]:
  def values: Array[E]
  def spelled(e: E): WireEnumValues.Wire
  def folded(w: WireEnumValues.Wire): WireEnumValues.Wire

  given wireCases: WireEnumValues[E]:
    def all: Array[E] = values
    def wire(e: E): WireEnumValues.Wire = spelled(e)
    def fromWire(w: WireEnumValues.Wire): Option[E] = values.find(e => spelled(e) == folded(w))

  given wireCasesCodec: JsonValueCodec[E] = WireEnum.codec

  given wireCasesSchema: Schema[E] = WireEnum.schema
