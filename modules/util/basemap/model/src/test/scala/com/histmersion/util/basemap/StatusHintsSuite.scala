package com.histmersion
package util.basemap

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class StatusHintsSuite extends FunSuite:
  private def layer(kind: Basemap.Layer): Basemap.LayerInfo = Basemap.LayerInfo(
    layer = kind.wire,
    present = Basemap.LayerInfo.Present.Present,
    file = Basemap.LayerInfo.File("fixture.pmtiles"),
    bytes = Basemap.LayerInfo.Bytes(0L),
    minZoom = None,
    maxZoom = None,
    bbox = None,
    tiles = None,
    tileType = None,
    attribution = Basemap.LayerInfo.Attribution("fixture"),
    version = None,
    error = None
  )

  private def hints(layers: Vector[Basemap.LayerInfo]): Vector[String] =
    StatusHints
      .hints(layers, StatusHints.styles(layers), Basemap.Status.FetchCommand("histmersion basemap fetch"))
      .map(Basemap.Status.Hints.rawOf)

  private def missing(layers: Vector[Basemap.LayerInfo]): Vector[Vector[String]] =
    StatusHints.styles(layers).map(_.missing.map(Basemap.Text.rawOf))

  test("an absent vector leaves both style states present without invented missing layers or hints"):
    assertEquals(
      StatusHints.styles(Vector.empty).map(_.id),
      Vector(
        Basemap.StyleState.Id("readable"),
        Basemap.StyleState.Id("physical")
      )
    )
    assertEquals(missing(Vector.empty), Vector(Vector.empty, Vector.empty))
    assertEquals(hints(Vector.empty), Vector.empty)
    assertEquals(hints(Vector(layer(Basemap.Layer.Labels))), Vector.empty)

  test("a whole vector layer with physical names needs no hints"):
    val layers = Vector(layer(Basemap.Layer.Vector), layer(Basemap.Layer.Labels))
    assertEquals(missing(layers), Vector(Vector.empty, Vector.empty))
    assertEquals(hints(layers), Vector.empty)

  test("legacy vector downloads retain the original three hints word for word"):
    val vector = layer(Basemap.Layer.Vector)
      .modify(_.kept)
      .setTo(Some(Basemap.Text("earth, water and land cover only (fetched before the drop list)")))
      .modify(_.dropped)
      .setTo(
        Vector("boundaries", "buildings", "landuse", "places", "pois", "roads", "transit")
          .map(Basemap.Text.lifted)
      )
    assertEquals(missing(Vector(vector)), Vector(Vector("boundaries", "landuse", "places", "roads"), Vector("landuse")))
    assertEquals(
      hints(Vector(vector)),
      Vector(
        "The vector layer was fetched before the base map kept land use and natural points: a style " +
          "can draw only coast, water and land cover from it. One `histmersion basemap fetch --layer vector` stores the broader " +
          "extract (or `histmersion basemap fetch` for everything); restyling never needs a download after that.",
        "The physical names (mountain ranges, deserts, peninsulas, lakes, major rivers, peaks) " +
          "are not downloaded: `histmersion basemap fetch --layer labels` adds them (about 20 MB read, about 1.4 MB kept).",
        "Readable and Physical need boundaries, landuse, places and roads, which this download " +
          "left out (basemap.vector.drop): `histmersion basemap fetch --layer vector --keep-all` stores the vector layer whole (about 1.5 GB at zoom 10; " +
          "`--dry-run` first says how much), or take those layers out of basemap.vector.drop and run `histmersion basemap fetch --layer vector`."
      )
    )

  test("style requirements ignore unrelated omissions and sort distinct common requirements"):
    val vector = layer(Basemap.Layer.Vector)
      .modify(_.dropped)
      .setTo(
        Vector(Basemap.Text("water"), Basemap.Text("pois"), Basemap.Text("earth"), Basemap.Text("water"))
      )
    assertEquals(missing(Vector(vector)), Vector(Vector("earth", "water"), Vector("earth", "water")))
    assert(hints(Vector(vector)).exists(_.startsWith("Readable and Physical need earth and water,")))

  test("a single incomplete style uses the original singular wording"):
    val vector = layer(Basemap.Layer.Vector).modify(_.dropped).setTo(Vector(Basemap.Text("roads")))
    val layers = Vector(vector, layer(Basemap.Layer.Labels))
    assertEquals(missing(layers), Vector(Vector("roads"), Vector.empty))
    assertEquals(hints(layers).size, 1)
    assert(hints(layers).exists(_.startsWith("Readable needs roads,")))

  test("a missing or unreadable vector never advertises dropped-layer hints"):
    Vector(
      layer(Basemap.Layer.Vector).modify(_.present).setTo(Basemap.LayerInfo.Present.Absent),
      layer(Basemap.Layer.Vector).modify(_.error).setTo(Some(Basemap.Text("unreadable")))
    ).foreach { vector =>
      val layers = Vector(vector.modify(_.dropped).setTo(Vector(Basemap.Text("water"))))
      assertEquals(missing(layers), Vector(Vector.empty, Vector.empty))
      assertEquals(hints(layers), Vector.empty)
    }

  test("an unreadable names archive is described as not downloaded"):
    val labels = layer(Basemap.Layer.Labels).modify(_.error).setTo(Some(Basemap.Text("unreadable")))
    val found = hints(Vector(layer(Basemap.Layer.Vector), labels))
    assertEquals(found.size, 1)
    assert(found.exists(_.contains("physical names")))
