package com.histmersion.plugin.api

import com.github.plokhotnyuk.jsoniter_scala.core.{
  readFromArray,
  readFromString,
  writeToArray,
  writeToString,
  JsonReaderException
}
import hearth.kindlings.jsoniterjson.{Json as Ast, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import scala.caps.assumeSafe
import scala.language.experimental.captureChecking

@assumeSafe
final class Json private (private val value: Ast):
  def isNull: Boolean = value.isNull
  def asBoolean: Option[Boolean] = value.asBoolean
  def asString: Option[String] = value.asString
  def asInt: Option[Int] = value.asNumber.flatMap(_.toInt)
  def asLong: Option[Long] = value.asNumber.flatMap(_.toLong)
  def asDecimal: Option[BigDecimal] = value.asNumber.flatMap(_.toBigDecimal)
  def asArray: Option[Vector[Json]] = value.asArray.map(_.map(new Json(_)))
  def asObject: Option[Json.Fields] = value.asObject.map(new Json.Fields(_))
  def render: String = writeToString(value)
  def bytes: IArray[Byte] = IArray.from(writeToArray(value))

@assumeSafe
object Json:
  def parse(bytes: IArray[Byte]): Either[Plugin.Failure, Json] =
    try Right(new Json(readFromArray[Ast](bytes.iterator.toArray)))
    catch case _: JsonReaderException => Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))

  def parse(text: String): Either[Plugin.Failure, Json] =
    try Right(new Json(readFromString[Ast](text)))
    catch case _: JsonReaderException => Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))

  def nullValue: Json = new Json(Ast.Null)
  def boolean(value: Boolean): Json = new Json(Ast.fromBoolean(value))
  def string(value: String): Json = new Json(Ast.fromString(value))
  def number(value: BigDecimal): Json = new Json(Ast.fromBigDecimal(value))
  def array(values: Vector[Json]): Json = new Json(Ast.fromValues(values.map(_.value)))
  def obj(fields: Vector[(String, Json)]): Json = new Json(
    Ast.fromJsonObject(JsonObject(fields.map((key, json) => key -> json.value)))
  )

  @assumeSafe
  final class Fields private[Json] (private val value: JsonObject):
    def apply(name: String): Option[Json] = value(name).map(new Json(_))
    def fields: Vector[(String, Json)] = value.fields.map((name, json) => name -> new Json(json))
