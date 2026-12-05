package com.histmersion.kernel.boundary.json

import com.github.plokhotnyuk.jsoniter_scala.core.{JsonKeyCodec, JsonReader, JsonValueCodec, JsonWriter}
import com.histmersion.kernel.{Newtype, Refusal}
import io.github.iltotore.iron.constraint.any.Pure
import java.time.{Instant, LocalDate}
import java.util.UUID
import sttp.tapir.{Codec, CodecFormat, Schema}

object NewtypeJson:
  given value: [T, A, C] => (lift: Newtype.Lift[T, A, C], base: JsonValueCodec[A]) => JsonValueCodec[T]:
    def decodeValue(in: JsonReader, default: T): T =
      lift.parse(base.decodeValue(in, base.nullValue)) match
        case Right(parsed) => parsed
        case Left(refusal) => in.decodeError(refused(refusal))
    def encodeValue(newtype: T, out: JsonWriter): Unit = base.encodeValue(lift.raw(newtype), out)
    def nullValue: T = null.asInstanceOf[T]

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

  given string: JsonValueCodec[String]:
    def decodeValue(in: JsonReader, default: String): String =
      if in.isNextToken('"'.toByte) then
        in.rollbackToken()
        in.readString(default)
      else in.decodeError("expected a string")
    def encodeValue(raw: String, out: JsonWriter): Unit = out.writeVal(raw)
    def nullValue: String = null.asInstanceOf[String]

  given int: JsonValueCodec[Int]:
    def decodeValue(in: JsonReader, default: Int): Int = in.readInt()
    def encodeValue(raw: Int, out: JsonWriter): Unit = out.writeVal(raw)
    def nullValue: Int = 0

  given long: JsonValueCodec[Long]:
    def decodeValue(in: JsonReader, default: Long): Long = in.readLong()
    def encodeValue(raw: Long, out: JsonWriter): Unit = out.writeVal(raw)
    def nullValue: Long = 0L

  given double: JsonValueCodec[Double]:
    def decodeValue(in: JsonReader, default: Double): Double = in.readDouble()
    def encodeValue(raw: Double, out: JsonWriter): Unit = out.writeVal(raw)
    def nullValue: Double = 0d

  given boolean: JsonValueCodec[Boolean]:
    def decodeValue(in: JsonReader, default: Boolean): Boolean = in.readBoolean()
    def encodeValue(raw: Boolean, out: JsonWriter): Unit = out.writeVal(raw)
    def nullValue: Boolean = false

  given uuid: JsonValueCodec[UUID]:
    def decodeValue(in: JsonReader, default: UUID): UUID = in.readUUID(default)
    def encodeValue(raw: UUID, out: JsonWriter): Unit = out.writeVal(raw)
    def nullValue: UUID = null.asInstanceOf[UUID]

  given instant: JsonValueCodec[Instant]:
    def decodeValue(in: JsonReader, default: Instant): Instant = in.readInstant(default)
    def encodeValue(raw: Instant, out: JsonWriter): Unit = out.writeVal(raw)
    def nullValue: Instant = null.asInstanceOf[Instant]

  given localDate: JsonValueCodec[LocalDate]:
    def decodeValue(in: JsonReader, default: LocalDate): LocalDate = in.readLocalDate(default)
    def encodeValue(raw: LocalDate, out: JsonWriter): Unit = out.writeVal(raw)
    def nullValue: LocalDate = null.asInstanceOf[LocalDate]

  given stringKey: JsonKeyCodec[String]:
    def decodeKey(in: JsonReader): String = in.readKeyAsString()
    def encodeKey(raw: String, out: JsonWriter): Unit = out.writeKey(raw)

  given longKey: JsonKeyCodec[Long]:
    def decodeKey(in: JsonReader): Long = in.readKeyAsLong()
    def encodeKey(raw: Long, out: JsonWriter): Unit = out.writeKey(raw)
