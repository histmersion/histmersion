package com.histmersion.kernel.boundary.json

import com.github.plokhotnyuk.jsoniter_scala.core.{JsonKeyCodec, JsonReader, JsonValueCodec, JsonWriter}

final class Keyed[K](key: JsonKeyCodec[K]) extends JsonValueCodec[K]:
  def decodeValue(in: JsonReader, default: K): K =
    if !in.isNextToken('{'.toByte) then in.decodeError("expected an object")
    val read = key.decodeKey(in)
    in.skip()
    if !in.isNextToken('}'.toByte) then in.decodeError("expected exactly one key")
    read

  def encodeValue(value: K, out: JsonWriter): Unit =
    out.writeObjectStart()
    key.encodeKey(value, out)
    out.writeVal(1)
    out.writeObjectEnd()

  def nullValue: K = null.asInstanceOf[K]
