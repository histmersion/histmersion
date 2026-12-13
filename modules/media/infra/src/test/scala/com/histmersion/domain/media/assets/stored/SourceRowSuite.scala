package com.histmersion
package domain.media.assets.stored

import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.rights.Licence
import domain.kernel.time.Year
import domain.media.assets.{Asset, Bytes, Mime, Name, NewFigure}
import util.database.Schema
import util.database.stored.StoredCreator

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class SourceRowSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-13T10:00:00Z"), ZoneOffset.UTC)
  private def time: Asset.Time = Asset.Time.of(clock)
  private def columns: SourceRow.Columns = (
    (
      Id.v7[Asset](clock.instant(), Id.Random(high = 1L, low = 2L)),
      Asset.revision(time),
      Name("a.png"),
      Mime("image/png")
    ),
    (Bytes.Size(1L), Bytes.sha256(Bytes.from(Vector(1.toByte))), Some(NewFigure.Width(40)), Some(NewFigure.Height(30))),
    (Some("plan"), Some(Asset.Caption("Synthetic plan")), Some(Licence.Statement("CC0-1.0")), Some("[-1600,-1199)")),
    (
      Some(Place.Lat(40.0)),
      Some(Place.Lon(34.5)),
      StoredCreator.written(Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))),
      Some(time)
    )
  )

  test("source metadata decodes dimensions, rights, inclusive dates and creation without binary columns"):
    val row = columns
    val value = SourceRow(row).description.fold(column => fail(column.toString), identity)
    assertEquals(value.uid, row._1._1)
    assertEquals(value.revision, row._1._2)
    assertEquals(value.name, row._1._3)
    assertEquals(value.mime, row._1._4)
    assertEquals(value.size, row._2._1)
    assertEquals(value.sha256, row._2._2)
    assertEquals(value.width, row._2._3)
    assertEquals(value.height, row._2._4)
    assertEquals(value.kind, Some(Asset.Kind.Plan))
    assertEquals(value.caption, row._3._2)
    assertEquals(value.statement, row._3._3)
    assertEquals(value.period.start, Some(Year(-1600L)))
    assertEquals(value.period.end, Some(Year(-1200L)))
    assertEquals(value.point, Some(Place.Point(lat = Place.Lat(40.0), lon = Place.Lon(34.5))))
    assertEquals(value.creator, Creator.Manual(Creator.Part.Known(Creator.Surface.Rest)))
    assertEquals(value.created, Some(time))

  test("malformed metadata refuses a whole result with its stored column"):
    val row = columns
    val cases = Vector(
      row.copy(_3 = row._3.copy(_1 = Some("unknown"))) -> Schema.Column("kind"),
      row.copy(_3 = row._3.copy(_4 = Some("empty"))) -> Schema.Column("period"),
      row.copy(_4 = row._4.copy(_2 = None)) -> Schema.Column("geom"),
      row.copy(_4 = row._4.copy(_3 = "{}")) -> Schema.Column("creator")
    )
    cases.foreach((invalid, column) =>
      assertEquals(SourceRow(invalid).description, Left(column))
      assert(SourceRow.decoded(Vector(row, invalid)).isLeft)
    )
