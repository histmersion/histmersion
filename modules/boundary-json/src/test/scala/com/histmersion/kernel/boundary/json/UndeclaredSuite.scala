package com.histmersion.kernel.boundary.json

import munit.FunSuite
import sttp.tapir.{FieldName, Schema, SchemaType}

final class UndeclaredSuite extends FunSuite:
  private def product(fields: (String, Schema[?])*): Schema[Unit] =
    Schema(
      SchemaType.SProduct[Unit](
        fields.toList.map((name, schema) =>
          SchemaType.SProductField[Unit, Any](FieldName(name), schema.as[Any], _ => None)
        )
      )
    )

  private val tags = product("add" -> Schema.schemaForString.asIterable[List], "remove" -> Schema.schemaForString)
  private val metadata = product("title" -> Schema.schemaForString.asOption, "status" -> Schema.schemaForString)
  private val finding = product("claim" -> Schema.schemaForString)
  private val patch = product(
    "metadata" -> metadata.asOption,
    "tags" -> tags.asOption,
    "findings" -> product("add" -> finding.asIterable[List]).asOption,
    "summary" -> Schema.schemaForString.asOption
  )

  private def name(raw: String): Undeclared.Name = Undeclared.Name.lift.carry(raw)

  private def keys(found: Option[Undeclared]): Vector[(String, Option[Vector[String]])] =
    found.toVector.flatMap(_.keys.map(key => (key.name.toString, key.belongs.map(_.map(_.toString)))))

  test("a body with only declared keys has nothing undeclared"):
    assertEquals(Undeclared.in("""{"metadata":{"title":null},"tags":{"add":["a"]},"summary":"s"}""", patch), None)

  test("an undeclared key at the top names the keys declared there and where it belongs"):
    val found = Undeclared.in("""{"status":"current","summary":"s","nope":1}""", patch)
    assertEquals(found.map(_.at), Some(Vector.empty))
    assertEquals(found.map(_.declared), Some(Vector("metadata", "tags", "findings", "summary").map(name)))
    assertEquals(keys(found), Vector("status" -> Some(Vector("metadata")), "nope" -> None))

  test("a nested undeclared key carries its path; arrays add no step"):
    val nested = Undeclared.in("""{"summary":"s","tags":{"items":["x"]}}""", patch)
    assertEquals(nested.map(_.at), Some(Vector(name("tags"))))
    assertEquals(nested.map(_.declared), Some(Vector(name("add"), name("remove"))))
    val deep = Undeclared.in("""{"findings":{"add":[{"claim":"c"},{"claim":"c","date":-1}]}}""", patch)
    assertEquals(deep.map(_.at), Some(Vector(name("findings"), name("add"))))
    assertEquals(keys(deep), Vector("date" -> None))

  test("the top level is judged before what is nested in it"):
    val found = Undeclared.in("""{"tags":{"items":[]},"nope":1}""", patch)
    assertEquals(found.map(_.at), Some(Vector.empty))

  test("a body that is no JSON has nothing undeclared"):
    assertEquals(Undeclared.in("""{"nope":""", patch), None)
