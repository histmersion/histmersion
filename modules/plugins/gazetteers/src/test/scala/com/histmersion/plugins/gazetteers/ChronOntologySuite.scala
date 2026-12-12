package com.histmersion
package plugins.gazetteers

import plugin.api.{Http, Json, Plugin, Registry}
import util.plugins.PluginSet

import munit.FunSuite

final class ChronOntologySuite extends FunSuite:
  private val kit = GazetteerKit(getClass.getClassLoader)
  private val source = ChronOntology(Http.Url("https://example.org/periods"))

  test("ChronOntology replay registers and credits every accepted place"):
    assertEquals(
      kit.run(Plugin.Info.Id("gazetteer-chronontology"), kit.replay("chronontology")) { harness =>
        assertEquals(harness.status, PluginSet.Status.Registered)
        assertEquals(harness.requests, Vector.empty)
        val report = harness.readGazetteer(Registry.Id("chronontology"))
        assertEquals(report.failure, None)
        assertEquals(report.refused, Vector.empty)
        assertEquals(report.accepted.size, 3)
        assertEquals(
          report.accepted.flatMap(_.source).map(_.plain).distinct,
          Vector("ChronOntology (DAI), open access")
        )
        assertEquals(report.requests.size, 1)
      },
      Right(())
    )

  test("English preference, multilingual names, kinds, temporal bounds and regional metadata"):
    val records = source.read(kit.fixture("chronontology.json")).toOption.get
    assertEquals(records.map(_.label.plain), Vector("Middle Helladic", "Ptolemaic Period", "Quartär"))
    assertEquals(records.map(_.kind.plain), Vector("region", "polity", "feature"))
    assertEquals(
      records.map(_.period.map(p => p.start.plain -> p.end.plain)),
      Vector(Some(-2100 -> -1700), Some(-305 -> -30), Some(-2588000 -> -2588000))
    )
    assert(records.head.names.exists(n => n.lang.plain == "de" && n.name.plain == "Mittelhelladisch"))
    assert(records(1).properties.exists(_.plain.contains("Egypt")))
    assertEquals(source.read(kit.fixture("chronontology.json")), Right(records))

  test("only the first timespan is read, one-sided spans become points, invalid records are skipped"):
    val records = source.read(kit.fixture("chronontology-more.json")).toOption.get
    assertEquals(records.map(_.kind.plain), Vector("polity", "feature", "region"))
    assertEquals(
      records.map(_.period.map(p => p.start.plain -> p.end.plain)),
      Vector(Some(-1600 -> -1600), Some(-500 -> -500), None)
    )
    assertEquals(records(1).names.size, 3)
    assert(source.read(Json.obj(Vector.empty)).isLeft)
