package com.histmersion.domain.library.sources

import munit.FunSuite

final class CutSuite extends FunSuite:
  private def cut(text: String, size: Int): Vector[(Option[String], String)] =
    Body
      .cut(Body.Text.of(text), Body.Length.of(size))
      .chunks
      .map(chunk => (chunk.heading.map(_.toString), chunk.text.plain))

  private def ords(text: String, size: Int): Vector[Int] =
    Body.cut(Body.Text.of(text), Body.Length.of(size)).chunks.map(_.ord.toString.toInt)

  test("empty or blank text has no chunks"):
    assertEquals(cut("", 100), Vector.empty)
    assertEquals(cut("   \n\n \t \n", 100), Vector.empty)

  test("text with no headings becomes chunks without a heading"):
    assertEquals(cut("alpha beta\n\ngamma delta", 100), Vector(None -> "alpha beta\n\ngamma delta"))

  test("ord is 0-based, gapless and in document order"):
    val markdown = (1 to 20).map(i => s"## H$i\n\npara $i").mkString("\n\n")
    val chunks = cut(markdown, 100)
    assertEquals(ords(markdown, 100), chunks.indices.toVector)
    assertEquals(chunks.head._2, "para 1")
    assertEquals(chunks.last._2, "para 20")

  test("a sub-section carries its parents' headings as a breadcrumb"):
    val markdown =
      "# Bronze Age\n\nintro text\n\n## Collapse\n\ncollapse text\n\n### Sea Peoples\n\nraiders\n\n## Aftermath\n\nlater text\n"
    assertEquals(
      cut(markdown, 1000),
      Vector(
        Some("Bronze Age") -> "intro text",
        Some("Bronze Age > Collapse") -> "collapse text",
        Some("Bronze Age > Collapse > Sea Peoples") -> "raiders",
        Some("Bronze Age > Aftermath") -> "later text"
      )
    )

  test("text before the first heading has none; heading lines are not in the text; an empty section is no chunk"):
    assertEquals(cut("preamble\n\n# Title\n\nbody", 1000), Vector(None -> "preamble", Some("Title") -> "body"))
    assertEquals(cut("# A\n\n## B\n\nonly here", 1000), Vector(Some("A > B") -> "only here"))

  test("a long section splits on paragraphs, never past the size"):
    val paragraph = "x" * 90
    val chunks = cut("# H\n\n" + Vector.fill(6)(paragraph).mkString("\n\n"), 200)
    assert(chunks.forall(_._2.length <= 200), chunks.map(_._2.length))
    assert(chunks.forall(_._1.contains("H")))
    assertEquals(chunks.flatMap(_._2.split("\n\n").toVector).size, 6)

  test("one huge paragraph splits at whitespace, never inside a word; a longer token is cut hard"):
    val words = (1 to 500).map(i => s"word$i").mkString(" ")
    val chunks = cut(words, 200)
    assert(chunks.size > 1)
    assert(chunks.forall(_._2.length <= 200))
    assertEquals(chunks.flatMap(_._2.split(" ").toVector), words.split(" ").toVector)
    assertEquals(cut("y" * 1000, 100).size, 10)

  test("NUL is dropped, CRLF read as LF, a size below one read as one"):
    assertEquals(cut("a\u0000b\n\n# H\u0000ead\n\nc\u0000d", 100), Vector(None -> "ab", Some("Head") -> "cd"))
    assertEquals(cut("# H\r\n\r\none\r\n\r\ntwo", 1000), cut("# H\n\none\n\ntwo", 1000))
    assertEquals(cut("ab", 0), Vector(None -> "a", None -> "b"))

  test("a 5 MB body cuts into bounded pieces"):
    val chunks = cut(("lorem ipsum dolor sit amet " * 200000).trim, 4000)
    assert(chunks.size > 1000, chunks.size)
    assert(chunks.forall(_._2.length <= 4000))
