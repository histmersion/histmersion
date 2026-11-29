package com.histmersion.linting

import scala.meta.*

class CensusSuite extends munit.FunSuite:

  private def parse(code: String): Source = dialects.Scala3(Input.VirtualFile("A.scala", code)).parse[Source].get

  private def at(tree: Tree, word: String, rule: String): Finding =
    val start = tree.pos.input.text.indexOf(word)
    Finding(rule, Position.Range(tree.pos.input, start, start + word.length), word)

  private val code =
    """package com.histmersion
      |package x
      |
      |object A:
      |  @tolerated(LintRule.G44, "pending G44 (newtypes)")
      |  def one = a.value + c.value
      |  def two = b.value
      |""".stripMargin

  test("a toleration covers the findings of its rule inside its definition, not those of another rule or elsewhere"):
    val tree = parse(code)
    val mark = Tolerance.marks(tree).head
    val findings = List(at(tree, "a.value", "G44"), at(tree, "c.value", "G44"), at(tree, "b.value", "G44"), at(tree, "a.value", "Copy"))
    assertEquals(Census.covers(findings, mark, Tolerance.definitions(tree)).map(_.message), List("a.value", "c.value"))
