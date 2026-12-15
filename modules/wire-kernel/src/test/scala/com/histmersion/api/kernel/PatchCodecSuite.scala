package com.histmersion
package api.kernel

import api.kernel.PatchCodecSuite.Input
import kernel.boundary.json.WireConfig.Strict.given

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import munit.FunSuite

final class PatchCodecSuite extends FunSuite:
  test("strict write JSON preserves omission, explicit clearing and supplied values on a client round trip"):
    val absent = readFromString[Input]("{}")
    val cleared = readFromString[Input]("""{"caption":null}""")
    val supplied = readFromString[Input]("""{"caption":"a plan"}""")
    assertEquals(absent.caption, None)
    assertEquals(cleared.caption, Some(None))
    assertEquals(supplied.caption, Some(Some("a plan")))
    assertEquals(writeToString(absent), "{}")
    assertEquals(writeToString(cleared), """{"caption":null}""")
    Vector(absent, cleared, supplied).foreach(value => assertEquals(readFromString[Input](writeToString(value)), value))

  test("the shared strict policy still refuses undeclared keys"):
    val error = intercept[JsonReaderException](readFromString[Input]("""{"unexpected":true}"""))
    assert(error.getMessage.contains("unexpected"))

object PatchCodecSuite:
  final case class Input(caption: Option[Option[String]]) derives KindlingsJsonValueCodec, KindlingsSchema
