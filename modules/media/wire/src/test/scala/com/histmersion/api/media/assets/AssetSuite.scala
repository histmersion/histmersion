package com.histmersion
package api.media.assets

import api.media.pictures.{Picture, PictureOperations}
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import munit.FunSuite
import sttp.tapir.Validator

final class AssetSuite extends FunSuite:
  test("retrieval timestamps retain master's whole-second wire precision"):
    val at = readFromString[Asset.At]("\"2026-01-02T03:04:05.987654Z\"")
    assertEquals(Asset.At.seconds(at).shown, "2026-01-02T03:04:05Z")
    assertEquals(Asset.At.seconds(Asset.At.seconds(at)), Asset.At.seconds(at))

  test("source figure Markdown retains the file table and its binary URL"):
    val info = Asset.Info(
      Asset.Name("a.png"),
      Asset.Mime("image/png"),
      Asset.ByteCount(3L),
      Asset.Sha256("hash"),
      Some(Asset.Width(2)),
      Some(Asset.Height(4))
    )
    val text = Asset.markdown(Asset.Source("source2026"), Vector(info)).shown
    assert(text.contains("### 1 asset(s) · source2026"), text)
    assert(text.contains("| a.png | image/png | 2×4 | 3 | `/source/source2026/assets/a.png` |"), text)
    assert(Asset.markdown(Asset.Source("missing2026"), Vector.empty).shown.contains("0 asset(s)"))

  test("picture Markdown keeps selectable identities, license and credit"):
    val picture = readFromString[Picture](
      """{"uid":"00000000-0000-0000-0000-000000000001","revision":7,"name":"a.png","mime":"image/png","bytes":3,"license":"CC0","credit":"Museum credit","fileUrl":"/media/00000000-0000-0000-0000-000000000001/file","targets":[]}"""
    )
    val detail = PictureOperations
      .markdown(PictureOperations.Show, Picture.Reference("00000000-0000-0000-0000-000000000001"), picture)
      .shown
    assert(detail.contains("UID: 00000000-0000-0000-0000-000000000001"), detail)
    assert(detail.contains("License: CC0"), detail)
    assert(detail.contains("Credit: Museum credit"), detail)
    val page = Picture.Page(Picture.Count(1), Vector(picture), Picture.Offset(0), None)
    val listing =
      PictureOperations
        .markdown(PictureOperations.List, ((None, None, None, None, None, None), (None, None)), page)
        .shown
    assert(listing.contains("00000000-0000-0000-0000-000000000001"), listing)
    assert(listing.contains("CC0"), listing)
    assert(listing.contains("Museum credit"), listing)

  test("figure Markdown exposes the identity and revision needed by a subsequent patch"):
    val asset = readFromString[Asset](
      """{"uid":"00000000-0000-0000-0000-000000000001","revision":7,"name":"a.png","mime":"image/png","bytes":3,"sha256":"039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81","creator":{"kind":"unknown"}}"""
    )
    val text = Asset.markdown(Asset.Source("source2026"), asset).shown
    assert(text.contains("**UID:** 00000000-0000-0000-0000-000000000001"), text)
    assert(text.contains("**Revision:** 7"), text)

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
