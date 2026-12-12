package com.histmersion
package plugins.gazetteers

import plugin.api.{GazetteerRights, Http, Json, Plugin, Registry}
import util.plugins.PluginSet

import munit.FunSuite

final class CliopatriaSuite extends FunSuite:
  private val kit = GazetteerKit(getClass.getClassLoader)
  private val source =
    Cliopatria(Http.Url("https://example.org/polities.zip"), GazetteerRights.LicenceUrl("https://example.org/licence"))

  test("Cliopatria replays the ZIP through the guard with parents before slices"):
    assertEquals(
      kit.run(Plugin.Info.Id("gazetteer-cliopatria"), kit.replay("cliopatria")) { harness =>
        assertEquals(harness.status, PluginSet.Status.Registered)
        assertEquals(harness.requests, Vector.empty)
        val report = harness.readGazetteer(Registry.Id("cliopatria"))
        assertEquals(report.failure, None)
        assertEquals(report.refused, Vector.empty)
        assertEquals(report.accepted.size, 6)
        assert(report.accepted.take(3).forall(_.geometry.isEmpty))
        assertEquals(
          report.accepted.flatMap(_.source).map(_.plain).distinct,
          Vector("Cliopatria (Seshat Databank), CC BY 4.0")
        )
        assertEquals(report.requests.size, 1)
      },
      Right(())
    )

  test("slices retain dates, polygons, names, metadata and both parent relations"):
    val records = source.read(kit.fixture("cliopatria.geojson")).toOption.get
    assertEquals(
      records.map(_.id.plain),
      Vector(
        "cliopatria_hittite_empire_-1650_-1401",
        "cliopatria_hittite_empire_-1400_-1201",
        "cliopatria_kingdom_of_elam_-3200_-2701"
      )
    )
    assert(records.forall(_.kind.plain == "polity"))
    assert(records.head.geometry.exists(_.plain.contains("Polygon")))
    assert(records.head.properties.exists(_.plain.contains("Q170494")))
    assertEquals(records.lastOption.map(_.relations.size), Some(2))
    val parents = source.parents(records).map(p => p.id.plain -> p.period.map(s => s.start.plain -> s.end.plain)).toMap
    assertEquals(parents("cliopatria_hittite_empire"), Some(-1650 -> -1201))
    assertEquals(parents("cliopatria_sumerian_city_states"), Some(-3200 -> -2701))
    assertEquals(source.read(kit.fixture("cliopatria.geojson")), Right(records))

  test("alternate year encodings, undated slices, existing parents and malformed records"):
    val records = source.read(kit.fixture("cliopatria-more.geojson")).toOption.get
    assertEquals(records.size, 6)
    assert(records.exists(_.id.plain == "cliopatria_lydia_-680_-547"))
    assert(records.exists(_.period.isEmpty))
    assert(source.parents(records).map(_.id).distinct.size == source.parents(records).size)
    val huge =
      Json.parse("""[{"properties":{"Name":"Deep","FromYear":-3000000000,"ToYear":0},"geometry":null}]""").toOption.get
    assertEquals(source.read(huge).toOption.get.head.period, None)
    assertEquals(source.read(Json.array(Vector.empty)), Right(Vector.empty))
