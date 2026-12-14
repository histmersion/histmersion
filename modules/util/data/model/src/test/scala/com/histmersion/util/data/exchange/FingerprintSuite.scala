package com.histmersion
package util.data.exchange

import munit.FunSuite

final class FingerprintSuite extends FunSuite:
  test("fingerprints ignore diacritics, word order, punctuation and repeated words"):
    assertEquals(
      Fingerprint.of(Fingerprint.Text("Güterbock, Łódź — Güterbock")),
      Fingerprint.of(Fingerprint.Text("lodz guterbock"))
    )
    assertEquals(Fingerprint.of(Fingerprint.Text(" / -- ")), None)

  test("richer labels retain accents and additional words with stable left ties"):
    assertEquals(
      Fingerprint.Text.richer(left = Fingerprint.Text("Lodz"), right = Fingerprint.Text("Łódź")),
      Fingerprint.Text("Łódź")
    )
    assertEquals(
      Fingerprint.Text.richer(left = Fingerprint.Text("One"), right = Fingerprint.Text("Two")),
      Fingerprint.Text("One")
    )

  test("name and tag unions keep the first spelling in encounter order"):
    assertEquals(
      Fingerprint.Text
        .names(
          left = Vector(Fingerprint.Text("Łódź")),
          right = Vector(Fingerprint.Text("lodz"), Fingerprint.Text("Rome"))
        ),
      Vector(Fingerprint.Text("Łódź"), Fingerprint.Text("Rome"))
    )
    assertEquals(
      Fingerprint.Text
        .tags(left = Vector(Fingerprint.Text("Late Bronze")), right = Vector(Fingerprint.Text("late_bronze"))),
      Vector(Fingerprint.Text("Late Bronze"))
    )

  test("author richness prefers full forenames, accents and stable left ties"):
    assertEquals(
      Fingerprint.Text
        .authors(left = Vector(Fingerprint.Text("Lopez, C.")), right = Vector(Fingerprint.Text("López, Carolina"))),
      Vector(Fingerprint.Text("López, Carolina"))
    )
    assertEquals(
      Fingerprint.Text
        .authors(left = Vector(Fingerprint.Text("Alpha, A.")), right = Vector(Fingerprint.Text("Bravo, B."))),
      Vector(Fingerprint.Text("Alpha, A."))
    )

  test("author dates and suffixes do not outweigh fuller forenames"):
    assertEquals(
      Fingerprint.Text.authors(
        left = Vector(Fingerprint.Text("Lopez, Carolina")),
        right = Vector(Fingerprint.Text("Lopez, C., 1965–2020, Jr."))
      ),
      Vector(Fingerprint.Text("Lopez, Carolina"))
    )
