package com.histmersion
package domain.catalogue.places.stored

import domain.catalogue.places.Place
import domain.catalogue.places.refinement.SiteType

import munit.FunSuite

final class SiteTypeDecoderSuite extends FunSuite:
  test("stored site types take precedence and legacy values retain imported classification"):
    def place(stored: String): Place = Place(
      id = Place.Id("site"),
      label = Place.Label("Site"),
      kind = Place.Kind("site"),
      properties = Some(Place.Properties.lifted("""{"fcode":"S.PAL"}""")),
      siteType = Some(Place.Entry.SiteType.lifted(stored))
    )
    val decoder = SiteTypeDecoder()
    assertEquals(decoder.of(place("sanctuary")), Some(SiteType.Kind.Sanctuary))
    assertEquals(decoder.of(place("legacy-type")), Some(SiteType.Kind.Palace))

  test("the modern flag is read structurally, regardless of whitespace or unrelated text"):
    val decoder = SiteTypeDecoder()
    Vector("""{"modern":true}""", """{ "modern" : true }""").foreach { json =>
      assertEquals(decoder.modern(Some(Place.Properties.lifted(json))), Place.Properties.Modern.Present)
    }
    Vector("""{"modern":false}""", """{"nested":{"modern":true}}""", """{"description":"modern:true"}""").foreach {
      json =>
        assertEquals(decoder.modern(Some(Place.Properties.lifted(json))), Place.Properties.Modern.Absent)
    }
    assertEquals(decoder.modern(None), Place.Properties.Modern.Absent)
