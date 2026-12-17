package com.histmersion
package domain.catalogue.places

import munit.FunSuite

final class PointAreasSuite extends FunSuite:
  private def listed(id: String, findings: Int = 0, alone: Int = 0, pinned: Int = 0): PointAreas.Listed =
    PointAreas.Listed(
      Place.Id.lifted(id),
      Place.Label.lifted(s"Zx $id"),
      PointAreas.Source("geonames"),
      Place.Kind("region"),
      PointAreas.Dating.Undated,
      findings = PointAreas.Count.lifted(findings),
      alone = PointAreas.Count.lifted(alone),
      pinned = PointAreas.Count.lifted(pinned)
    )

  private def text(value: PointAreas.Text): String = PointAreas.Text.rawOf(value)

  test("a listed place says how many findings it holds and whether a person's evidence keeps it"):
    assertEquals(text(listed("a").detail), "Zx a (geonames region, undated)")
    assertEquals(
      text(listed("a", findings = 1).detail),
      "Zx a (geonames region, undated): 1 finding, also at another place"
    )
    assertEquals(
      text(listed("a", findings = 1, alone = 1).detail),
      "Zx a (geonames region, undated): 1 finding, at no other place"
    )
    assertEquals(
      text(listed("a", findings = 3, alone = 2).detail),
      "Zx a (geonames region, undated): 3 findings, 2 of them at no other place"
    )
    assertEquals(
      text(listed("a", findings = 2).detail),
      "Zx a (geonames region, undated): 2 findings, each also at another place"
    )
    assert(text(listed("a", pinned = 1).detail).endsWith("move or reset those first"))

  test("the listing counts every place and lists the groups, every holder, then a sample up to the limit"):
    val groups = Vector(
      PointAreas
        .Group(PointAreas.Source("wikidata"), Place.Kind("region"), PointAreas.Dating.Dated, PointAreas.Count(2)),
      PointAreas.Group(
        PointAreas.Source("geonames"),
        Place.Kind("region"),
        PointAreas.Dating.Undated,
        PointAreas.Count(1)
      )
    )
    val found = PointAreas.listing(
      groups,
      holders = Vector(listed("b", findings = 1), listed("c", findings = 3)),
      sample = Vector(listed("a"), listed("b"), listed("d")),
      limit = PointAreas.Count(5)
    )
    assertEquals(PointAreas.Count.rawOf(found.count), 3)
    assertEquals(
      found.items.map(item => text(item.target)),
      Vector("geonames · region · undated", "wikidata · region · dated", "c", "b", "a")
    )
    assertEquals(text(found.items.head.detail), "1 place")

  test("no place of an area kind lists nothing"):
    assertEquals(
      PointAreas.listing(Vector.empty, holders = Vector.empty, sample = Vector.empty, limit = PointAreas.Count(5)),
      PointAreas.Listing(PointAreas.Count.none, Vector.empty)
    )

  test("the fix line says what was removed, matched again and left"):
    assertEquals(
      text(PointAreas.Removal.none.line),
      "place-imported-point-area: 0 point-only imported area(s) removed"
    )
    assertEquals(
      text(
        PointAreas
          .Removal(
            removed = PointAreas.Count(4),
            remaining = PointAreas.Count(2),
            findings = PointAreas.Count(3),
            sources = PointAreas.Count(1)
          )
          .line
      ),
      "place-imported-point-area: 4 point-only imported area(s) removed, 3 findings of 1 source matched to places " +
        "again, 2 still to remove"
    )

  test("a place's dating reads end-only before open, open only when both ends are"):
    assertEquals(
      PointAreas.Dating.of(startUnknown = true, lowerOpen = true, upperOpen = true),
      PointAreas.Dating.EndOnly
    )
    assertEquals(
      PointAreas.Dating.of(startUnknown = false, lowerOpen = true, upperOpen = true),
      PointAreas.Dating.Undated
    )
    assertEquals(
      PointAreas.Dating.of(startUnknown = false, lowerOpen = true, upperOpen = false),
      PointAreas.Dating.Dated
    )

  test("a grid relocation reads as master's lint item"):
    val move = GridRelocation(
      id = Place.Id("pleiades_1"),
      label = Place.Label("Zxtown"),
      from = Place.Point(lat = Place.Lat(37.5), lon = Place.Lon(22.5)),
      ref = GridRelocation.Ref("wikidata:Q1"),
      to = Place.Point(lat = Place.Lat(37.4), lon = Place.Lon(22.4))
    )
    assertEquals(
      GridRelocation.Detail.rawOf(move.detail),
      "Zxtown: location approximate (atlas grid square) at 37.50 N 22.50 E → wikidata:Q1's point 37.4000 N 22.4000 E, 14 km"
    )
