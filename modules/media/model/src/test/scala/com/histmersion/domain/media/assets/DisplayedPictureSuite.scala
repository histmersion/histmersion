package com.histmersion
package domain.media.assets

import domain.kernel.entity.Id

import munit.FunSuite

import java.util.UUID

final class DisplayedPictureSuite extends FunSuite:
  private def lower: Id[Asset] = Id.of[Asset](UUID(Long.MaxValue, -1L))
  private def higher: Id[Asset] = Id.of[Asset](UUID(Long.MinValue, 0L))

  private def picture(
      uid: Id[Asset],
      target: PictureTarget,
      role: MediaRole,
      rank: DisplayedPicture.Rank
  ): DisplayedPicture =
    DisplayedPicture(uid, target, role, None, None, rank, None)

  test("display identity is the asset/target/role key, independently of rank and metadata"):
    val target = PictureTarget.Place(PictureTarget.Id("zq_place"))
    val a = picture(lower, target, MediaRole.Image, DisplayedPicture.Rank(0))
    val b = picture(lower, target, MediaRole.Image, DisplayedPicture.Rank(7))
    assert(DisplayedPicture.same(left = a, right = b))
    assert(!DisplayedPicture.same(left = a, right = picture(higher, target, MediaRole.Image, DisplayedPicture.Rank(0))))
    assert(!DisplayedPicture.same(left = a, right = picture(lower, target, MediaRole.Cover, DisplayedPicture.Rank(0))))

  test("display order uses code points, rank, role word and an unsigned UUID final key"):
    val ids = Vector(
      PictureTarget.Id("zq_A"),
      PictureTarget.Id("zq_a"),
      PictureTarget.Id("zq_á"),
      PictureTarget.Id("zq_\ue000"),
      PictureTarget.Id("zq_𐎀"),
      PictureTarget.Id("zq_𐎀a")
    )
    val byTarget = ids.map(id => picture(lower, PictureTarget.Place(id), MediaRole.Image, DisplayedPicture.Rank(0)))
    assertEquals(DisplayedPicture.ordered(byTarget.reverse), byTarget)
    val target = PictureTarget.Place(PictureTarget.Id("zq_place"))
    val expected = Vector(
      picture(lower, target, MediaRole.Cover, DisplayedPicture.Rank(0)),
      picture(lower, target, MediaRole.Image, DisplayedPicture.Rank(0)),
      picture(higher, target, MediaRole.Image, DisplayedPicture.Rank(0)),
      picture(lower, target, MediaRole.Cover, DisplayedPicture.Rank(1))
    )
    assertEquals(DisplayedPicture.ordered(expected.reverse), expected)
