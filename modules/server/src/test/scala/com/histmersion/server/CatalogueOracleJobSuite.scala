package com.histmersion
package server

import hearth.kindlings.jsoniterjson.Json
import munit.FunSuite

final class CatalogueOracleJobSuite extends FunSuite:
  test("recorded jobs expect an explicit absent basemap plan") {
    val recorded = Json.obj("kind" -> Json.fromString("init"), "detail" -> Json.obj("about" -> Json.Null))
    val expected = Json.obj(
      "kind" -> Json.fromString("init"),
      "detail" -> Json.obj("about" -> Json.Null, "basemap" -> Json.Null)
    )
    assertEquals(CatalogueOracle.currentJobShape(recorded), expected)
    val populated = Json.obj(
      "kind" -> Json.fromString("init"),
      "detail" -> Json.obj("about" -> Json.Null, "basemap" -> Json.fromString("unexpected plan"))
    )
    assertNotEquals(CatalogueOracle.currentJobShape(recorded), populated)
    assertEquals(CatalogueOracle.currentJobShape(populated), populated)
  }

  test("non-job records and unknown fields retain their original shape") {
    val record = Json.obj("detail" -> Json.obj("about" -> Json.Null))
    assertEquals(CatalogueOracle.currentJobShape(record), record)
    val job = Json.obj("kind" -> Json.fromString("init"), "detail" -> Json.Null, "extra" -> Json.fromInt(1))
    assertEquals(CatalogueOracle.currentJobShape(job), job)
  }
