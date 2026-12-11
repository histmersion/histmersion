package com.histmersion
package kernel

import kernel.Samples.{Citekey, Title}

import munit.FunSuite

final class WordsSuite extends FunSuite:
  private val titles: Vector[Title] =
    Vector(Title("Hattusa and the Hittites"), Title("Troy VIIa"), Title("The Sea Peoples"))

  private def matching(query: Title): Vector[Title] = Words.of(query).found(titles)(title => Vector(Words.text(title)))

  test("no words find everything"):
    assertEquals(Words.everything.found(titles)(title => Vector(Words.text(title))), titles)
    assertEquals(matching(Title("   ")), titles)

  test("every word must be in one of the texts, in any case, as a part of a word"):
    assertEquals(matching(Title("hittite HATTUSA")), Vector(Title("Hattusa and the Hittites")))
    assertEquals(matching(Title("the")), Vector(Title("Hattusa and the Hittites"), Title("The Sea Peoples")))
    assertEquals(matching(Title("troy sea")), Vector.empty)

  test("a text begins with a prefix ignoring case, its surrounding spaces, and an underscore read as a space"):
    assert(Words.begins(Citekey("the_sea_peoples"), Title("  THE SEA")))
    assert(Words.begins(Title("bronze_age"), Title("BRONZE A")))
    assert(Words.begins(Title("bronze age"), Title("bronze_")))
    assert(Words.begins(Title("Troy"), Title("")))
    assert(!Words.begins(Title("The Sea Peoples"), Title("sea")))

  test("the words may be spread over several texts of different types"):
    val kept = Vector((Title("Hattusa"), Citekey("bittel_1970")))
    val found =
      Words.of(Title("hattusa bittel")).found(kept)((title, key) => Vector(Words.text(title), Words.text(key)))
    assertEquals(found, kept)
