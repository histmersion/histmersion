package com.histmersion
package api.media.assets

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import munit.FunSuite
import sttp.tapir.Validator

final class AssetSuite extends FunSuite:
  test("patch JSON distinguishes omitted, cleared and supplied fields and refuses unknown keys"):
    val empty = readFromString[Asset.Patch]("""{"revision":7}""")
    assertEquals(empty.revision, Asset.Revision(7L))
    assertEquals(empty.kind, None)
    assertEquals(empty.caption, None)
    assertEquals(empty.periodStart, None)
    val clear =
      readFromString[Asset.Patch]("""{"revision":7,"kind":null,"caption":null,"lat":null,"periodStart":null}""")
    assertEquals(clear.kind, Some(None))
    assertEquals(clear.caption, Some(None))
    assertEquals(clear.lat, Some(None))
    assertEquals(clear.periodStart, Some(None))
    val supplied =
      readFromString[Asset.Patch]("""{"revision":7,"kind":"plan","caption":"A plan","periodStart":-1600}""")
    assertEquals(supplied.kind, Some(Some(Asset.Kind.Plan)))
    assertEquals(supplied.caption, Some(Some(Asset.Caption("A plan"))))
    assertEquals(readFromString[Asset.Patch](writeToString(clear)), clear)
    assertEquals(readFromString[Asset.Patch](writeToString(supplied)), supplied)
    val error = intercept[JsonReaderException](readFromString[Asset.Patch]("""{"revision":7,"unexpected":true}"""))
    assert(error.getMessage.contains("unexpected"))

  test("uploaded figures refuse unknown fields without interpreting their opaque base64 on the client"):
    val input = readFromString[Asset.Input]("""{"name":"a.png","mime":"image/png","base64":"opaque"}""")
    assertEquals(input.base64, Asset.Base64("opaque"))
    assertEquals(input.width, None)
    assertEquals(readFromString[Asset.Input](writeToString(input)), input)
    val error = intercept[JsonReaderException](
      readFromString[Asset.Input]("""{"name":"a.png","mime":"image/png","base64":"opaque","unexpected":true}""")
    )
    assert(error.getMessage.contains("unexpected"))

  test("the JSON and schema expose the same closed asset kind vocabulary"):
    val expected = Vector("figure", "photo", "map", "plan", "scan")
    assertEquals(Asset.Kind.values.toVector.map(value => writeToString(value)), expected.map(value => s"\"$value\""))
    summon[KindlingsSchema[Asset.Kind]].schema.validator match
      case Validator.Enumeration(values, encode, _) =>
        val written =
          values.map(value => encode.flatMap(_(value)).map(_.toString).getOrElse(fail("no encoded kind"))).toVector
        assertEquals(written, expected)
      case other => fail(other.toString)
