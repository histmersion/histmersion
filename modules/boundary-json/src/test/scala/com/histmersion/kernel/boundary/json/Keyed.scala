package com.histmersion.kernel.boundary.json

import com.github.plokhotnyuk.jsoniter_scala.core.{JsonKeyCodec, JsonReader, JsonValueCodec, JsonWriter}

final class Keyed[K](key: JsonKeyCodec[K]) extends JsonValueCodec[Option[K]]:
  def decodeValue(in: JsonReader, default: Option[K]): Option[K] =
    if !in.isNextToken('{'.toByte) then in.decodeError("expected an object")
    val read = key.decodeKey(in)
    in.skip()
    if !in.isNextToken('}'.toByte) then in.decodeError("expected exactly one key")
    Some(read)

  def encodeValue(value: Option[K], out: JsonWriter): Unit = value match
    case Some(written) =>
      out.writeObjectStart()
      key.encodeKey(written, out)
      out.writeVal(1)
      out.writeObjectEnd()
    case None => out.encodeError("expected exactly one key")

  def nullValue: Option[K] = None
