package com.histmersion.domain.library.findings

import com.histmersion.domain.library.Citekey
import munit.FunSuite

final class NumberedSuite extends FunSuite:
  private def input(claim: Finding.Claim): Finding.Input =
    Finding.Input(
      claim = claim,
      region = None,
      point = None,
      period = None,
      periodName = None,
      tags = Vector.empty,
      confidence = None,
      significance = None
    )

  private def citekey: Citekey = Citekey("zqauthor2019_roads")

  test("inputs are numbered from #0 under the citekey, in order"):
    assertEquals(
      Finding.Numbered.of(citekey, Vector(input(Finding.Claim("a")), input(Finding.Claim("b")))).map(_.id),
      Vector(Finding.Id("zqauthor2019_roads#0"), Finding.Id("zqauthor2019_roads#1"))
    )

  test("a note's ids are kept; an unnamed finding takes a number above every stored and asked one"):
    val inputs = Vector(input(Finding.Claim("a")), input(Finding.Claim("b")), input(Finding.Claim("c")))
    val asked = Vector(Some(Finding.Id("zqauthor2019_roads#10")), None, Some(Finding.Id("zqold1990_name#3")))
    val written = Finding.Replaced
      .identified(citekey, inputs, asked, Vector.empty)
      .written
      .map(numbered => (numbered.id, numbered.input.claim))
    assertEquals(
      written,
      Vector(
        (Finding.Id("zqauthor2019_roads#10"), Finding.Claim("a")),
        (Finding.Id("zqauthor2019_roads#11"), Finding.Claim("b")),
        (Finding.Id("zqauthor2019_roads#3"), Finding.Claim("c"))
      )
    )

  test("a repeated id is kept once; the repeat is numbered as new"):
    val inputs = Vector(input(Finding.Claim("a")), input(Finding.Claim("b")))
    val asked = Vector(Some(Finding.Id("zqauthor2019_roads#1")), Some(Finding.Id("zqauthor2019_roads#1")))
    assertEquals(
      Finding.Replaced.identified(citekey, inputs, asked, Vector.empty).written.map(_.id),
      Vector(Finding.Id("zqauthor2019_roads#1"), Finding.Id("zqauthor2019_roads#2"))
    )

  test("a note without ids is numbered in order, as master's notes were"):
    val inputs = Vector(input(Finding.Claim("a")), input(Finding.Claim("b")))
    assertEquals(
      Finding.Replaced.identified(citekey, inputs, Vector.empty, Vector.empty),
      Finding.Replaced.all(citekey, inputs)
    )

  test("added inputs are numbered above every number taken under the source, never in a gap"):
    val taken = Set(
      Finding.Id("zqauthor2019_roads#0"),
      Finding.Id("zqauthor2019_roads#2"),
      Finding.Id("zqauthor2019_roads#10"),
      Finding.Id("zqother2020_walls#40")
    )
    assertEquals(
      Finding.Numbered.added(citekey, taken, Vector(input(Finding.Claim("a")), input(Finding.Claim("b")))).map(_.id),
      Vector(Finding.Id("zqauthor2019_roads#11"), Finding.Id("zqauthor2019_roads#12"))
    )
    assertEquals(Finding.Numbered.added(citekey, taken, Vector.empty), Vector.empty)
    assertEquals(
      Finding.Numbered.added(citekey, Set.empty, Vector(input(Finding.Claim("a")))).map(_.id),
      Vector(Finding.Id("zqauthor2019_roads#0"))
    )

  test("a replacement writes every input anew and keeps nothing"):
    val replaced = Finding.Replaced.all(citekey, Vector(input(Finding.Claim("a"))))
    assertEquals(replaced.kept, Vector.empty)
    assertEquals(replaced.unstored(Vector.empty).map(_.id), Vector(Finding.Id("zqauthor2019_roads#0")))
