package com.histmersion
package plugins.gazetteers

import plugin.api.{GazetteerRights, Http, Json, Plugin, Registry}
import plugin.testkit.{HttpMode, PluginHarness}
import util.plugins.PluginSet

import munit.FunSuite

final class AwmcSuite extends FunSuite:
  private val kit = GazetteerKit(getClass.getClassLoader)
  private val source =
    Awmc(Http.Url("https://example.org/awmc"), GazetteerRights.LicenceUrl("https://example.org/licence"))
  private val id = Plugin.Info.Id("gazetteer-awmc")

  test("AWMC replay goes through discovery, grants, the guard and attribution"):
    assertEquals(
      kit.run(id, kit.replay("awmc")) { harness =>
        assertEquals(harness.status, PluginSet.Status.Registered)
        assertEquals(harness.requests, Vector.empty)
        val report = harness.readGazetteer(Registry.Id("awmc"))
        assertEquals(report.failure, None)
        assertEquals(report.refused, Vector.empty)
        assertEquals(
          report.accepted.map(_.id.plain),
          Vector("awmc_pleiades_511444", "awmc_pleiades_511405", "awmc_pleiades_511171")
        )
        assertEquals(
          report.accepted.map(_.source.map(_.plain)).distinct,
          Vector(Some("Ancient World Mapping Center (UNC), ODbL"))
        )
        assertEquals(report.requests.size, 1)
      },
      Right(())
    )

  test("AWMC keeps the geometry, names, notes and Pleiades identity"):
    val places = source.read(kit.fixture("awmc.geojson")).toOption.get
    assertEquals(places.map(_.label.plain), Vector("Thynias", "Salmydessos", "Asticus M."))
    assertEquals(places.map(_.kind.plain), Vector("region", "region", "feature"))
    assert(places.forall(_.names.size == 1))
    assert(places.head.geometry.exists(_.plain.contains("MultiLineString")))
    assert(places.head.properties.exists(_.plain.contains("pleiadesId")))
    assert(places.lastOption.flatMap(_.properties).exists(_.plain.contains("notes")))
    assert(places.forall(_.source.isEmpty))
    assertEquals(source.read(kit.fixture("awmc.geojson")), Right(places))

  test("AWMC alternate keys and kinds, missing titles, null geometry and array roots"):
    val json = kit.fixture("awmc-more.geojson")
    val places = source.read(json).toOption.get
    assertEquals(places.map(_.kind.plain), Vector("region", "feature", "feature", "feature", "region"))
    assertEquals(places.head.id.plain, "awmc_ubii")
    assert(places(2).geometry.isEmpty)
    assertEquals(source.read(Json.array(json.asObject.get("features").get.asArray.get)), Right(places))
    assert(source.read(Json.obj(Vector.empty)).isLeft)
    assertEquals(source.read(Json.array(Vector.empty)), Right(Vector.empty))

  test("unknown settings, disabled plugins and upstream failures do not produce places"):
    assertEquals(
      kit.run(id, block = PluginHarness.Block("enabled = false"))(_.status),
      Right(PluginSet.Status.Disabled)
    )
    assert(kit.run(id, block = PluginHarness.Block("url = \"https://elsewhere.example\""))(_.status).exists {
      case PluginSet.Status.Failed(_)                              => true
      case PluginSet.Status.Registered | PluginSet.Status.Disabled => false
    })
    assert(kit.run(id, HttpMode.offline)(_.fetchGazetteer(Registry.Id("awmc"))).exists(_.isLeft))
    assertEquals(
      kit.run(id, block = PluginHarness.Block("dataset-url = \"https://outside.example/places\"")) { harness =>
        assert(harness.fetchGazetteer(Registry.Id("awmc")).isLeft)
        assertEquals(harness.requests, Vector.empty)
      },
      Right(())
    )
