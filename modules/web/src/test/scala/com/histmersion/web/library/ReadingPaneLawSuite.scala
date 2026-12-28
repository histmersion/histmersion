package com.histmersion
package web.library

import api.library.Citekey
import api.library.citations.{Edge, Neighbor}
import api.research.articles.Slug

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

  test("the article opening is the first prose paragraph, as plain text, cut at a word"):
    val body =
      "# Title\n\n| a | b |\n\n- a list\n\nThe [[smith2001|Smith]] study [[jones2002]] found *much* more, later."
    assertEquals(ArticleOpening.of(body, 600).map(_.text), Some("The Smith study found much more, later."))
    assertEquals(ArticleOpening.of(body, 20).map(_.text), Some("The Smith study…"))
    assertEquals(ArticleOpening.of("# Only a heading", 600), None)

  test("generated article openings never exceed their limit by more than the ellipsis"):
    val result = Test.check(
      Test.Parameters.default.withMinSuccessfulTests(300),
      Prop.forAll(Gen.listOf(Gen.oneOf(Gen.alphaStr, Gen.const(" "), Gen.const("\n\n"))), Gen.choose(1, 800)) {
        (parts, size) =>
          ArticleOpening.of(parts.mkString, size).forall(opening => opening.text.length <= size + 1)
      }
    )
    assert(result.passed, result.status.toString)

  test("an article opening is idempotent once it fits"):
    val result = Test.check(
      Test.Parameters.default.withMinSuccessfulTests(200),
      Prop.forAll(Gen.alphaStr.map(_.take(200)).filter(_.nonEmpty)) { text =>
        val once = ArticleOpening.of(text, 600).map(_.text)
        once.flatMap(ArticleOpening.of(_, 600)).map(_.text) == once
      }
    )
    assert(result.passed, result.status.toString)

  test("citation counts count outgoing edges and distinct answering sources"):
    val counts = CitationCounts.of(
      Vector(
        neighbor(Edge.Direction.Out, Edge.Kind.References),
        neighbor(Edge.Direction.In, Edge.Kind.Challenges),
        neighbor(Edge.Direction.In, Edge.Kind.Refutes)
      )
    )
    assertEquals(counts, CitationCounts(cites = 1, answers = 1))
    assertEquals(CitationCounts.articles(1), "Cited in 1 article")
    assertEquals(CitationCounts.articles(3), "Cited in 3 articles")
