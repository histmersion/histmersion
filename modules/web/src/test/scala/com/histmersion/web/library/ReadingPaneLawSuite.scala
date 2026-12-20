package com.histmersion
package web.library

import api.library.Citekey
import api.library.citations.{Edge, Neighbor}
import api.research.articles.{Article, Slug}
import kernel.boundary.dom.DomValue

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class ReadingPaneLawSuite extends FunSuite:
  private def neighbor(direction: Edge.Direction, kind: Edge.Kind): Neighbor = Neighbor(
    direction = direction,
    kind = kind,
    citekey = Edge.Name("smith2001"),
    title = None,
    status = None,
    target = Neighbor.Target.Source,
    creator = None,
    createdAt = None
  )

  test("a supersession answers the older work in the direction the edge names"):
    assert(ReadingPane.answering(neighbor(Edge.Direction.Out, Edge.Kind.SupersededBy)))
    assert(!ReadingPane.answering(neighbor(Edge.Direction.In, Edge.Kind.SupersededBy)))
    assert(ReadingPane.answering(neighbor(Edge.Direction.In, Edge.Kind.Supersedes)))
    assert(!ReadingPane.answering(neighbor(Edge.Direction.Out, Edge.Kind.Supersedes)))

  test("a challenge answers a source but an ordinary reference does not"):
    assert(ReadingPane.answering(neighbor(Edge.Direction.In, Edge.Kind.Challenges)))
    assert(!ReadingPane.answering(neighbor(Edge.Direction.Out, Edge.Kind.Challenges)))
    assert(!ReadingPane.answering(neighbor(Edge.Direction.In, Edge.Kind.References)))

  test("source and article page links escape their whole identifier as one path component"):
    assertEquals(ReadingPane.path(Citekey("a b/é")), "/source/a%20b%2F%C3%A9")
    assertEquals(ReadingPane.articlePath(Slug("two words")), "/article/two%20words")

  test("the article opening drops its heading and obeys the stylesheet's character limit"):
    val opening = ReadingPane.Opening.of(Article.Body("# Title\n\nOne paragraph"), ReadingPane.Opening(3))
    assertEquals(LibraryPage.written(opening), "One")

  test("generated article openings never exceed their configured limit"):
    val result = Test.check(
      Test.Parameters.default.withMinSuccessfulTests(300),
      Prop.forAll(Gen.alphaStr, Gen.choose(1, 800)) { (text, size) =>
        val body = summon[DomValue[Article.Body]].read(text).toOption.get
        val limit = summon[DomValue[ReadingPane.Opening]].read(size.toString).toOption.get
        LibraryPage.written(ReadingPane.Opening.of(body, limit)).length <= size
      }
    )
    assert(result.passed, result.status.toString)
