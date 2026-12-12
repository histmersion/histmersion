package com.histmersion
package domain.catalogue.places.stored

import domain.catalogue.places.Place

import munit.FunSuite

final class SiteTypeDecoderSuite extends FunSuite:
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
