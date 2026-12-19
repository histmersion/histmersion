package com.histmersion
package plugins.aihttp

import plugin.api.Json

import scala.language.experimental.captureChecking

final case class SchemaJson(json: Json):
  def objectTyped: SchemaJson =
    if json.asBoolean.isDefined then SchemaJson(Json.obj(Vector("type" -> Json.string("object")))).objectTyped
    else
      json.asObject match
        case None          => this
        case Some(object_) =>
          val fields = object_.fields
          val typed =
            if SchemaJson.has(fields, "type") then fields else SchemaJson.updated(fields, "type", Json.string("object"))
          val repaired =
            if SchemaJson.typeIs(typed, "object") && !SchemaJson.has(typed, "properties") && !SchemaJson.shaped(typed)
            then SchemaJson.updated(typed, "properties", Json.obj(Vector.empty))
            else typed
          SchemaJson(Json.obj(repaired))

  def closed: SchemaJson = SchemaJson(SchemaJson.close(json))

object SchemaJson:
  private def shapeKeywords: Vector[String] = Vector("$ref", "oneOf", "anyOf", "allOf", "discriminator")

  private def field(fields: Vector[(String, Json)], name: String): Option[Json] = fields.collectFirst {
    case (key, value) if key == name => value
  }

  private def has(fields: Vector[(String, Json)], name: String): Boolean = fields.exists(_._1 == name)

  private def typeIs(fields: Vector[(String, Json)], kind: String): Boolean =
    field(fields, "type").flatMap(_.asString).contains(kind)

  private def updated(fields: Vector[(String, Json)], name: String, value: Json): Vector[(String, Json)] =
    if has(fields, name) then fields.map((key, old) => if key == name then key -> value else key -> old)
    else fields :+ (name -> value)

  private def shaped(fields: Vector[(String, Json)]): Boolean =
    shapeKeywords.exists(has(fields, _)) || field(fields, "additionalProperties").exists(additional =>
      additional.asBoolean.forall(_ == true)
    )

  private def close(json: Json): Json =
    json.asArray match
      case Some(values) => Json.array(values.map(close))
      case None         =>
        json.asObject match
          case None          => json
          case Some(object_) =>
            val fields = object_.fields
            val recursed = fields.map((key, value) => key -> close(value))
            if typeIs(fields, "object") && has(fields, "properties") && !has(fields, "additionalProperties") then
              Json.obj(recursed :+ ("additionalProperties" -> Json.boolean(value = false)))
            else Json.obj(recursed)
