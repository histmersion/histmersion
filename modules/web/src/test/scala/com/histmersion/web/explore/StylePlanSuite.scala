package com.histmersion
package web.explore

import web.kernel.map.JsValue

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class StylePlanSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(200), property)
    assert(result.passed, result.status.toString)

  private val style: JsValue = JsValue.parsed(
    """{"version":8,
      |"metadata":{"histmersion:sources":{"osm":"vector","ne":"labels","sea":"bathymetry","contours":"contours","lc":"vector"}},
      |"sources":{
      | "osm":{"type":"vector","tiles":["/api/basemap/vector/{z}/{x}/{y}?v={version}"],"maxzoom":10},
      | "lc":{"type":"vector","tiles":["/api/basemap/vector/{z}/{x}/{y}?v={version}&layers=landcover:a"],"maxzoom":7,"attribution":"ESA"},
      | "ne":{"type":"vector","tiles":["/api/basemap/labels/{z}/{x}/{y}?v={version}"]},
      | "sea":{"type":"raster-dem","tiles":["/api/basemap/bathymetry/{z}/{x}/{y}?v={version}"]},
      | "contours":{"type":"vector","tiles":["contours://{z}/{x}/{y}"]}},
      |"layers":[
      | {"id":"background","type":"background"},
      | {"id":"sea-depth","type":"color-relief","source":"sea"},
      | {"id":"earth","type":"fill","source":"osm"},
      | {"id":"landcover","type":"fill","source":"lc"},
      | {"id":"contours","type":"line","source":"contours"},
      | {"id":"cities","type":"symbol","source":"osm","layout":{"text-field":["coalesce",["get","name:{lang}"],["get","name"]]}},
      | {"id":"ranges","type":"symbol","source":"ne","layout":{"text-field":"name:{lang}"}}],
      |"font-faces":{"Noto Sans Regular":[{"url":"/web/vendor/noto-sans/a.woff2"}]}}""".stripMargin
  )

  private val ready: Gen[StylePlan.Ready] =
    for
      version <- Gen.alphaNumStr.suchThat(_.nonEmpty)
      deepest <- Gen.option(Gen.choose(0, 14))
      attribution <- Gen.oneOf("", "© OSM")
      relief <- Gen.oneOf(StylePlan.Ready.Relief.values.toSeq)
    yield StylePlan.Ready(
      version = version,
      deepest = deepest,
      attribution = attribution,
      bounds = None,
      relief = relief
    )

  private val plan: Gen[StylePlan] =
    for
      layers <- Gen.someOf("vector", "labels", "bathymetry", "contours", "terrain")
      readies <- Gen.listOfN(layers.size, ready)
      names <- Gen.oneOf(MapPrefs.Shown.values.toSeq)
      depth <- Gen.oneOf(MapPrefs.Shown.values.toSeq)
      language <- Gen.oneOf(MapPrefs.Language.offered.map(_._1))
      contours <- Gen.option(Gen.const("contours://level/{z}/{x}/{y}"))
    yield StylePlan(
      origin = StylePlan.Origin("http://127.0.0.1:8000"),
      downloaded = layers.toSeq.zip(readies).toMap,
      names = names,
      seaDepth = depth,
      nameKey = language.nameKey,
      contours = contours
    )

  private def layerIds(document: JsValue): Vector[String] =
    document.field("layers").elements.flatMap(_.field("id").asText)

  private def placeholders(value: JsValue): Boolean = value match
    case JsValue.Text(text)                                   => text.contains("{lang}") || text.contains("{version}")
    case JsValue.Listed(items)                                => items.exists(placeholders)
    case JsValue.Record(fields)                               => fields.values.exists(placeholders)
    case JsValue.Absent | JsValue.Number(_) | JsValue.Flag(_) => false

  test("every drawn layer names a source the plan kept, and no placeholder survives"):
    holds(Prop.forAll(plan) { chosen =>
      val resolved = chosen.resolved(style)
      val sources = resolved.field("sources").entries.keySet
      resolved.field("layers").elements.forall(layer => layer.field("source").asText.forall(sources.contains)) &&
      !placeholders(resolved) && resolved.field("metadata") == JsValue.Absent
    })

  test("a source is kept exactly when its layer is downloaded; the contours exactly when they are drawn"):
    holds(Prop.forAll(plan) { chosen =>
      val sources = chosen.resolved(style).field("sources")
      val kept = sources.entries.keySet
      kept.contains("osm") == chosen.downloaded.contains("vector") &&
      kept.contains("ne") == chosen.downloaded.contains("labels") &&
      kept.contains("sea") == chosen.downloaded.contains("bathymetry") &&
      kept.contains("contours") == chosen.contours.isDefined &&
      chosen.contours.forall(address =>
        sources.field("contours").field("tiles") == JsValue.listed(JsValue.Text(address))
      )
    })

  test("contours are drawn from the terrain only when its relief is deep"):
    holds(Prop.forAll(ready, Gen.alphaNumStr) { (terrain, host) =>
      val origin = StylePlan.Origin(s"http://$host")
      val found = StylePlan.terrain(Map("terrain" -> terrain), origin)
      found.isDefined == (terrain.relief == StylePlan.Ready.Relief.Deep) &&
      found.forall(chosen =>
        chosen.address == s"http://$host/api/basemap/terrain/{z}/{x}/{y}?v=${terrain.version}" &&
          chosen.deepest == terrain.deepest.getOrElse(8)
      ) && StylePlan.terrain(Map.empty, origin).isEmpty
    })

  test("hidden names drop every symbol layer; shown names keep the downloaded ones"):
    holds(Prop.forAll(plan) { chosen =>
      val symbols = chosen.resolved(style).field("layers").elements.filter(_.field("type").asText.contains("symbol"))
      chosen.names match
        case MapPrefs.Shown.Hidden  => symbols.isEmpty
        case MapPrefs.Shown.Visible =>
          symbols.nonEmpty == (chosen.downloaded.contains("vector") || chosen.downloaded.contains("labels"))
    })

  test("the sea depth layers are shown or hidden as asked"):
    holds(Prop.forAll(plan.suchThat(_.downloaded.contains("bathymetry"))) { chosen =>
      val depth = chosen.resolved(style).field("layers").elements.filter(_.field("source").asText.contains("sea"))
      val asked = if chosen.seaDepth == MapPrefs.Shown.Visible then "visible" else "none"
      depth.nonEmpty && depth.forall(_.field("layout").field("visibility").asText.contains(asked))
    })

  test("tiles are absolute on the page's origin and carry the layer's version"):
    val chosen = StylePlan(
      origin = StylePlan.Origin("http://127.0.0.1:8000"),
      downloaded = Map(
        "vector" -> StylePlan.Ready(
          version = "v7",
          deepest = Some(12),
          attribution = "© OSM",
          bounds = Some(Vector(-10.0, 30.0, 40.0, 60.0)),
          relief = StylePlan.Ready.Relief.Shallow
        )
      ),
      names = MapPrefs.Shown.Visible,
      seaDepth = MapPrefs.Shown.Hidden,
      nameKey = MapPrefs.Language.local.nameKey,
      contours = None
    )
    val resolved = chosen.resolved(style)
    val osm = resolved.field("sources").field("osm")
    assertEquals(
      osm.field("tiles").elements.flatMap(_.asText),
      Vector("http://127.0.0.1:8000/api/basemap/vector/{z}/{x}/{y}?v=v7")
    )
    assertEquals(osm.field("maxzoom").asNumber, Some(12.0))
    assertEquals(osm.field("attribution").asText, Some("© OSM"))
    assertEquals(osm.field("bounds").elements.flatMap(_.asNumber), Vector(-10.0, 30.0, 40.0, 60.0))
    assertEquals(resolved.field("sources").field("lc").field("maxzoom").asNumber, Some(7.0))
    assertEquals(resolved.field("sources").field("lc").field("attribution").asText, Some("ESA"))
    assertEquals(layerIds(resolved), Vector("background", "earth", "landcover", "cities"))
    assertEquals(
      resolved.field("font-faces").field("Noto Sans Regular").elements.flatMap(_.field("url").asText),
      Vector("http://127.0.0.1:8000/web/vendor/noto-sans/a.woff2")
    )

  test("the language replaces the placeholder in every text field, deep in expressions too"):
    val ready = StylePlan.Ready(
      version = "1",
      deepest = None,
      attribution = "",
      bounds = None,
      relief = StylePlan.Ready.Relief.Shallow
    )
    val chosen = StylePlan(
      origin = StylePlan.Origin(""),
      downloaded = Map("vector" -> ready, "labels" -> ready),
      names = MapPrefs.Shown.Visible,
      seaDepth = MapPrefs.Shown.Hidden,
      nameKey = MapPrefs.Language.read("de").fold("")(_.nameKey),
      contours = None
    )
    val layers = chosen.resolved(style).field("layers")
    val fields = layers.elements.map(_.field("layout").field("text-field")).filter(_ != JsValue.Absent)
    assertEquals(
      fields,
      Vector(
        JsValue.listed(
          JsValue.Text("coalesce"),
          JsValue.listed(JsValue.Text("get"), JsValue.Text("name:de")),
          JsValue.listed(JsValue.Text("get"), JsValue.Text("name"))
        ),
        JsValue.Text("name:de")
      )
    )

  test("the online style draws the configured tiles over the page's background, darkened when asked"):
    val document = StylePlan.online(
      template = "https://{s}.tile.example/{z}/{x}/{y}.png",
      deepest = 12,
      darkened = true,
      background = JsValue.Text("surface"),
      fonts = style.field("font-faces"),
      origin = StylePlan.Origin("http://h")
    )
    assertEquals(
      document.field("font-faces").field("Noto Sans Regular").elements.flatMap(_.field("url").asText),
      Vector("http://h/web/vendor/noto-sans/a.woff2")
    )
    assert(document.field("sources").field("online").field("attribution").asText.exists(_.contains("OpenStreetMap")))
    val muted = StylePlan.online(
      template = "https://{s}.tile.openstreetmap.fr/hot/{z}/{x}/{y}.png",
      deepest = 12,
      darkened = false,
      background = JsValue.Text("surface"),
      fonts = JsValue.Absent,
      origin = StylePlan.Origin("")
    )
    assert(
      muted.field("sources").field("online").field("attribution").asText.exists(_.contains("Humanitarian OSM Team"))
    )
    assertEquals(
      document.field("sources").field("online").field("tiles").elements.flatMap(_.asText),
      Vector(
        "https://a.tile.example/{z}/{x}/{y}.png",
        "https://b.tile.example/{z}/{x}/{y}.png",
        "https://c.tile.example/{z}/{x}/{y}.png"
      )
    )
    assertEquals(document.field("sources").field("online").field("maxzoom").asNumber, Some(12.0))
    assertEquals(layerIds(document), Vector("background", "online"))
    assertEquals(
      document.field("layers").elements.head.field("paint").field("background-color"),
      JsValue.Text("surface")
    )
    assertEquals(document.field("layers").elements(1).field("paint").field("raster-hue-rotate").asNumber, Some(180.0))
    val light =
      StylePlan.online(
        "https://t/{z}/{x}/{y}.png",
        12,
        darkened = false,
        background = JsValue.Text("x"),
        fonts = JsValue.Absent,
        origin = StylePlan.Origin("")
      )
    assertEquals(light.field("layers").elements(1).field("paint"), JsValue.Record(Map.empty))
