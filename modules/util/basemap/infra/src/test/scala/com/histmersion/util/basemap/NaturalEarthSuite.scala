package com.histmersion
package util.basemap

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import munit.FunSuite

final class NaturalEarthSuite extends FunSuite:
  private def labels(properties: String, geometry: String): Vector[NaturalEarth.Label] =
    val document = readFromString[Json](
      s"""{"type":"FeatureCollection","features":[{"type":"Feature","properties":$properties,"geometry":$geometry}]}"""
    )
    NaturalEarth
      .parse(Basemap.Text("synthetic.geojson"), document, NaturalEarth.FeatureLimit(16))
      .getOrElse(fail("feature parse"))

  private def only(properties: String, geometry: String): NaturalEarth.Label =
    val found = labels(properties = properties, geometry = geometry)
    assertEquals(found.size, 1)
    found.headOption.getOrElse(fail("missing label"))

  private def position(label: NaturalEarth.Label): (Double, Double) =
    (
      NaturalEarth.Label.Longitude.rawOf(label.position.longitude),
      NaturalEarth.Label.Latitude.rawOf(label.position.latitude)
    )

  private def point: String = """{"type":"Point","coordinates":[12,34,8]}"""

  test("physical classes are normalized while artificial and administrative features are omitted"):
    Vector(
      " RANGE/MTN " -> "range",
      "Pen/cape" -> "peninsula",
      "Wetlands" -> "wetland",
      "Geoarea" -> "region",
      "Island group" -> "island_group",
      "Spot elevation" -> "peak",
      "Alkaline lake" -> "lake",
      "Gorge" -> "valley"
    ).foreach { (source, expected) =>
      val label = only(properties = s"""{"featurecla":"$source","name":"Synthetic"}""", geometry = point)
      assertEquals(NaturalEarth.Label.Kind.rawOf(label.kind), expected)
      assertEquals(position(label), (12.0, 34.0))
    }
    Vector("Reservoir", "Canal", "Populated place", "Admin-0 country", "Road", "unknown").foreach { kind =>
      assertEquals(
        labels(properties = s"""{"featurecla":"$kind","name":"Synthetic"}""", geometry = point),
        Vector.empty
      )
    }

  test("local and translated names retain stable order and Chinese script names"):
    val label = only(
      properties =
        """{"FEATURECLA":"desert","NAME":"  Local  ","NAME_ZHT":"繁體","NAME_ZH":"简体","NAME_FR":" Français ","NAME_EN":"English","name_xyzw":"ignored","name_ab":null,"name_cd":" "}""",
      geometry = point
    )
    assertEquals(
      label.names.map((language, name) =>
        NaturalEarth.Label.Language.rawOf(language) -> NaturalEarth.Label.Name.rawOf(name)
      ),
      Vector(
        "name" -> "Local",
        "name:en" -> "English",
        "name:fr" -> "Français",
        "name:zh-Hans" -> "简体",
        "name:zh-Hant" -> "繁體"
      )
    )
    assertEquals(
      only(properties = """{"featurecla":"desert","NAME_EN":"English only"}""", geometry = point).names.size,
      1
    )
    assertEquals(
      labels(properties = """{"featurecla":"desert","NAME_FR":"French only"}""", geometry = point),
      Vector.empty
    )
    val numbered = only(properties = """{"featurecla":"pass","name":42}""", geometry = point)
    assertEquals(numbered.names.map((_, name) => NaturalEarth.Label.Name.rawOf(name)), Vector("42"))

  test("minimum label zoom precedes minimum zoom and scalerank with rounding and a zero floor"):
    Vector(
      "\"MIN_LABEL\":9.5,\"min_zoom\":2" -> 10,
      "\"min_label\":4.3" -> 4,
      "\"min_zoom\":8" -> 8,
      "\"scalerank\":2" -> 3,
      "\"min_label\":-2" -> 0,
      "\"min_label\":\" 7.6 \"" -> 8,
      "\"unrelated\":0" -> 6
    ).foreach { (extra, expected) =>
      val label =
        only(properties = s"""{"featurecla":"plateau","name":"Synthetic",$extra,"max_label":12.6}""", geometry = point)
      assertEquals(PmTiles.Zoom.rawOf(label.minimum), expected)
      assertEquals(label.maximum.map(PmTiles.Zoom.rawOf), Some(13))
    }

  test("a concave polygon uses an interior scanline when its centroid falls outside"):
    val label = only(
      properties = """{"featurecla":"plain","name":"C-shaped plain"}""",
      geometry = """{"type":"Polygon","coordinates":[[[0,0],[12,0],[12,3],[3,3],[3,9],[12,9],[12,12],[0,12],[0,0]]]}"""
    )
    assertEquals(position(label), (1.5, 6.0))
    assertEquals(label.lines, Vector.empty)

  test("the largest exterior polygon determines placement independently of holes and smaller components"):
    val label = only(
      properties = """{"featurecla":"island group","name":"Synthetic archipelago"}""",
      geometry =
        """{"type":"MultiPolygon","coordinates":[[[[20,20],[21,20],[21,21],[20,21],[20,20]]],[[[0,0],[8,0],[8,8],[0,8],[0,0]],[[1,1],[7,1],[7,7],[1,7],[1,1]]]]}"""
    )
    assertEquals(position(label), (4.0, 4.0))

  test("rivers keep valid line parts and choose the midpoint of the part with the most vertices"):
    val geometry = """{"type":"MultiLineString","coordinates":[[[10,0],[30,0]],[[1,0],[2,1],[3,2],[4,3]],[[0,0]]]}"""
    val river =
      only(properties = """{"featurecla":"River","name":"Synthetic river","elevation":100}""", geometry = geometry)
    assertEquals(position(river), (3.0, 2.0))
    assertEquals(river.lines.map(_.size), Vector(2, 4))
    assertEquals(river.elevation, None)
    val valley = only(properties = """{"featurecla":"Valley","name":"Synthetic valley"}""", geometry = geometry)
    assertEquals(valley.lines, Vector.empty)
    assertEquals(position(valley), (3.0, 2.0))
    val single = only(
      properties = """{"featurecla":"river","name":"Single river"}""",
      geometry = """{"type":"LineString","coordinates":[[0,0],[2,3],[4,0]]}"""
    )
    assertEquals(position(single), (2.0, 3.0))

  test("peak elevation is rounded and missing or unusable geometry is omitted"):
    val peak =
      only(properties = """{"featurecla":"mountain","name":"Synthetic summit","elevation":"123.6"}""", geometry = point)
    assertEquals(peak.elevation.map(NaturalEarth.Label.Elevation.rawOf), Some(124L))
    Vector(
      "null",
      "{}",
      """{"type":"Point","coordinates":[1]}""",
      """{"type":"Polygon","coordinates":[]}""",
      """{"type":"LineString","coordinates":[[1,2]]}""",
      """{"type":"GeometryCollection","geometries":[]}"""
    ).foreach { geometry =>
      assertEquals(
        labels(properties = """{"featurecla":"mountain","name":"Synthetic"}""", geometry = geometry),
        Vector.empty
      )
    }

  test("a feature budget rejects the document before collecting labels and malformed collections are typed failures"):
    val document = readFromString[Json]("""{"features":[{},{}]}""")
    assert(NaturalEarth.parse(Basemap.Text("large.geojson"), document, NaturalEarth.FeatureLimit(1)).isLeft)
    assertEquals(
      NaturalEarth
        .parse(Basemap.Text("empty.geojson"), Json.obj("features" -> Json.arr()), NaturalEarth.FeatureLimit(0)),
      Right(Vector.empty)
    )
    assert(NaturalEarth.parse(Basemap.Text("wrong.geojson"), Json.obj(), NaturalEarth.FeatureLimit(8)).isLeft)
