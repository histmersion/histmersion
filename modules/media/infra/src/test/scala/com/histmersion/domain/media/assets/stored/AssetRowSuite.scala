package com.histmersion
package domain.media.assets.stored

import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.rights.{Attribution, Licence}
import domain.kernel.time.Year
import domain.media.assets.{Asset, Bytes, Mime, Name, NewFigure}
import kernel.boundary.db.Binary
import util.database.Schema
import util.database.stored.StoredCreator
import util.identity.Origin

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class AssetRowSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-13T10:00:00Z"), ZoneOffset.UTC)
  private def time: Asset.Time = Asset.Time.of(clock)
  private def bytes: Bytes = Bytes.from(Vector(1.toByte, 2.toByte, 3.toByte))

  private def row: AssetRow = AssetRow(
    uid = Id.v7[Asset](clock.instant(), Id.Random(high = 1L, low = 2L)),
    revision = Asset.revision(time),
    source = None,
    provider = Some(Asset.Provider("zq-provider")),
    key = Some(Asset.Key("zq-picture")),
    page = Some(Asset.Url("https://example.test/picture")),
    original = Some(Asset.Url("https://example.test/original")),
    name = Name("figure.png"),
    mime = Mime("image/png"),
    bytes = Binary.lift.carried(bytes),
    sha256 = Bytes.sha256(bytes),
    width = Some(NewFigure.Width(40)),
    height = Some(NewFigure.Height(30)),
    kind = Some("plan"),
    caption = Some(Asset.Caption("Synthetic plan")),
    statement = Some(Licence.Statement("CC0-1.0")),
    licenceUrl = Some(Licence.Url("https://creativecommons.org/publicdomain/zero/1.0/")),
    author = Some(Attribution.Author("Synthetic collection")),
    credit = Some(Attribution.Credit("Synthetic credit")),
    period = Some("[-1600,-1199)"),
    geometry = Some(Binary.from(Vector(1.toByte))),
    thumb = Some(Binary.from(Vector(4.toByte))),
    thumbMime = Some(Mime("image/jpeg")),
    thumbWidth = Some(NewFigure.Width(4)),
    thumbHeight = Some(NewFigure.Height(3)),
    retrieved = Some(Asset.Retrieved.lift.carried(time)),
    creator = StoredCreator.written(Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))),
    created = Some(time),
    updated = time,
    origin = Id.v7[Origin](clock.instant(), Id.Random(high = 3L, low = 4L)),
    latitude = Some(Place.Lat(40.0)),
    longitude = Some(Place.Lon(34.5)),
    geometryPoint = true
  )

  test("a populated provider row retains bytes, rights, dates, thumbnail and provenance"):
    val stored = row
    val asset = stored.asset.fold(column => fail(column.toString), identity)
    assertEquals(asset.figure.bytes, bytes)
    assertEquals(asset.figure.width, stored.width)
    assertEquals(asset.figure.height, stored.height)
    assertEquals(asset.kind, Some(Asset.Kind.Plan))
    assertEquals(asset.rights.statement, stored.statement)
    assertEquals(asset.rights.url, stored.licenceUrl)
    assertEquals(asset.rights.author, stored.author)
    assertEquals(asset.rights.credit, stored.credit)
    assertEquals(asset.period.start, Some(Year(-1600L)))
    assertEquals(asset.period.end, Some(Year(-1200L)))
    assertEquals(asset.thumbnail.map(_.mime), stored.thumbMime)
    assertEquals(asset.thumbnail.map(_.bytes).map(Bytes.vector), Some(Vector(4.toByte)))
    assertEquals(asset.thumbnail.flatMap(_.width), stored.thumbWidth)
    assertEquals(asset.thumbnail.flatMap(_.height), stored.thumbHeight)
    assertEquals(asset.retrieved, stored.retrieved)
    assertEquals(asset.provenance.origin, stored.origin)
    assertEquals(asset.provenance.created, stored.created)
    assertEquals(asset.provenance.updated, stored.updated)

  test("a source row may have an open period, no thumbnail and no legacy creation date"):
    val stored = row
      .modify(_.provider)
      .setTo(None)
      .modify(_.source)
      .setTo(Some(Asset.Source("zqfig2001_tell")))
      .modify(_.thumb)
      .setTo(None)
      .modify(_.thumbMime)
      .setTo(None)
      .modify(_.thumbWidth)
      .setTo(None)
      .modify(_.thumbHeight)
      .setTo(None)
      .modify(_.period)
      .setTo(None)
      .modify(_.created)
      .setTo(None)
    val asset = stored.asset.fold(column => fail(column.toString), identity)
    assertEquals(
      asset.origin,
      Asset.Origin.Source(Asset.Source("zqfig2001_tell"), page = stored.page, original = stored.original)
    )
    assertEquals(asset.period, Asset.Period.open)
    assertEquals(asset.thumbnail, None)
    assertEquals(asset.provenance.created, None)

  test("unreadable ownership, kind, period, thumbnail, creator and hash name their stored columns"):
    val refused = Vector(
      row.modify(_.key).setTo(None) -> Schema.Column("provider"),
      row.modify(_.source).setTo(Some(Asset.Source("zqfig2001_tell"))) -> Schema.Column("provider"),
      row.modify(_.kind).setTo(Some("unknown")) -> Schema.Column("kind"),
      row.modify(_.period).setTo(Some("empty")) -> Schema.Column("period"),
      row.modify(_.thumbMime).setTo(None) -> Schema.Column("thumb_mime"),
      row.modify(_.creator).setTo("{}") -> Schema.Column("creator"),
      row.modify(_.sha256).setTo(Bytes.sha256(Bytes.from(Vector.empty))) -> Schema.Column("sha256")
    )
    refused.foreach((stored, column) => assertEquals(stored.asset.left.toOption, Some(column)))
    assert(AssetRow.decoded(Vector(row, refused.head._1)).isLeft)

  test("every persisted asset kind has its exact wire word"):
    val words = Vector("figure", "photo", "map", "plan", "scan")
    assertEquals(Asset.Kind.values.toVector.map(AssetRow.word), words)
    words.foreach { word =>
      assertEquals(row.modify(_.kind).setTo(Some(word)).asset.map(_.kind.map(AssetRow.word)), Right(Some(word)))
    }

  test("new undated assets keep SQL NULL and dated assets use canonical half-open bounds"):
    assertEquals(AssetRow.range(Asset.Period.open), None)
    val period = Asset.Period.from(start = None, end = Some(Year(-1L))).getOrElse(fail("period"))
    assertEquals(AssetRow.range(period), Some("(,0)"))

  test("an explicitly open stored range remains distinct from an unspecified period"):
    val explicit = row.modify(_.period).setTo(Some("(,)")).asset.fold(column => fail(column.toString), identity).period
    val unspecified = row.modify(_.period).setTo(None).asset.fold(column => fail(column.toString), identity).period
    assertEquals(explicit.start, unspecified.start)
    assertEquals(explicit.end, unspecified.end)
    assertEquals(AssetRow.range(explicit), Some("(,)"))
    assertEquals(AssetRow.range(unspecified), None)
