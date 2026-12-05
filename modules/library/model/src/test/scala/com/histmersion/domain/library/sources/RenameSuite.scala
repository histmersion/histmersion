package com.histmersion.domain.library.sources

import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.findings.Finding
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.optics.syntax.*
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

  test("a text's links to the old citekey or a short form move, labels and anchors kept; embeds and others do not"):
    val rename = Rename.of(from = tell, to = walls).toOption.getOrElse(fail("the rename was refused"))
    val text = Rename.Text(
      "[[zqalpha1990_tell]], [[ ZqAlpha1990 #Walls|the walls]], ![[zqalpha1990_tell]], [[zqalpha1990_tellx]] " +
        "and a bare zqalpha1990_tell"
    )
    val moved = text.retargeted(rename.target(Set(Citekey("zqalpha1990"))))
    assertEquals(moved.links, Rename.Count(2))
    assertEquals(
      moved.text,
      Rename.Text(
        "[[zqalpha1991_walls]], [[ zqalpha1991_walls #Walls|the walls]], ![[zqalpha1990_tell]], " +
          "[[zqalpha1990_tellx]] and a bare zqalpha1990_tell"
      )
    )
    assertEquals(text.retargeted(rename.target(Set.empty)).links, Rename.Count(1))

  test("a source's text is rewritten only where a link moved, with the count of links it moved"):
    val rename = Rename.of(from = tell, to = walls).toOption.getOrElse(fail("the rename was refused"))
    val mentioning = Source.Mentioning(
      citekey = Citekey("zqbeta2001_cove"),
      summary = Some(Source.Summary("On [[zqalpha1990_tell]].")),
      notes = Some(Source.Notes("Nothing linked."))
    )
    assertEquals(
      Rename.Retext.of(rename, Set.empty)(mentioning),
      Some(
        Rename.Retext(
          citekey = Citekey("zqbeta2001_cove"),
          summary = Some(Source.Summary("On [[zqalpha1991_walls]].")),
          notes = Some(Source.Notes("Nothing linked."))
        ) -> Rename.Count(1)
      )
    )
    assertEquals(Rename.Retext.of(rename, Set.empty)(mentioning.modify(_.summary).setTo(None)), None)
    assertEquals(Rename.Needle.of(tell), Rename.Needle("zqalpha1990"))
