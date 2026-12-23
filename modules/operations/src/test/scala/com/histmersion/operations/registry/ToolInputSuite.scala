package com.histmersion
package operations.registry

import api.kernel.problem.Error
import kernel.boundary.text.Show.shown

import io.circe.Json
import io.circe.parser.parse
import munit.FunSuite

final class ToolInputSuite extends FunSuite:
  private def input: Json = parse(ToolInput.of[Error].shown).fold(failure => fail(failure.toString), identity)

  test("a tool's input is the derived schema of its record, as an object naming its fields"):
    val top = input.asObject.getOrElse(fail("the input schema is no object"))
    assertEquals(top("type"), Some(Json.fromString("object")))
    val properties = top("properties").flatMap(_.asObject).getOrElse(fail("the input schema names no properties"))
    assertEquals(properties.keys.toSet, Set("outcome", "problems"))

  test("the input carries neither the meta-schema nor a title, at the top or in its definitions"):
    val top = input.asObject.getOrElse(fail("the input schema is no object"))
    assert(!top.contains("$schema"))
    assert(!top.contains("title"))
    val definitions = top("$defs").flatMap(_.asObject).toVector.flatMap(_.values)
    assert(definitions.nonEmpty)
    definitions.foreach(definition => assert(!definition.asObject.exists(_.contains("title")), definition.noSpaces))
