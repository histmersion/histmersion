package com.histmersion.domain.library.sources

import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.findings.Finding
import com.histmersion.util.nonempty.NonEmptyVector
import munit.FunSuite

final class RenameSuite extends FunSuite:
  private def tell: Citekey = Citekey("zqalpha1990_tell")
  private def walls: Citekey = Citekey("zqalpha1991_walls")

  test("a rename to the citekey the source has is refused, as is one to a citekey a link would not reach"):
    assertEquals(Rename.of(from = walls, to = walls), Left(NonEmptyVector.one(Rename.Problem.Same(walls))))
    assertEquals(
      Rename.of(from = walls, to = Citekey("zqwalls")),
      Left(NonEmptyVector.one(Rename.Problem.NotLinkShaped(Citekey("zqwalls"))))
    )
    assertEquals(
      Rename.of(from = walls, to = Citekey("zq.walls_1991")),
      Left(NonEmptyVector.one(Rename.Problem.NotLinkShaped(Citekey("zq.walls_1991"))))
    )
    assertEquals(Rename.of(from = tell, to = walls).map(rename => (rename.from, rename.to)), Right((tell, walls)))

  test("a citekey is link-shaped with an underscore or a four-digit year, in lower-case letters, digits and '_'"):
    assert(Citekey("zqwalls_x").linkShaped)
    assert(Citekey("zqwalls1991").linkShaped)
    assert(!Citekey("zqwalls199").linkShaped)
    assert(!Citekey("zq-walls_1991").linkShaped)

  test("a citekey's short forms are its prefixes before each underscore that are citekeys"):
    assertEquals(
      Citekey("zqalpha1990_tell_x").shortForms,
      Vector(Citekey("zqalpha1990"), Citekey("zqalpha1990_tell"))
    )
    assertEquals(Citekey("a_b").shortForms, Vector.empty)
    assertEquals(Citekey("zqwalls").shortForms, Vector.empty)

  test("a rename moves the source's finding ids to the new citekey and leaves another source's alone"):
    val rename = Rename.of(from = tell, to = walls).toOption.getOrElse(fail("the rename was refused"))
    assertEquals(rename.finding(Finding.Id("zqalpha1990_tell#3")), Some(Finding.Id("zqalpha1991_walls#3")))
    assertEquals(rename.finding(Finding.Id("zqalpha1990_tellx#3")), None)
    assertEquals(rename.shortForms, Vector(Citekey("zqalpha1990")))
