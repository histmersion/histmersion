package com.histmersion
package values

import java.util.Locale

import com.histmersion.WireEnumValues
import com.histmersion.domain.library.Confidence
import com.histmersion.util.data.exchange.Issue

class WireSpellingLocaleSuite extends munit.FunSuite:

  private def underTurkish[A](body: => A): A =
    val saved = Locale.getDefault
    try
      Locale.setDefault(Locale.forLanguageTag("tr-TR"))
      body
    finally Locale.setDefault(saved)

  private def spellings[E](using w: WireEnumValues[E]): List[WireEnumValues.Wire] = w.all.toList.map(w.wire)

  private def readsBack[E](using w: WireEnumValues[E]): Boolean = w.all.forall(e => w.fromWire(w.wire(e)).contains(e))

  test("an enum's name spelling does not follow a Turkish default locale (capital I stays i)"):
    val spelled = underTurkish(WireEnumValues.Wire.ofName(Issue.Severity.Info))
    assertEquals(spelled, WireEnumValues.Wire("info"))

  test("Confidence is spelled the same under a Turkish default locale"):
    val spelled = underTurkish(spellings[Confidence])
    val expected = List(
      WireEnumValues.Wire("high"),
      WireEnumValues.Wire("medium"),
      WireEnumValues.Wire("low"),
      WireEnumValues.Wire("contested")
    )
    assertEquals(spelled, expected)
    assert(underTurkish(readsBack[Confidence]))
