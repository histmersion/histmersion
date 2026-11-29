package com.histmersion
package util.text

class ToponymSuite extends munit.FunSuite:

  test("a name's key is folded, lower case, its separators one space, its apostrophes and asides dropped"):
    assertEquals(Toponym.key("Kraków"), "krakow")
    assertEquals(Toponym.key("Kievan Rus'"), "kievan rus")
    assertEquals(Toponym.key("Levant (region)"), "levant")
    assertEquals(Toponym.key("Tell el-Muqayyar"), "tell el muqayyar")
    assertEquals(Toponym.key("  Ḫattuša  "), "hattusa")
    assertEquals(Toponym.key("x (a) y (b) z"), "x y z")
    assertEquals(Toponym.key("a\t\nb"), "a b")

  test("a leading article is dropped, a word that only starts like one is not"):
    assertEquals(Toponym.key("the Southern Levant"), "southern levant")
    assertEquals(Toponym.key("The"), "the")
    assertEquals(Toponym.key("Theodosia"), "theodosia")

  test("a name of separators and asides alone has the empty key"):
    assertEquals(Toponym.key("(only an aside)"), "")
    assertEquals(Toponym.key(" - "), "")
