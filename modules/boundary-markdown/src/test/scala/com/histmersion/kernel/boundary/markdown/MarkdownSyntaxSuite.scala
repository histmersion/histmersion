package com.histmersion.kernel.boundary.markdown

import com.histmersion.kernel.boundary.markdown.MarkdownHtmlSuite.Prose
import com.histmersion.kernel.boundary.markdown.MarkdownSyntax.{Form, Kind}
import munit.FunSuite

final class MarkdownSyntaxSuite extends FunSuite:
  private val syntax = MarkdownSyntax.tables

  test("the projection keeps heading text offsets, levels and setext form"):
    val nodes = syntax.nodes(Prose.of("# Title\n\n## Section#\n\nUnderlined\n---\n"))
    val headings = nodes.filter(_.kind == Kind.Heading)
    assertEquals(headings.map(_.text), Vector("Title", "Section#", "Underlined"))
    assertEquals(headings.map(_.textStart), Vector(2, 12, 22))
    assertEquals(headings.map(_.level), Vector(1, 2, 2))
    assertEquals(headings.map(_.form), Vector(Form.Plain, Form.Plain, Form.Setext))
    assert(headings.forall(_.ancestors == Set(Kind.Document)))

  test("fence markers and closure, inline code and indented code remain distinct"):
    val text = "```scala\nval n = 1\n```\n\nText `code`.\n\n    indented\n\n~~~~\nopen\n"
    val nodes = syntax.nodes(Prose.of(text))
    assertEquals(
      nodes.filter(_.kind == Kind.Fence).map(n => (n.marker, n.closing, n.text)),
      Vector(("```", "```", "scala"), ("~~~~", "", ""))
    )
    assertEquals(nodes.count(_.kind == Kind.Code), 1)
    assertEquals(nodes.count(_.kind == Kind.Indented), 1)
    assert(nodes.filter(_.kind == Kind.Code).forall(_.ancestors.contains(Kind.Paragraph)))

  test("link labels and targets, images, undefined references and HTML are neutral values"):
    val nodes = syntax.nodes(Prose.of("[label](https://example.org) ![alt](/image.png) [missing] <b>text</b>"))
    assertEquals(nodes.filter(_.kind == Kind.Link).map(n => (n.text, n.url)), Vector(("label", "https://example.org")))
    assertEquals(nodes.filter(_.kind == Kind.Image).map(n => (n.text, n.url)), Vector(("alt", "/image.png")))
    assertEquals(nodes.filter(_.kind == Kind.Reference).map(n => (n.text, n.form)), Vector(("missing", Form.Plain)))
    assertEquals(nodes.filter(_.kind == Kind.Html).map(_.text), Vector("<b>", "</b>"))

  test("parent and next refer to node indices, including lists sharing the same start offset"):
    val nodes = syntax.nodes(Prose.of("1. first\n   - nested\n2. second\n"))
    val lists = nodes.zipWithIndex.filter((node, _) => node.kind == Kind.Ordered || node.kind == Kind.Bullets)
    assertEquals(lists.size, 2)
    lists.foreach { (list, index) =>
      val children = nodes.filter(node => node.kind == Kind.Item && node.parent.contains(index))
      assertEquals(children.size, if list.kind == Kind.Ordered then 2 else 1)
    }
    nodes.foreach(node => node.next.foreach(index => assertEquals(nodes(index).parent, node.parent)))

  test("table recognition uses the renderer's flavor"):
    val rendered = Prose.of("| A | B |\n|---|---|\n| x | y |")
    val glued = Prose.of("Prose\n| A | B |\n|---|---|\n| x | y |")
    assertEquals(syntax.nodes(rendered).count(_.kind == Kind.Table), 1)
    assertEquals(syntax.nodes(glued).count(_.kind == Kind.Table), 0)
    assert(MarkdownHtml.tables.html(rendered).markup.contains("<table>"))
    assert(!MarkdownHtml.tables.html(glued).markup.contains("<table>"))
