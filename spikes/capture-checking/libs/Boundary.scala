package spike.kernel.boundary

import com.github.plokhotnyuk.jsoniter_scala.core.{JsonReader, JsonValueCodec, JsonWriter}
import com.augustnagro.magnum.DbCodec
import sttp.tapir.Schema

import spike.kernel.Newtype

object NewtypeInstances:
  given string: JsonValueCodec[String] = new JsonValueCodec[String]:
    def nullValue: String = ""
    def decodeValue(in: JsonReader, default: String): String = in.readString(default)
    def encodeValue(x: String, out: JsonWriter): Unit = out.writeVal(x)

  def codec[A, C](n: Newtype[A, C])(using base: JsonValueCodec[A]): JsonValueCodec[n.T] =
    new JsonValueCodec[n.T]:
      def nullValue: n.T = n.parse(base.nullValue).getOrElse(n.parse(base.nullValue).toOption.get)
      def decodeValue(in: JsonReader, default: n.T): n.T =
        n.parse(base.decodeValue(in, base.nullValue)).fold(in.decodeError, identity)
      def encodeValue(x: n.T, out: JsonWriter): Unit = base.encodeValue(n.raw(x), out)

  def column[A, C](n: Newtype[A, C])(using base: DbCodec[A]): DbCodec[n.T] =
    base.biMap(raw => n.parse(raw).fold(problem => throw IllegalStateException(problem), identity), n.raw)

  def schema[A, C](n: Newtype[A, C])(using base: Schema[A]): Schema[n.T] = base.as[n.T]
