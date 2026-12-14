package com.histmersion
package domain.catalogue.places.stored

import domain.catalogue.places.Place

import io.scalaland.chimney.dsl.*
import munit.FunSuite

final class LinkRowSuite extends FunSuite:
  test("stored links retain every provenance field through the domain projection"):
    val columns: LinkRow.Tuple = (
      (
        Place.Id("zz_first"),
        Place.Link.Scheme("commons"),
        Place.Link.ExternalId("Zz category"),
        Place.Link.Relation("see_also")
      ),
      (Place.Link.ImportSource("media:wikidata"), Place.Link.ImportRef("Q1"), Some(Place.Link.ImportVersion("2026")))
    )
    val found = LinkRow.fromTuple(columns).transformInto[Place.Link]
    assertEquals(found.placeId, Place.Id("zz_first"))
    assertEquals(found.scheme, Place.Link.Scheme("commons"))
    assertEquals(found.externalId, Place.Link.ExternalId("Zz category"))
    assertEquals(found.relation, Place.Link.Relation("see_also"))
    assertEquals(found.importSource, Place.Link.ImportSource("media:wikidata"))
    assertEquals(found.importRef, Place.Link.ImportRef("Q1"))
    assertEquals(found.importVersion, Some(Place.Link.ImportVersion("2026")))
