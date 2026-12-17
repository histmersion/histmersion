package com.histmersion
package domain.catalogue.gazetteer

import domain.catalogue.places.{FindingPlaces, Place}

import munit.FunSuite

final class FindingCheckSuite extends FunSuite:
  private def point(lat: Double, lon: Double): Place.Point =
    Place.Point(lat = Place.Lat.lifted(lat), lon = Place.Lon.lifted(lon))

  private def resolution(asked: String, approximate: List[Geocode.Approximation] = Nil): Geocode.Resolution =
    Geocode.Resolution(
      asked = Geocode.Resolution.Asked.lifted(asked),
      placeId = Place.Id("zx_ville"),
      label = Place.Label("Zxville"),
      lon = Place.Lon(41.0),
      lat = Place.Lat(41.0),
      approximate = approximate
    )

  private def located(stored: Option[String] = Some("Zxville")): FindingCheck.Located =
    FindingCheck.Located(
      finding = FindingPlaces.Finding.Id("zxs2019_places#0"),
      citekey = FindingCheck.Citekey("zxs2019_places"),
      name = FindingCheck.Name("Zxville"),
      stored = stored.map(FindingCheck.Name.lifted),
      point = point(lat = 30.0, lon = 30.0),
      period = None
    )

  test("a move reads as master's lint item: the finding, the name, both points and the distance"):
    val move = FindingCheck.Move(located(), resolution("Zxville"))
    assertEquals(
      FindingCheck.Detail.rawOf(move.detail),
      "zxs2019_places#0: 'Zxville' at 30.00 N 30.00 E → Zxville [zx_ville] at 41.00 N 41.00 E, 1574 km"
    )

  test("a move names the stored region when the name asked differs, and an approximation"):
    val move = FindingCheck.Move(
      located(stored = Some("[Hulwan]/Zxville")),
      resolution("Zxville", List(Geocode.Approximation.GridSquare))
    )
    assert(FindingCheck.Detail.rawOf(move.detail).contains("(stored as '[Hulwan]/Zxville')"))
    assert(FindingCheck.Detail.rawOf(move.detail).contains(" (approximate: "))

  test("a move is worth making only beyond the repair distance"):
    val move = FindingCheck.Move(located(), resolution("Zxville"))
    assert(move.worthMoving(FindingCheck.Km(100.0)))
    assert(!move.worthMoving(FindingCheck.Km(2000.0)))

  test("a placement reads as master's lint item"):
    val named = FindingCheck.Named(
      FindingPlaces.Finding.Id("zxs2019_places#1"),
      FindingCheck.Citekey("zxs2019_places"),
      FindingCheck.Name("Zxfort"),
      None
    )
    val fort = Geocode.Resolution(
      asked = Geocode.Resolution.Asked("Zxfort"),
      placeId = Place.Id("zx_fort"),
      label = Place.Label("Zxfort"),
      lon = Place.Lon(33.0),
      lat = Place.Lat(36.0)
    )
    assertEquals(
      FindingCheck.Detail.rawOf(FindingCheck.Placement(named, fort).detail),
      "zxs2019_places#1: 'Zxfort' → Zxfort [zx_fort] at 36.00 N 33.00 E"
    )

  test("a placeholder reads with its name, or says it has none"):
    val named = FindingCheck.Placeholder(
      FindingPlaces.Finding.Id("zxs2019_places#2"),
      FindingCheck.Citekey("zxs2019_places"),
      Some(FindingCheck.Name("Zxnowhere")),
      point(lat = 37.5, lon = 22.5),
      None
    )
    assertEquals(
      FindingCheck.Detail.rawOf(named.detail),
      "zxs2019_places#2: 'Zxnowhere' names no gazetteer place; placeholder point at 37.5000 N 22.5000 E"
    )
    assertEquals(
      FindingCheck.Detail.rawOf(FindingCheck.Placeholder(named.finding, named.citekey, None, named.point, None).detail),
      "zxs2019_places#2: no place name, placeholder point at 37.5000 N 22.5000 E"
    )

  test("the citekey of a finding is its id before the '#'"):
    assertEquals(
      FindingCheck.Citekey.rawOf(FindingCheck.Citekey.of(FindingPlaces.Finding.Id("zxa2001_edges#3"))),
      "zxa2001_edges"
    )

  test("an atlas grid square's centre is one of the 5°, 1° or 0.5° squares, either hemisphere"):
    assert(FindingCheck.gridCentre(point(lat = 37.5, lon = 22.5)))
    assert(FindingCheck.gridCentre(point(lat = 36.25, lon = 33.75)))
    assert(FindingCheck.gridCentre(point(lat = -37.5, lon = -22.5)))
    assert(!FindingCheck.gridCentre(point(lat = 36.0, lon = 33.0)))
    assert(!FindingCheck.gridCentre(point(lat = 37.5, lon = 22.4)))

  test("the great-circle distance is symmetric and zero for one point"):
    val one = point(lat = 30.0, lon = 30.0)
    val other = point(lat = 41.0, lon = 41.0)
    assertEquals(FindingCheck.Km.rawOf(FindingCheck.distance(from = one, to = one)), 0.0)
    assertEqualsDouble(
      FindingCheck.Km.rawOf(FindingCheck.distance(from = one, to = other)),
      FindingCheck.Km.rawOf(FindingCheck.distance(from = other, to = one)),
      1e-9
    )
    assert(FindingCheck.sameSpot(one = one, other = point(lat = 30.00000001, lon = 30.0)))
    assert(!FindingCheck.sameSpot(one = one, other = other))

  test("the fix lines read as master's"):
    assertEquals(
      FindingCheck.Detail.rawOf(FindingCheck.regeocoded(FindingCheck.Count(1))),
      "finding-geocode: 1 finding(s) moved to the place the current geocoder chooses"
    )
    assertEquals(
      FindingCheck.Detail.rawOf(FindingCheck.placed(FindingCheck.Count(1))),
      "finding-unplaced: 1 finding(s) given the point of the place they name"
    )
