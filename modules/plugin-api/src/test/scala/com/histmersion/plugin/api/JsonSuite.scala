package com.histmersion
package plugin.api

import munit.FunSuite

final class JsonSuite extends FunSuite:
  test("parse bytes and text, navigate objects and arrays, and read typed leaves"):
    val text = """{"items":[{"text":"λ","flag":true,"integer":42,"fraction":1.25,"empty":null}]}"""
    val parsed = Json.parse(text).toOption.get
    val item = parsed.asObject.flatMap(_("items")).flatMap(_.asArray).get.head.asObject.get
    assertEquals(item("text").flatMap(_.asString), Some("λ"))
    assertEquals(item("flag").flatMap(_.asBoolean), Some(true))
    assertEquals(item("integer").flatMap(_.asInt), Some(42))
    assertEquals(item("integer").flatMap(_.asLong), Some(42L))
    assertEquals(item("fraction").flatMap(_.asDecimal), Some(BigDecimal("1.25")))
    assertEquals(item("fraction").flatMap(_.asInt), None)
    assertEquals(item("empty").map(_.isNull), Some(true))
    assertEquals(item("missing"), None)
    assertEquals(item("text").flatMap(_.asArray), None)
    assertEquals(Json.parse(parsed.bytes).map(_.render), Right(parsed.render))

  test("reject malformed or trailing input and integers outside their range"):
    val garbled = Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))
    assertEquals(Json.parse("{"), garbled)
    assertEquals(Json.parse("true false"), garbled)
    assertEquals(Json.parse(IArray[Byte](123.toByte)), garbled)
    assertEquals(Json.parse("2147483648").toOption.flatMap(_.asInt), None)
    assertEquals(Json.parse("9223372036854775808").toOption.flatMap(_.asLong), None)

  test("construct and render JSON without exposing the upstream AST or codec"):
    val value = Json.obj(
      Vector(
        "quoted" -> Json.string("a\"b"),
        "values" -> Json.array(Vector(Json.nullValue, Json.boolean(value = false), Json.number(BigDecimal("2.5"))))
      )
    )
    val fields = Json.parse(value.render).toOption.flatMap(_.asObject).get
    assertEquals(fields.fields.map(_._1), Vector("quoted", "values"))
    assertEquals(fields("quoted").flatMap(_.asString), Some("a\"b"))

  test("a schema's strict form closes every object, requires every property and makes the optional ones nullable"):
    val schema = Json
      .parse(
        """{"$defs":{"Y":{"type":"object","required":["v"],"properties":{"v":{"type":"integer"}}}},"type":"object","required":["a"],"properties":{"a":{"type":"string"},"b":{"type":"string","enum":["x","y"]},"c":{"$ref":"#/$defs/Y"},"d":{"type":["string","null"]}}}"""
      )
      .toOption
      .get
    val strict = schema.strictSchema
    assertEquals(
      strict.render,
      """{"additionalProperties":false,"required":["a","b","c","d"],"$defs":{"Y":{"additionalProperties":false,"required":["v"],"type":"object","properties":{"v":{"type":"integer"}}}},"type":"object","properties":{"a":{"type":"string"},"b":{"type":["string","null"],"enum":["x","y",null]},"c":{"anyOf":[{"$ref":"#/$defs/Y"},{"type":"null"}]},"d":{"type":["string","null"]}}}"""
    )
    assertEquals(strict.strictSchema.render, strict.render)

  test("a boolean schema and a bare root become closed objects; a value that is no schema stays as it is"):
    assertEquals(
      Json.boolean(value = true).strictSchema.render,
      """{"additionalProperties":false,"type":"object","properties":{}}"""
    )
    assertEquals(
      Json.obj(Vector("description" -> Json.string("D"))).strictSchema.render,
      """{"description":"D","type":"object","properties":{},"additionalProperties":false}"""
    )
    assertEquals(Json.string("x").strictSchema.render, "\"x\"")
