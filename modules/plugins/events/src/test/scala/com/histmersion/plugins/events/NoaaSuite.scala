package com.histmersion
package plugins.events

import plugin.api.{CatalogueQuery, EventCatalogue, Http, Plugin, Registry, Settings, Year}
import plugin.testkit.HttpMode
import util.http.{Response, Status, Url}
import util.plugins.PluginSet
import util.storage.Content

import munit.FunSuite

final class NoaaSuite extends FunSuite:
  private val kit = CatalogueKit(getClass.getClassLoader)
  private val links = CatalogueSettings.Links(
    home = Settings.Text("https://www.ngdc.noaa.gov/hazard/"),
    record = Settings.Text("https://www.ngdc.noaa.gov/hazel/view/hazards/{dataset}/event-more-info/{id}")
  )
  private val query = CatalogueQuery(None, Year(499))
  private val catalogue = NoaaCatalogue(
    endpoint = Settings.Text("https://www.ngdc.noaa.gov/hazel/hazard-service/api/v1"),
    pageSize = Settings.Number(200L),
    interval = Settings.Number(0L),
    datasets = Settings.Text("earthquakes,volcanoes,bogus,tsunamis"),
    links = links
  )

  Vector("earthquakes", "volcanoes", "tsunamis").foreach { dataset =>
    test(s"NOAA $dataset replay registers and reads its first page through manifest grants"):
      assertEquals(
        kit.run(Plugin.Info.Id("events-noaa"), kit.replay(s"noaa-$dataset")) { harness =>
          assertEquals(harness.status, PluginSet.Status.Registered)
          assertEquals(harness.requests, Vector.empty)
          val page =
            harness.readCatalogue(Registry.Id("noaa"), EventCatalogue.ReadPart.of(s"$dataset:1"), query).toOption.get
          assert(page.events.nonEmpty)
          assertEquals(harness.requests.size, 1)
          page.events.foreach(record => assertEquals(catalogue.reread(record), Some(record)))
        },
        Right(())
      )
  }

  test("NOAA keeps magnitude only for earthquakes, VEI only for volcanoes and validity for tsunamis"):
    val eq = NoaaCatalogue
      .record(
        NoaaCatalogue.Dataset.Earthquakes,
        kit.fixture("noaa_earthquakes.json").asObject.get("items").get.asArray.get.head,
        links
      )
      .get
    assertEquals(eq.id.plain, "earthquake:1")
    assertEquals(eq.label.plain, "Earthquake, Jordan: Bab-A-Daraa,Al-Karak")
    assertEquals(eq.magnitude.map(_.plain), Some(7.3))
    assertEquals(eq.notBefore, Some(Year(-2150)))
    val volcanoes = kit
      .fixture("noaa_volcanoes.json")
      .asObject
      .get("items")
      .get
      .asArray
      .get
      .flatMap(row => NoaaCatalogue.record(NoaaCatalogue.Dataset.Volcanoes, row, links))
    val thera = volcanoes.find(_.id.plain == "volcano:1351").get
    assertEquals(thera.group.map(_.plain), Some("volcano:212040"))
    assertEquals(thera.vei.map(_.plain), Some(7))
    val tsunamis = kit
      .fixture("noaa_tsunamis_events.json")
      .asObject
      .get("items")
      .get
      .asArray
      .get
      .flatMap(row => NoaaCatalogue.record(NoaaCatalogue.Dataset.Tsunamis, row, links))
    assertEquals(tsunamis.find(_.id.plain == "tsunami:1").map(_.historicity.plain), Some("contested"))
    assertEquals(tsunamis.find(_.id.plain == "tsunami:3").map(_.historicity.plain), Some("attested"))
    assert(tsunamis.forall(e => e.vei.isEmpty && e.magnitude.isEmpty))

  test("NOAA's full runner follows pagination and every dataset starts at page one"):
    assertEquals(catalogue.parts(query).map(_.plain), Vector("earthquakes:1", "volcanoes:1", "tsunamis:1"))
    assert(catalogue.everyPartEachImport.plain)
    val replies = (for dataset <- Vector("earthquakes", "volcanoes", "tsunamis"); page <- Vector(1, 2) yield
      val path = if dataset == "tsunamis" then "tsunamis/events" else dataset
      Url.lift.carried(
        Http.Url.of(
          s"https://www.ngdc.noaa.gov/hazel/hazard-service/api/v1/$path?maxYear=499&itemsPerPage=200&page=$page"
        )
      ) -> Response(Status(200), Vector.empty, Content.utf8("""{"items":[],"totalPages":2}"""))
    ).toMap
    assertEquals(
      kit.run(Plugin.Info.Id("events-noaa"), HttpMode.Stub(replies)) { harness =>
        val report = harness.readCatalogue(Registry.Id("noaa"), query)
        assertEquals(report.failure, None)
        assertEquals(report.pages.size, 6)
        assertEquals(report.requests.size, 6)
      },
      Right(())
    )
