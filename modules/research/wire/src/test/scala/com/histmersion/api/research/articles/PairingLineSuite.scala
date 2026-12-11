package com.histmersion
package api.research.articles

import api.library.Citekey
import api.library.citations.Edge
import kernel.boundary.text.Show.shown

import munit.FunSuite

final class PairingLineSuite extends FunSuite:
  private def judged: Pairing.Hit = Pairing.Hit(
    where = Pairing.Where("The harbour traded tin which Zrauthor (1975) disputes."),
    cited = Citekey("zrbeta2001_harbour"),
    missing = Citekey("zrgamma1975_kings"),
    edges = Vector(Coverage.Edge(Citekey("zrgamma1975_kings"), Edge.Kind.Refutes, Citekey("zrbeta2001_harbour"))),
    named = Pairing.Name("Zrauthor"),
    fix = Pairing.Hit.Fix.Judged
  )

  test("a judged hit reads as master's lint item: the paragraph, the name, the edges, and why code will not cite it"):
    assertEquals(
      judged.line.shown,
      "paragraph \"The harbour traded tin which Zrauthor (1975) disputes.\" names Zrauthor and cites " +
        "[[zrbeta2001_harbour]] ([[zrgamma1975_kings]] refutes [[zrbeta2001_harbour]]) but not [[zrgamma1975_kings]] " +
        "— cite [[zrgamma1975_kings]] there if the name means that work (code does not: the name is shared, or the " +
        "article cites it nowhere else)"
    )

  test("a mechanical hit says it is fixable; several edges are listed in order, superseded_by in its wire spelling"):
    val mechanical = Pairing.Hit(
      where = Pairing.Where("Bachvarova (2016) directly challenges Latacz’s reconstruction of the"),
      cited = Citekey("bachvarova2016_hittite"),
      missing = Citekey("latacz2004_troy"),
      edges = Vector(
        Coverage.Edge(Citekey("bachvarova2016_hittite"), Edge.Kind.Challenges, Citekey("latacz2004_troy")),
        Coverage.Edge(Citekey("latacz2004_troy"), Edge.Kind.SupersededBy, Citekey("bachvarova2016_hittite"))
      ),
      named = Pairing.Name("Latacz"),
      fix = Pairing.Hit.Fix.Mechanical
    )
    assertEquals(
      mechanical.line.shown,
      "paragraph \"Bachvarova (2016) directly challenges Latacz’s reconstruction of the\" names Latacz and cites " +
        "[[bachvarova2016_hittite]] ([[bachvarova2016_hittite]] challenges [[latacz2004_troy]]; [[latacz2004_troy]] " +
        "superseded_by [[bachvarova2016_hittite]]) but not [[latacz2004_troy]] — cite [[latacz2004_troy]] there (fixable)"
    )
