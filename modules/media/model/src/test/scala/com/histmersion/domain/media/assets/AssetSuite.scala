package com.histmersion
package domain.media.assets

import domain.kernel.time.Year
import domain.media.MediaState

import munit.FunSuite

final class AssetSuite extends FunSuite:
  test("provider names preserve master's ASCII safe-name grammar and length cap"):
    assertEquals(
      Name.provider(Asset.Provider("met"), Asset.Key("123"), Name("Vase / à Rome")),
      Name("met-123-Vase_Rome")
    )
    assertEquals(Name.text(Name.provider(Asset.Provider("met"), Asset.Key("123"), Name.safe("x" * 200))).length, 180)

  test("HTTP image MIME types ignore parameters and case"):
    assertEquals(Mime.contentType(Mime("IMAGE/PNG; charset=binary")), Mime("image/png"))
    assert(Mime.image(Mime.contentType(Mime(" image/jpeg "))))
    assert(!Mime.image(Mime.contentType(Mime("text/html; charset=utf-8"))))
    assertEquals(Mime.imageType(Mime("IMAGE/PNG; charset=binary")), Some(Mime("image/png")))
    assertEquals(Mime.imageType(Mime("text/html; charset=utf-8")), None)

  test("asset dates accept one-sided and fully open periods and reject inversions"):
    assertEquals(Asset.Period.from(start = None, end = None), Right(Asset.Period.open))
    assert(Asset.Period.from(start = Some(Year(-1000L)), end = None).isRight)
    assert(Asset.Period.from(start = None, end = Some(Year(1000L))).isRight)
    assert(Asset.Period.from(start = Some(Year(-1L)), end = Some(Year(-1L))).isRight)
    assertEquals(
      Asset.Period.from(start = Some(Year(1000L)), end = Some(Year(-1000L))),
      Left(Asset.Problem.InvertedPeriod)
    )

  test("map roles and plans select their stored kind and ordinary roles select photographs"):
    Vector(MediaRole.LocatorMap, MediaRole.RouteMap, MediaRole.Map).foreach(role =>
      assertEquals(role.kind, Asset.Kind.Map)
    )
    assertEquals(MediaRole.Plan.kind, Asset.Kind.Plan)
    assertEquals(MediaRole.Image.kind, Asset.Kind.Photo)
    assertEquals(MediaState.empty.assets.size, 0)
    assertEquals(MediaState.empty.pictures.size, 0)
