package com.histmersion
package domain.media.assets.stored

import domain.kernel.entity.Id
import domain.media.assets.{Asset, DisplayedPicture, MediaRole, PictureTarget}
import util.database.Schema

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.util.UUID

final class DisplayedRowSuite extends FunSuite:
  private def row: DisplayedRow = DisplayedRow(
    Id.of[Asset](UUID(Long.MinValue, 0L)),
    targetType = "place",
    PictureTarget.Id("zq_place"),
    role = "image",
    Some(DisplayedPicture.Property("P18")),
    Some(DisplayedPicture.Item("Q1")),
    DisplayedPicture.Rank(7),
    Some(DisplayedPicture.Basis("own"))
  )

  test("every adopted role and target kind decodes without losing matching fields"):
    Vector("place", "event", "source").foreach { target =>
      MediaRole.values.foreach { role =>
        val stored = row.modify(_.targetType).setTo(target).modify(_.role).setTo(role.word)
        val picture = stored.picture.fold(column => fail(column.toString), identity)
        assertEquals(picture.asset, stored.asset)
        assertEquals(picture.target.word, target)
        assertEquals(picture.role, role)
        assertEquals(picture.property, stored.property)
        assertEquals(picture.item, stored.item)
        assertEquals(picture.rank, stored.rank)
        assertEquals(picture.basis, stored.basis)
      }
    }

  test("unknown target and role vocabulary refuse the whole read"):
    assertEquals(row.modify(_.targetType).setTo("unknown").picture.left.toOption, Some(Schema.Column("target_type")))
    assertEquals(row.modify(_.role).setTo("unknown").picture.left.toOption, Some(Schema.Column("role")))
    assert(DisplayedRow.decoded(Vector(row, row.modify(_.role).setTo("unknown"))).isLeft)
