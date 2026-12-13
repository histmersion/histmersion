package com.histmersion
package domain.media.assets.stored

import domain.kernel.entity.Id
import domain.kernel.rights.{Attribution, Licence}
import domain.media.assets.{Asset, Bytes, MediaItem, Mime, Name, NewFigure}
import util.database.Schema

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class PictureRowSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-13T10:00:00Z"), ZoneOffset.UTC)
  private def time: Asset.Time = Asset.Time.of(clock)
  private def columns: PictureRow.Columns = (
    (
      (
        Id.v7[Asset](clock.instant(), Id.Random(high = 1L, low = 2L)),
        Asset.revision(time),
        None,
        Some(Asset.Provider("zq-provider"))
      ),
      (
        Some(Asset.Key("zq-picture")),
        Some(Asset.Url("https://example.test/picture")),
        Some(Asset.Url("https://example.test/original")),
        Name("plan.png")
      ),
      (Mime("image/png"), Bytes.Size(256L), Some(NewFigure.Width(40)), Some(NewFigure.Height(30))),
      (
        Some("plan"),
        Some(Asset.Caption("Synthetic plan")),
        Some(Licence.Statement("CC0-1.0")),
        Some(Licence.Url("https://creativecommons.org/publicdomain/zero/1.0/"))
      )
    ),
    (
      Some(Attribution.Author("Synthetic collection")),
      Some(Attribution.Credit("Synthetic credit")),
      Some(Asset.Retrieved.lift.carried(time)),
      true
    )
  )

  test("explicit metadata assembly retains every selected field without any binary payload"):
    val row = columns
    val item = PictureRow(row).picture(Vector.empty).fold(column => fail(column.toString), identity)
    assertEquals(item.uid, row._1._1._1)
    assertEquals(item.revision, row._1._1._2)
    assertEquals(
      item.origin,
      Asset.Origin
        .Provider(Asset.Provider("zq-provider"), Asset.Key("zq-picture"), page = row._1._2._2, original = row._1._2._3)
    )
    assertEquals(item.name, row._1._2._4)
    assertEquals(item.mime, row._1._3._1)
    assertEquals(item.size, row._1._3._2)
    assertEquals(item.width, row._1._3._3)
    assertEquals(item.height, row._1._3._4)
    assertEquals(item.kind, Some(Asset.Kind.Plan))
    assertEquals(item.caption, row._1._4._2)
    assertEquals(item.rights.statement, row._1._4._3)
    assertEquals(item.rights.url, row._1._4._4)
    assertEquals(item.rights.author, row._2._1)
    assertEquals(item.rights.credit, row._2._2)
    assertEquals(item.retrieved, row._2._3)
    assertEquals(item.thumbnail, MediaItem.Thumbnail.Stored)
    assertEquals(item.targets, Vector.empty)

  test("unknown ownership and kind refuse a whole result rather than return partial metadata"):
    val row = columns
    val missing = (row._1.copy(_1 = row._1._1.copy(_4 = None)), row._2)
    val unknown = (row._1.copy(_4 = row._1._4.copy(_1 = Some("unknown"))), row._2)
    assertEquals(PictureRow(missing).picture(Vector.empty), Left(Schema.Column("provider")))
    assertEquals(PictureRow(unknown).picture(Vector.empty), Left(Schema.Column("kind")))
    assert(PictureRow.decoded(Vector(row, missing, unknown), Vector.empty).isLeft)
