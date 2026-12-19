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

  def strict: SchemaJson =
    if json.asBoolean.isDefined then SchemaJson(Json.obj(Vector("type" -> Json.string("object")))).strict
    else SchemaJson(SchemaJson.strictRoot(SchemaJson.strictNode(json)))

object SchemaJson:
  private def shapeKeywords: Vector[String] = Vector("$ref", "oneOf", "anyOf", "allOf", "discriminator")

  private def namesToSchemas: Set[String] =
    Set("$defs", "definitions", "patternProperties", "dependentSchemas", "dependencies")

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

  private def strictNode(json: Json): Json =
    json.asArray match
      case Some(values) => Json.array(values.map(strictNode))
      case None         => json.asObject.fold(json)(object_ => strictObject(object_.fields))

  private def strictObject(fields: Vector[(String, Json)]): Json =
    val required = field(fields, "required").flatMap(_.asArray).fold(Set.empty[String])(_.flatMap(_.asString).toSet)
    val properties = field(fields, "properties").flatMap(_.asObject).map(_.fields)
    val rewritten = fields.map { (key, value) =>
      if key == "properties" then
        key -> value.asObject.fold(strictNode(value))(entries =>
          Json.obj(entries.fields.map { (name, schema) =>
            val folded = strictNode(schema)
            name -> (if required.contains(name) then folded else nullable(folded))
          })
        )
      else if namesToSchemas.contains(key) then
        key -> value.asObject.fold(strictNode(value))(entries =>
          Json.obj(entries.fields.map((name, schema) => name -> strictNode(schema)))
        )
      else key -> strictNode(value)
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
