package com.histmersion
package plugins.events

import plugin.api.{CatalogueEvent, CatalogueQuery, EventCatalogue, Json, Plugin, Registry, Settings, Year}
import util.plugins.PluginSet

import munit.FunSuite

final class GvpSuite extends FunSuite:
  private val kit = CatalogueKit(getClass.getClassLoader)
  private val links = CatalogueSettings.Links(
    home = Settings.Text("https://volcano.si.edu"),
    record = Settings.Text("https://volcano.si.edu/volcano.cfm?vn={id}")
  )
  private val catalogue = GvpCatalogue(
    endpoint = Settings.Text("https://webservices.volcano.si.edu/geoserver/GVP-VOTW/ows"),
    pageSize = Settings.Number(5000L),
    windowYears = Settings.Number(1000L),
    interval = Settings.Number(0L),
    floor = Settings.Number(-9700L),
    minimum = Settings.Number(-12000L),
    links = links
  )

  test("GVP replay registers, reads a window through the guard, and keeps uncertainty"):
    assertEquals(
      kit.run(Plugin.Info.Id("events-gvp"), kit.replay("gvp")) { harness =>
        assertEquals(harness.status, PluginSet.Status.Registered)
        assertEquals(harness.requests, Vector.empty)
        val report = harness.readCatalogue(Registry.Id("gvp"), CatalogueQuery(Some(Year(-2000)), Year(-1001)))
        assertEquals(report.parts.map(_.plain), Vector("years:-2000..-1001"))
        assertEquals(report.failure, None)
        assertEquals(report.refused, Vector.empty)
        val thera = report.accepted.find(_.record.id == CatalogueEvent.Id("13879")).get.record
        assertEquals(thera.notBefore, Some(Year(-1624)))
        assertEquals(thera.notAfter, Some(Year(-1596)))
        assertEquals(thera.beginBy, None)
        assertEquals(thera.endFrom, None)
        assertEquals(report.requests.size, 1)
      },
      Right(())
    )

  test("GVP preserves dating evidence, geometry, volcano grouping and names"):
    val records = GvpCatalogue.parse(kit.fixture("gvp.json"), links).toOption.get.events
    val thera = records.head
    assertEquals(thera.label.plain, "Eruption of Santorini")
    assertEquals(thera.vei.map(_.plain), Some(7))
    assertEquals(thera.group.map(_.plain), Some("volcano:212040"))
    assertEquals(thera.central, Some(Year(-1610)))
    assertEquals(thera.plusMinus.map(_.plain), Some(14L))
    assertEquals(thera.datingMethod.map(_.plain), Some("Isotopic: 14C (calibrated)"))
    assertEquals(thera.lat.map(_.plain), Some(36.404))
    assertEquals(records.lastOption.flatMap(_.notAfter), Some(Year(47)))
    records.foreach(record => assertEquals(catalogue.reread(record), Some(record)))

  test("GVP windows cover a range once and truncation is a named failure"):
    assertEquals(
      catalogue.parts(CatalogueQuery(Some(Year(-3000)), Year(-1))).map(_.plain),
      Vector("years:-3000..-2001", "years:-2000..-1001", "years:-1000..-1")
    )
    assertEquals(catalogue.parts(CatalogueQuery(Some(Year(1)), Year(0))), Vector.empty)
    assertEquals(catalogue.floorYear, Some(Year(-9700)))
    assert(GvpCatalogue.parse(Json.parse("""{"features":[],"numberMatched":1}""").toOption.get, links).isLeft)
    assert(GvpCatalogue.parse(Json.obj(Vector.empty), links).isLeft)

  test("legacy dating is recovered across BCE and CE, retaining the method as data"):
    val legacy = CatalogueEvent(
      CatalogueEvent.Id("old"),
      CatalogueEvent.Url("https://volcano.si.edu"),
      CatalogueEvent.Label("Hekla"),
      CatalogueEvent.Kind("eruption"),
      notBefore = Some(Year(-2251)),
      notAfter = Some(Year(2750)),
      description = Some(CatalogueEvent.Description("Confirmed Eruption at Hekla; dated by Tephrochronology"))
    )
    val reread = catalogue.reread(legacy).get
    assertEquals(reread.central, Some(Year(250)))
    assertEquals(reread.plusMinus.map(_.plain), Some(2500L))
    assertEquals(reread.datingMethod.map(_.plain), Some("Tephrochronology"))
    assertEquals(reread.description.map(_.plain), Some("Confirmed Eruption at Hekla"))
