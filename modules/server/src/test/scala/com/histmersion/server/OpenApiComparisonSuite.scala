package com.histmersion.server

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite

final class OpenApiComparisonSuite extends FunSuite:
  private def parsed(text: String): Json = readFromString(text)(using JsonCodec.jsonValueCodec)

  private def document(schemaName: String, properties: String, paths: String): Json = parsed(
    s"""{"paths":{$paths},"components":{"schemas":{"$schemaName":{"type":"object","properties":{$properties}}}}}"""
  )

  private def get(schemaName: String): String =
    s""""/a":{"get":{"responses":{"200":{"schema":{"$$ref":"#/components/schemas/$schemaName"}}}}}"""

  test("a schema referenced under two names by two operations is compared once, by its names"):
    val master = document(schemaName = "Page1", properties = """"a":{"type":"string"}""", paths = get("Page1"))
    val next = document(schemaName = "Page", properties = """"b":{"type":"string"}""", paths = get("Page"))
    assertEquals(
      OpenApiComparison(master = master, next = next).differences(Vector("/a", "/a")),
      Vector(
        """schema Page1 (next: Page).properties: only master has a = {"type":"string"}""",
        """schema Page1 (next: Page).properties: only next has b = {"type":"string"}"""
      )
    )

  test("string lists compare as sets, other values in place, and a path only one side serves is named"):
    val master = document(
      schemaName = "S",
      properties = """"a":{"enum":["x","y"],"minItems":1}""",
      paths = s"""${get("S")},"/gone":{}"""
    )
    val next = document(schemaName = "S", properties = """"a":{"enum":["y","x","z"],"minItems":2}""", paths = get("S"))
    assertEquals(
      OpenApiComparison(master = master, next = next).differences(Vector("/a", "/gone")),
      Vector(
        "/gone: only master serves it",
        "schema S.properties.a.enum: only next lists z",
        "schema S.properties.a.minItems: master 1, next 2"
      )
    )
