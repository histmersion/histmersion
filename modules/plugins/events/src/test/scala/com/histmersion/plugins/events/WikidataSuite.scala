package com.histmersion
package plugins.events

import plugin.api.{CatalogueEvent, CatalogueQuery, Json, Plugin, Registry, Settings, WikidataId, Year}
import util.plugins.PluginSet

import munit.FunSuite

final class WikidataSuite extends FunSuite:
  private val kit = CatalogueKit(getClass.getClassLoader)
  private val links = CatalogueSettings.Links(
    home = Settings.Text("https://www.wikidata.org"),
    record = Settings.Text("https://www.wikidata.org/wiki/{id}")
  )
  private val catalogue = WikidataCatalogue(
    endpoint = Settings.Text("https://query.wikidata.org/sparql"),
    interval = Settings.Number(0L),
    configured = Settings.Text("Q188055:siege,bad,Q178561:battle"),
    languages = Settings.Text("en"),
    links = links
  )

  test("Wikidata replay reads its class through the host guard and deduplicates items"):
    assertEquals(
      kit.run(Plugin.Info.Id("events-wikidata"), kit.replay("wikidata")) { harness =>
        assertEquals(harness.status, PluginSet.Status.Registered)
        assertEquals(harness.requests, Vector.empty)
        val report = harness.readCatalogue(Registry.Id("wikidata"), CatalogueQuery(None, Year(499)))
        assertEquals(report.failure, None)
        assertEquals(report.refused, Vector.empty)
        val records = report.accepted.map(_.record)
        val alesia = records.find(_.id.plain == "Q131386").get
        assertEquals(alesia.label.plain, "Battle of Alesia")
        assertEquals(alesia.notBefore, Some(Year(-52)))
        assertEquals(alesia.notAfter, Some(Year(-52)))
        assertEquals(alesia.wikidata, Some(WikidataId("Q131386")))
        assertEquals(records.map(_.id).distinct.size, records.size)
        assertEquals(report.requests.size, 1)
        records.foreach(record => assertEquals(catalogue.reread(record), Some(record)))
      },
      Right(())
    )

  test("Wikidata queries preserve class order, convert BCE bounds and retain English labels"):
    assertEquals(
      catalogue.parts(CatalogueQuery(None, Year(499))).map(_.plain),
      Vector("class:Q188055", "class:Q178561")
    )
    val query = WikidataCatalogue.query(
      WikidataId("Q188055"),
      CatalogueQuery(Some(Year(-3000)), Year(-1)),
      Settings.Text("de, fr")
    )
    assert(query.contains("YEAR(?t) <= 0 && YEAR(?t) >= -2999"))
    assert(query.contains("wdt:P31/wdt:P279* wd:Q188055"))
    assert(query.contains("\"de,fr,en\""))
    assertEquals(WikidataCatalogue.point("Point(26.24 39.95)"), Some(39.95 -> 26.24))
    assertEquals(WikidataCatalogue.point("Point(x y)"), None)

  test("mythical and legendary statements cannot become attested"):
    Vector("Q24336466" -> "mythic", "Q26913948" -> "legendary", "Q122397289" -> "legendary").foreach {
      (legend, status) =>
        val row = Json
          .parse(
            s"""{"results":{"bindings":[{"item":{"value":"http://www.wikidata.org/entity/Q1"},"date":{"value":"-1183-01-01T00:00:00Z"},"legend":{"value":"http://www.wikidata.org/entity/$legend"}}]}}"""
          )
          .toOption
          .get
        assertEquals(
          WikidataCatalogue.parse(row, CatalogueEvent.Kind("siege"), links).toOption.get.head.historicity.plain,
          status
        )
    }
    assert(WikidataCatalogue.parse(Json.obj(Vector.empty), CatalogueEvent.Kind("battle"), links).isLeft)
