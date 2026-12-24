package com.histmersion
package domain.catalogue.events

import munit.FunSuite

final class CatalogueRefSuite extends FunSuite:
  test("a reference to a catalogue no installed plugin serves names it and says its licence is unknown, never blank"):
    val citation = Event.CatalogueRef.Citation.unregistered(Event.Catalogue("zq-gone"))
    assertEquals(Event.CatalogueRef.Citation.rawOf(citation), "zq-gone (catalogue plugin not installed)")
    assert(Event.CatalogueRef.Licence.rawOf(Event.CatalogueRef.Licence.unregistered).startsWith("licence unknown"))
