package com.histmersion
package domain.catalogue.events

import munit.FunSuite

final class CatalogueRefSuite extends FunSuite:
  test("a reference to a catalogue no installed plugin serves names it and says its licence is unknown, never blank"):
    val citation = Event.CatalogueRef.Citation.unregistered(Event.Catalogue("zq-gone"))
    assertEquals(Event.CatalogueRef.Citation.rawOf(citation), "zq-gone (catalogue plugin not installed)")
    assert(Event.CatalogueRef.Licence.rawOf(Event.CatalogueRef.Licence.unregistered).startsWith("licence unknown"))

  private def info(id: Event.CatalogueInfo.Id): Event.CatalogueInfo =
    Event.CatalogueInfo(
      id = id,
      title = Event.CatalogueInfo.Title("Catalogue"),
      licence = Event.CatalogueInfo.Licence("terms"),
      citation = Event.CatalogueInfo.Citation("cite"),
      home = Event.CatalogueInfo.Home("home")
    )

  private def configured = Event.CatalogueListing.Configuration.Configured
  private def unconfigured = Event.CatalogueListing.Configuration.Unconfigured

  test("the catalogue listing keeps the configured ones first and adds every stored catalogue no plugin serves"):
    val gvp = info(Event.CatalogueInfo.Id("gvp"))
    val listed = Event.CatalogueListing.of(
      installed = Vector.empty,
      configured = Vector(gvp),
      stored = Vector(
        Event.Catalogue("doab") -> Event.CatalogueListing.Records.counted(0L),
        Event.Catalogue("gvp") -> Event.CatalogueListing.Records.counted(4L),
        Event.Catalogue("zq-gone") -> Event.CatalogueListing.Records.counted(2L)
      )
    )
    assertEquals(
      listed,
      Vector(
        Event.CatalogueListing(gvp.id, Some(gvp), Event.CatalogueListing.Records.counted(4L), configured),
        Event.CatalogueListing(
          Event.CatalogueInfo.Id("doab"),
          None,
          Event.CatalogueListing.Records.counted(0L),
          unconfigured
        ),
        Event.CatalogueListing(
          Event.CatalogueInfo.Id("zq-gone"),
          None,
          Event.CatalogueListing.Records.counted(2L),
          unconfigured
        )
      )
    )
    assertEquals(
      Event.CatalogueListing.of(installed = Vector.empty, configured = Vector(gvp), stored = Vector.empty),
      Vector(Event.CatalogueListing(gvp.id, Some(gvp), Event.CatalogueListing.Records.none, configured))
    )

  test("the listing is the union: installed first, then configured but not installed, then stored but gone"):
    val gvp = info(Event.CatalogueInfo.Id("gvp"))
    val noaa = info(Event.CatalogueInfo.Id("noaa"))
    val wikidata = info(Event.CatalogueInfo.Id("wikidata"))
    val listed = Event.CatalogueListing.of(
      installed = Vector(noaa, gvp),
      configured = Vector(gvp, wikidata),
      stored = Vector(
        Event.Catalogue("noaa") -> Event.CatalogueListing.Records.counted(3L),
        Event.Catalogue("zq-gone") -> Event.CatalogueListing.Records.counted(2L)
      )
    )
    assertEquals(
      listed,
      Vector(
        Event.CatalogueListing(noaa.id, Some(noaa), Event.CatalogueListing.Records.counted(3L), unconfigured),
        Event.CatalogueListing(gvp.id, Some(gvp), Event.CatalogueListing.Records.none, configured),
        Event.CatalogueListing(wikidata.id, Some(wikidata), Event.CatalogueListing.Records.none, configured),
        Event.CatalogueListing(
          Event.CatalogueInfo.Id("zq-gone"),
          None,
          Event.CatalogueListing.Records.counted(2L),
          unconfigured
        )
      )
    )
