package com.histmersion
package domain.media.assets

import domain.kernel.entity.Id
import kernel.boundary.text.Show.shown

import munit.FunSuite

import java.util.UUID

final class MediaWordingSuite extends FunSuite:
  test("an unavailable thumbnail keeps the original missing-picture sentence"):
    val uid = Id.of[Asset](UUID.fromString("00000000-0000-0000-0000-000000000001"))
    assertEquals(
      MediaWording.asset(Asset.Problem.MissingThumbnail(uid)).text.shown,
      "No picture '00000000-0000-0000-0000-000000000001'"
    )
