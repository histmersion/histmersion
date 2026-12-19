package com.histmersion
package plugin.api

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

  /** This JSON Schema in the strict form OpenAI's structured outputs accept (`strict: true`): every object closed
    * (`additionalProperties: false`) and listing all its properties as required, each formerly optional property made
    * nullable (`["string","null"]`, a `null` added to its `enum`, or `anyOf` with `{"type":"null"}`), `$defs` and the
    * other named-schema maps rewritten alike, a boolean schema or a bare root made an empty object. A `discriminator`
    * object stays open. Pure and idempotent; a value that is no schema comes back unchanged.
    */
  def strictSchema: Json =
    if asBoolean.isDefined then Json.obj(Vector("type" -> Json.string("object"))).strictSchema
    else strictRoot(strictNode(this))

  private def shapeKeywords: Vector[String] = Vector("$ref", "oneOf", "anyOf", "allOf", "discriminator")

  private def namesToSchemas: Set[String] =
    Set("$defs", "definitions", "patternProperties", "dependentSchemas", "dependencies")

  private def field(fields: Vector[(String, Json)], name: String): Option[Json] = fields.collectFirst {
    case (key, found) if key == name => found
  }

  private def has(fields: Vector[(String, Json)], name: String): Boolean = fields.exists(_._1 == name)

  private def typeIs(fields: Vector[(String, Json)], kind: String): Boolean =
    field(fields, "type").flatMap(_.asString).contains(kind)

  private def updated(fields: Vector[(String, Json)], name: String, replacement: Json): Vector[(String, Json)] =
    if has(fields, name) then fields.map((key, old) => if key == name then key -> replacement else key -> old)
    else fields :+ (name -> replacement)

  private def shaped(fields: Vector[(String, Json)]): Boolean =
    shapeKeywords.exists(has(fields, _)) || field(fields, "additionalProperties").exists(additional =>
      additional.asBoolean.forall(_ == true)
    )

  private def strictNode(json: Json): Json =
    json.asArray match
      case Some(values) => Json.array(values.map(strictNode))
      case None         => json.asObject.fold(json)(object_ => strictObject(object_.fields))

  private def strictObject(fields: Vector[(String, Json)]): Json =
    val required = field(fields, "required").flatMap(_.asArray).fold(Set.empty[String])(_.flatMap(_.asString).toSet)
    val properties = field(fields, "properties").flatMap(_.asObject).map(_.fields)
    val rewritten = fields.map { (key, schema) =>
      if key == "properties" then
        key -> schema.asObject.fold(strictNode(schema))(entries =>
          Json.obj(entries.fields.map { (name, property) =>
            val folded = strictNode(property)
            name -> (if required.contains(name) then folded else nullable(folded))
          })
        )
      else if namesToSchemas.contains(key) then
        key -> schema.asObject.fold(strictNode(schema))(entries =>
          Json.obj(entries.fields.map((name, named) => name -> strictNode(named)))
        )
      else key -> strictNode(schema)
    }
    val closes = (has(fields, "properties") || typeIs(fields, "object")) && !has(fields, "discriminator")
    val requiring = properties.filter(_.nonEmpty).map(_.map(_._1))
    val removed = rewritten.filterNot((key, _) =>
      (closes && key == "additionalProperties") || (requiring.isDefined && key == "required")
    )
    val added = Vector("additionalProperties" -> Json.boolean(value = false)).filter(_ => closes) ++
      requiring.toVector.map(names => "required" -> Json.array(names.map(Json.string)))
    val all = added ++ removed
    val propertyless = typeIs(fields, "object") && !has(fields, "properties") && !shaped(fields)
    Json.obj(if propertyless then all :+ ("properties" -> Json.obj(Vector.empty)) else all)

  private def nullable(schema: Json): Json =
    schema.asObject.fold(schema) { object_ =>
      val fields = object_.fields
      field(fields, "type") match
        case Some(kind) if kind.asString.isDefined =>
          if kind.asString.contains("null") then schema
          else Json.obj(nullEnum(updated(fields, "type", Json.array(Vector(kind, Json.string("null"))))))
        case Some(kind) if kind.asArray.isDefined =>
          val kinds = kind.asArray.getOrElse(Vector.empty)
          if kinds.exists(_.asString.contains("null")) then schema
          else Json.obj(nullEnum(updated(fields, "type", Json.array(kinds :+ Json.string("null")))))
        case _ =>
          val nullType = Json.obj(Vector("type" -> Json.string("null"))).render
          val already = field(fields, "anyOf").flatMap(_.asArray).exists(_.exists(_.render == nullType))
          if already then schema
          else Json.obj(Vector("anyOf" -> Json.array(Vector(schema, Json.obj(Vector("type" -> Json.string("null")))))))
    }

  private def nullEnum(fields: Vector[(String, Json)]): Vector[(String, Json)] =
    field(fields, "enum").flatMap(_.asArray) match
      case Some(values) if !values.exists(_.isNull) => updated(fields, "enum", Json.array(values :+ Json.nullValue))
      case Some(_) | None                           => fields

  private def strictRoot(json: Json): Json =
    json.asObject match
      case Some(object_)
          if !has(object_.fields, "properties") && !has(object_.fields, "type") &&
            !shapeKeywords.exists(has(object_.fields, _)) =>
        Json.obj(
          updated(
            updated(updated(object_.fields, "type", Json.string("object")), "properties", Json.obj(Vector.empty)),
            "additionalProperties",
            Json.boolean(value = false)
          )
        )
      case Some(_) | None => json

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
