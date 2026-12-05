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

  test("an added input takes the smallest number no finding holds"):
    val taken = Set(Finding.Id("zqauthor2019_roads#0"), Finding.Id("zqauthor2019_roads#2"))
    assertEquals(
      Finding.Numbered.added(citekey, taken, Vector(input(Finding.Claim("a")), input(Finding.Claim("b")))).map(_.id),
      Vector(Finding.Id("zqauthor2019_roads#1"), Finding.Id("zqauthor2019_roads#3"))
    )
    assertEquals(Finding.Numbered.added(citekey, taken, Vector.empty), Vector.empty)

  test("a replacement writes every input anew and keeps nothing"):
    val replaced = Finding.Replaced.all(citekey, Vector(input(Finding.Claim("a"))))
    assertEquals(replaced.kept, Vector.empty)
    assertEquals(replaced.unstored(Vector.empty).map(_.id), Vector(Finding.Id("zqauthor2019_roads#0")))
