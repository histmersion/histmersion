package com.histmersion
package kernel.boundary.json

import kernel.{Newtype, Refusal}

import com.github.plokhotnyuk.jsoniter_scala.core.{JsonKeyCodec, JsonReader, JsonValueCodec, JsonWriter}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.JsonValueCodecExtensions.*
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.{Codec, CodecFormat, Schema}

import java.time.{Instant, LocalDate}
import java.util.UUID

object NewtypeJson:
  given value: [T, A, C] => (lift: Newtype.Lift[T, A, C], base: JsonValueCodec[A]) => JsonValueCodec[T] =
    base.mapDecode(raw => lift.parse(raw).left.map(refused))(lift.raw)

  given key: [T, A, C] => (lift: Newtype.Lift[T, A, C], base: JsonKeyCodec[A]) => JsonKeyCodec[T]:
    def decodeKey(in: JsonReader): T =
      lift.parse(base.decodeKey(in)) match
        case Right(parsed) => parsed
        case Left(refusal) => in.decodeError(refused(refusal))
    def encodeKey(newtype: T, out: JsonWriter): Unit = base.encodeKey(lift.raw(newtype), out)

  given schema: [T, A, C] => (lift: Newtype.Lift[T, A, C], base: Schema[A]) => Schema[T] = base.as[T]

  given text: [T, A] => (lift: Newtype.Lift[T, A, Pure], base: Codec[String, A, CodecFormat.TextPlain])
    => Codec[String, T, CodecFormat.TextPlain] =
    base.map(raw => lift.carry(raw))(lift.raw)

  private def refused[T](refusal: Refusal[T]): String = s"${refusal.newtype.text}: ${refusal.reason.text}"

  given string: JsonValueCodec[String] = summon[KindlingsJsonValueCodec[String]]

  given int: JsonValueCodec[Int] = summon[KindlingsJsonValueCodec[Int]]

  given long: JsonValueCodec[Long] = summon[KindlingsJsonValueCodec[Long]]

  given double: JsonValueCodec[Double] = summon[KindlingsJsonValueCodec[Double]]

  given decimal: JsonValueCodec[BigDecimal] = summon[KindlingsJsonValueCodec[BigDecimal]]

  given boolean: JsonValueCodec[Boolean] = summon[KindlingsJsonValueCodec[Boolean]]

  given uuid: JsonValueCodec[UUID] = summon[KindlingsJsonValueCodec[UUID]]

  given instant: JsonValueCodec[Instant] = summon[KindlingsJsonValueCodec[Instant]]

  given localDate: JsonValueCodec[LocalDate] = summon[KindlingsJsonValueCodec[LocalDate]]

  given stringKey: JsonKeyCodec[String]:
    def decodeKey(in: JsonReader): String = in.readKeyAsString()
    def encodeKey(raw: String, out: JsonWriter): Unit = out.writeKey(raw)

  given longKey: JsonKeyCodec[Long]:
    def decodeKey(in: JsonReader): Long = in.readKeyAsLong()
    def encodeKey(raw: Long, out: JsonWriter): Unit = out.writeKey(raw)
