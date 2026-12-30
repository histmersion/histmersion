package com.histmersion
package domain.media.stored.exchange

import domain.catalogue.places.Place
import domain.kernel.entity.Id
import domain.kernel.rights.{Attribution, Licence}
import domain.media.assets.{Asset, Mime, Name}
import kernel.boundary.geometry.Ewkb
import util.data.exchange.{Bundle, Kind}
import util.identity.{Origin, Record}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Instant, LocalDate}

final class AssetLineSuite extends FunSuite:
  test("an in-memory point writes the original archive's EWKB with its SRID"):
    val point = Asset.Geometry.point(Place.Point(lat = Place.Lat(40.0), lon = Place.Lon(34.6)))
    val hex = Ewkb.Hex("0101000020e6100000cdcccccccc4c41400000000000004440")
    assertEquals(AssetLine.Geometry.of(point), Right(hex))
    assertEquals(AssetLine.Geometry.geometry(hex).flatMap(AssetLine.Geometry.of), Right(hex))

  test("a non-point EWKB geometry round-trips through the shared codec"):
    val hex = Ewkb.Hex("0102000020e61000000200000000000000000000000000000000000000000000000000f03f000000000000f03f")
    assertEquals(AssetLine.Geometry.geometry(hex).flatMap(AssetLine.Geometry.of), Right(hex))

  private def written(line: AssetLine): Json =
    readFromString[Json](writeToString(line)).asObject.fold(fail("a line is an object")) { fields =>
      Json.fromJsonObject(JsonObject(fields.fields.filterNot(_._2.isNull)))
    }

  private def attribution: Vector[String] =
    Vector("sourceUrl", "originalUrl", "licenseUrl", "author", "credit", "retrievedAt")

  private def plain: AssetLine = AssetLine(
    uid = Id.v7[Record](Instant.parse("2030-01-01T00:00:00Z"), Id.Random(high = 7L, low = 1L)),
    origin = Id.v7[Origin](Instant.parse("2030-01-01T00:00:00Z"), Id.Random(high = 7L, low = 2L)),
    sourceUid = Id.v7[Record](Instant.parse("2030-01-01T00:00:00Z"), Id.Random(high = 7L, low = 3L)),
    name = Name("plate.png"),
    mime = Mime("image/png"),
    sha256 = Bundle.Digest("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"),
    width = None,
    height = None,
    kind = None,
    caption = None,
    license = Some(Licence.Statement("CC BY 4.0")),
    geom = None,
    period = None,
    updatedAt = Bundle.Time.startOf(LocalDate.of(2030, 1, 5)),
    rev = None,
    creator = None,
    sourceUrl = None,
    originalUrl = None,
    licenseUrl = None,
    author = None,
    credit = None,
    retrievedAt = None
  )

  test("a figure line with no attribution writes exactly the keys a master line has"):
    val master = written(plain).asObject.fold(fail("a line is an object"))(_.fields.map(_._1))
    assertEquals(master.filter(attribution.contains), Vector.empty)
    val read = readFromString[AssetLine](writeToString(written(plain)))
    assertEquals(written(read), written(plain))

  test("a figure line carries its attribution and reads it back"):
    val attributed = plain
      .modify(_.sourceUrl)
      .setTo(Some(Asset.Url("https://example.org/plate")))
      .modify(_.originalUrl)
      .setTo(Some(Asset.Url("https://example.org/plate.png")))
      .modify(_.licenseUrl)
      .setTo(Some(Licence.Url("https://creativecommons.org/licenses/by/4.0/")))
      .modify(_.author)
      .setTo(Some(Attribution.Author("B. Author")))
      .modify(_.credit)
      .setTo(Some(Attribution.Credit("B. Credit")))
    val keys = written(attributed).asObject.fold(fail("a line is an object"))(_.fields.map(_._1))
    assertEquals(attribution.filter(keys.contains), attribution.filterNot(_ == "retrievedAt"))
    assertEquals(written(readFromString[AssetLine](writeToString(attributed))), written(attributed))

  test("malformed or unsupported geometry refuses the carried asset"):
    Vector(Ewkb.Hex("xyz"), Ewkb.Hex(""), Ewkb.Hex("0101000020110f0000")).foreach { hex =>
      assertEquals(
        AssetLine.Geometry.geometry(hex).left.map(_.head),
        Left(Bundle.Refused.InvalidRecord(Kind.Asset.entry, Bundle.File.Lines(1)))
      )
    }
