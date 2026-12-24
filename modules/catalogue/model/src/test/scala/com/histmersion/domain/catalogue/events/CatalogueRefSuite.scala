package com.histmersion
package domain.catalogue.events

import munit.FunSuite

final class CatalogueRefSuite extends FunSuite:
  test("a reference to a catalogue no installed plugin serves names it and says its licence is unknown, never blank"):
    val citation = Event.CatalogueRef.Citation.unregistered(Event.Catalogue("zq-gone"))
    assertEquals(Event.CatalogueRef.Citation.rawOf(citation), "zq-gone (catalogue plugin not installed)")
    assert(Event.CatalogueRef.Licence.rawOf(Event.CatalogueRef.Licence.unregistered).startsWith("licence unknown"))

  test("the catalogue listing keeps the registered ones first and adds every stored catalogue no plugin serves"):
    val gvp = Event.CatalogueInfo(
      id = Event.CatalogueInfo.Id("gvp"),
      title = Event.CatalogueInfo.Title("GVP"),
      licence = Event.CatalogueInfo.Licence("terms"),
      citation = Event.CatalogueInfo.Citation("cite"),
      home = Event.CatalogueInfo.Home("home")
    )
    val listed = Event.CatalogueListing.of(
      Vector(gvp),
      Vector(
        Event.Catalogue("doab") -> Event.CatalogueListing.Records.counted(0L),
        Event.Catalogue("gvp") -> Event.CatalogueListing.Records.counted(4L),
        Event.Catalogue("zq-gone") -> Event.CatalogueListing.Records.counted(2L)
      )
    )
    assertEquals(
      listed,
      Vector(
        Event.CatalogueListing(gvp.id, Some(gvp), Event.CatalogueListing.Records.counted(4L)),
        Event.CatalogueListing(Event.CatalogueInfo.Id("doab"), None, Event.CatalogueListing.Records.counted(0L)),
        Event.CatalogueListing(Event.CatalogueInfo.Id("zq-gone"), None, Event.CatalogueListing.Records.counted(2L))
      )
    )
    assertEquals(
      Event.CatalogueListing.of(Vector(gvp), Vector.empty),
      Vector(Event.CatalogueListing(gvp.id, Some(gvp), Event.CatalogueListing.Records.none))
    )
