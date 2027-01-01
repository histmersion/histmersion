package com.histmersion
package web.explore

import web.kernel.map.{Camera, Latitude, Longitude, MapSurface, Position, SystemMotion, Zoom}
import web.kernel.route.Hashed

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class MapPrefsLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  test("map preferences read back from the address they write"):
    holds(Prop.forAll(MapPrefsLawSuite.prefs) { prefs =>
      MapPrefs.read(Hashed.entries(Hashed.fragment(MapPrefs.entries(prefs)))) == prefs
    })

  test("the defaults write nothing, so an address without map entries is the default"):
    assertEquals(MapPrefs.entries(MapPrefs.none), Vector.empty)
    assertEquals(MapPrefs.read(Vector.empty), MapPrefs.none)

  test("unknown or malformed entries are dropped, never guessed"):
    val read = MapPrefs.read(
      Hashed.entries("#base=satellite&names=maybe&lang=xx&motion=fast&at=91,0,3&depthPhysical=hidden")
    )
    assertEquals(read, MapPrefs.none.showingSeaDepth(BaseMap.VectorStyle.Physical, MapPrefs.Shown.Hidden))

  test("choosing the sea depth a style shows by default stores nothing"):
    holds(Prop.forAll(MapPrefsLawSuite.prefs, Gen.oneOf(BaseMap.VectorStyle.values.toSeq)) { (prefs, style) =>
      val chosen = prefs.showingSeaDepth(style, MapPrefs.depthByDefault(style))
      chosen.seaDepth(style) == MapPrefs.depthByDefault(style) &&
      chosen.seaDepth(otherThan(style)) == prefs.seaDepth(otherThan(style)) &&
      MapPrefs.entries(chosen).size == MapPrefs.entries(prefs).size - (if prefs == chosen then 0 else 1)
    })

  test("the earlier page's terrain base map reads as Readable"):
    assertEquals(MapPrefs.read(Hashed.entries("base=terrain")).base, Some(BaseMap.Readable))

  test("a vector base map is chosen only when the local base map is downloaded"):
    val absent = BaseMap.Offline.of(BaseMap.Downloaded.Absent)
    val present = BaseMap.Offline.of(BaseMap.Downloaded.Present)
    assertEquals(BaseMap.chosen(Some(BaseMap.Physical), absent), BaseMap.Standard)
    assertEquals(BaseMap.chosen(Some(BaseMap.Physical), present), BaseMap.Physical)
    assertEquals(BaseMap.chosen(None, present), BaseMap.Readable)
    assertEquals(BaseMap.chosen(Some(BaseMap.Dark), absent), BaseMap.Dark)
    assertEquals(BaseMap.chosen(Some(BaseMap.Muted), absent), BaseMap.Muted)
    assertEquals(BaseMap.read("muted"), Some(BaseMap.Muted))
    assertEquals(BaseMap.Muted.online, Some(BaseMap.OnlineTiles.Muted))
    assertEquals(BaseMap.Standard.online, Some(BaseMap.OnlineTiles.Configured))
    assertEquals(BaseMap.Readable.online, None)

  test("local-only mode offers only the vector maps and falls back to one of them, as master"):
    val local = BaseMap.Offline(BaseMap.Downloaded.Present, BaseMap.Source.Local, Map.empty)
    assertEquals(local.offered, Vector(BaseMap.Readable, BaseMap.Physical))
    assertEquals(BaseMap.Offline.of(BaseMap.Downloaded.Present).offered, BaseMap.values.toVector)
    assertEquals(BaseMap.chosen(Some(BaseMap.Standard), local), BaseMap.Readable)
    assertEquals(BaseMap.chosen(Some(BaseMap.Physical), local), BaseMap.Physical)
    val trimmed =
      BaseMap.Offline(BaseMap.Downloaded.Present, BaseMap.Source.Local, Map(BaseMap.Readable -> Vector("x")))
    assertEquals(BaseMap.chosen(None, trimmed), BaseMap.Physical)
    assertEquals(BaseMap.Source.of(" Local "), BaseMap.Source.Local)
    assertEquals(BaseMap.Source.of("online"), BaseMap.Source.Online)

  test("a vector map's label says when it is not downloaded or needs the full download"):
    val absent = BaseMap.Offline.of(BaseMap.Downloaded.Absent)
    assertEquals(absent.label(BaseMap.Readable), "Readable — not downloaded")
    assertEquals(absent.label(BaseMap.Standard), "Standard (online)")
    val trimmed =
      BaseMap.Offline(BaseMap.Downloaded.Present, BaseMap.Source.Online, Map(BaseMap.Readable -> Vector("x")))
    assertEquals(trimmed.label(BaseMap.Readable), "Readable — needs the full download")
    assertEquals(trimmed.label(BaseMap.Physical), "Physical")

  test("motion follows the system only when asked to"):
    assertEquals(MapMotion.System.moves(SystemMotion.Reduced), MapSurface.Motion.Still)
    assertEquals(MapMotion.System.moves(SystemMotion.Full), MapSurface.Motion.Animated)
    assertEquals(MapMotion.Always.moves(SystemMotion.Reduced), MapSurface.Motion.Animated)
    assertEquals(MapMotion.Never.moves(SystemMotion.Full), MapSurface.Motion.Still)
    assert(MapMotion.System.heldBySystem(SystemMotion.Reduced))
    assert(!MapMotion.Always.heldBySystem(SystemMotion.Reduced))

  test("the Dark base map darkens a light configured map and is always a dark tone"):
    assertEquals(BaseMap.Dark.tone(MapTone.Light), MapTone.Dark)
    assertEquals(BaseMap.Standard.tone(MapTone.Dark), MapTone.Dark)
    assertEquals(BaseMap.Readable.tone(MapTone.Dark), MapTone.Light)
    assert(BaseMap.Dark.darkened(MapTone.Light))
    assert(!BaseMap.Dark.darkened(MapTone.Dark))

  test("the options' reset is idempotent and keeps the base map, the camera and the motion"):
    holds(Prop.forAll(MapPrefsLawSuite.prefs) { prefs =>
      val reset = prefs.optionsReset
      reset.optionsReset == reset && reset.optionsDefault && reset.base == prefs.base &&
      reset.camera == prefs.camera && reset.motion == prefs.motion &&
      prefs.optionsDefault == (prefs == reset)
    })

  test("contours are an option of Physical with relief, the sea's depth of the vector maps, each saying why not"):
    assertEquals(ExplorePage.contoursWhy(BaseMap.Readable, relief = true, "fetch"), Some("Physical draws contours"))
    assert(
      ExplorePage.contoursWhy(BaseMap.Physical, relief = false, "fetch").exists(_.contains("fetch --layer terrain"))
    )
    assertEquals(ExplorePage.contoursWhy(BaseMap.Physical, relief = true, "fetch"), None)
    assertEquals(ExplorePage.seaDepthWhy(BaseMap.Readable), None)
    assertEquals(ExplorePage.seaDepthWhy(BaseMap.Standard), Some("Readable and Physical draw the sea's depth"))

  private def otherThan(style: BaseMap.VectorStyle): BaseMap.VectorStyle = style match
    case BaseMap.VectorStyle.Physical => BaseMap.VectorStyle.Readable
    case BaseMap.VectorStyle.Readable => BaseMap.VectorStyle.Physical

object MapPrefsLawSuite:
  private def camera: Gen[Camera] =
    for
      latitude <- Gen.choose(-9000000, 9000000).map(hundredThousandths => hundredThousandths / 100000.0)
      longitude <- Gen.choose(-17999999, 17999999).map(hundredThousandths => hundredThousandths / 100000.0)
      zoom <- Gen.choose(0, 2200).map(hundredths => hundredths / 100.0)
    yield Camera(Position(Latitude.degrees(latitude), Longitude.degrees(longitude)), Zoom.level(zoom))

  private def shown: Gen[MapPrefs.Shown] = Gen.oneOf(MapPrefs.Shown.values.toSeq)

  def prefs: Gen[MapPrefs] =
    for
      base <- Gen.option(Gen.oneOf(BaseMap.values.toSeq))
      names <- shown
      physical <- shown
      readable <- shown
      contours <- shown
      language <- Gen.option(Gen.oneOf(MapPrefs.Language.offered.map(_._1)))
      motion <- Gen.oneOf(MapMotion.values.toSeq)
      at <- Gen.option(camera)
    yield
      val chosen = MapPrefs.none
        .moving(motion)
        .speaking(language)
        .showingNames(names)
        .showingContours(contours)
        .showingSeaDepth(BaseMap.VectorStyle.Physical, physical)
        .showingSeaDepth(BaseMap.VectorStyle.Readable, readable)
      val based = base.fold(chosen)(chosen.showingBase)
      at.fold(based)(based.looking)
