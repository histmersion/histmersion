package com.histmersion
package domain.research.workflows

import domain.automation.agents.RunSteps
import domain.automation.subjects.{Goal, OpenWork, Subject}
import domain.library.Citekey
import domain.research.articles.{Article, Slug}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class ArticlePlanningSuite extends FunSuite:
  private object Typed extends Newtype[String, Pure]:
    def text(value: String): ArticlePlanning.Text = ArticlePlanning.Text.lift.carried(carry(value))

  private def planned(asked: (String, String)): ArticlePlanning.ArticleAnswer =
    val (slug, topic) = asked
    ArticlePlanning.ArticleAnswer(
      slug = Typed.text(slug),
      title = Typed.text(s"About $slug"),
      kind = None,
      query = None,
      topics = Vector(Typed.text(topic)),
      tags = Vector.empty,
      why = Typed.text("it is new")
    )

  private def answer(articles: ArticlePlanning.ArticleAnswer*): ArticlePlanning.Answer =
    ArticlePlanning.Answer(ArticlePlanning.Text("the area"), articles.toVector)

  private val limits = ArticlePlanning.Limits.bounded(
    minSources = ArticlePlanning.Count(3),
    maxOverlap = ArticlePlanning.Share(0.5),
    maxArticles = ArticlePlanning.Count(6)
  )
  private val capped = ArticlePlanning.Limits.bounded(
    minSources = ArticlePlanning.Count(3),
    maxOverlap = ArticlePlanning.Share(0.5),
    maxArticles = ArticlePlanning.Count(2)
  )
  private val tin = Set(Citekey("zqa"), Citekey("zqb"), Citekey("zqc"))
  private val walls = Set(Citekey("zqd"), Citekey("zqe"), Citekey("zqf"))
  private val corpus = ArticlePlanning.Corpus(
    free = slug => slug != Slug("zq-tin"),
    reach = filter =>
      if filter.topics.contains(Article.Filter.Topic("tin")) then ArticlePlanning.Reach(ArticlePlanning.Count(3), tin)
      else if filter.topics.contains(Article.Filter.Topic("walls")) then
        ArticlePlanning.Reach(ArticlePlanning.Count(3), walls)
      else ArticlePlanning.Reach(ArticlePlanning.Count(1), Set(Citekey("zqg"))),
    existing = Vector(Slug("zq-tin") -> tin)
  )

  private def plan(round: RunSteps.Round, articles: ArticlePlanning.ArticleAnswer*) =
    ArticlePlanning.planned(answer(articles*), Goal.Slug("zq-area"), limits, round, corpus)

  test("a new article is kept; a taken slug, a thin filter and an overlapping one are dropped with why"):
    val kept = plan(
      RunSteps.Round.More,
      planned("zq-walls" -> "walls"),
      planned("zq-tin" -> "walls"),
      planned("zq-thin" -> "thin"),
      planned("zq-tin2" -> "tin")
    ).fold(why => fail(why.toString), identity)
    assertEquals(kept.articles.map(_.slug), Vector(Subject("zq-walls")))
    assertEquals(kept.articles.map(_.overlapWith), Vector(None))
    assertEquals(kept.dropped.size, 3)
    assertEquals(kept.dropped.map(_.kind), Vector.fill(3)(OpenWork.Text("Proposal")))
    assert(kept.dropped.exists(_.text.toString.contains("[[zq-tin]]'s")), kept.dropped.toString)

  test("an article overlapping one proposed before it in the same plan is dropped too (law: order decides)"):
    val kept = plan(RunSteps.Round.More, planned("zq-walls" -> "walls"), planned("zq-walls2" -> "walls"))
      .fold(why => fail(why.toString), identity)
    assertEquals(kept.articles.map(_.slug), Vector(Subject("zq-walls")))
    assert(kept.dropped.exists(_.text.toString.contains("[[zq-walls]]'s")), kept.dropped.toString)

  test("a plan nothing survives goes back on every round but the last; malformed articles are named"):
    assert(plan(RunSteps.Round.More, planned("zq-tin2" -> "tin")).isLeft)
    assertEquals(plan(RunSteps.Round.Last, planned("zq-tin2" -> "tin")).map(_.articles), Right(Vector.empty))
    plan(RunSteps.Round.More, planned("Not A Slug" -> "walls"), planned("zq-none" -> " ")) match
      case Left(feedback) =>
        assert(feedback.toString.contains("article 'Not A Slug'"), feedback.toString)
        assert(feedback.toString.contains("give a query, topics or tags"), feedback.toString)
      case Right(other) => fail(s"sent back, not ${other.toString}")

  test("more articles than the cap go back; on the last round the first ones are kept and the rest noted"):
    val three = Vector(planned("zq-walls" -> "walls"), planned("zq-a" -> "thin"), planned("zq-b" -> "thin"))
    def cut(round: RunSteps.Round) =
      ArticlePlanning.planned(answer(three*), Goal.Slug("zq-area"), capped, round, corpus)
    assert(cut(RunSteps.Round.More).isLeft)
    val kept = cut(RunSteps.Round.Last).fold(why => fail(why.toString), identity)
    assertEquals(kept.articles.map(_.slug), Vector(Subject("zq-walls")))
    assert(kept.dropped.exists(_.kind == OpenWork.Text("NotProposed")), kept.dropped.toString)

  test("overlap is the share of my sources an article has; limits are bounded"):
    assertEquals(ArticlePlanning.overlap(mine = Set.empty, theirs = tin), ArticlePlanning.Share(0.0))
    assertEquals(ArticlePlanning.overlap(mine = tin, theirs = tin + Citekey("zqx")), ArticlePlanning.Share(1.0))
    val bounded = ArticlePlanning.Limits.bounded(
      minSources = ArticlePlanning.Count(0),
      maxOverlap = ArticlePlanning.Share(3.0),
      maxArticles = ArticlePlanning.Count(-1)
    )
    assertEquals(
      (bounded.minSources, bounded.maxOverlap, bounded.maxArticles),
      (ArticlePlanning.Count(1), ArticlePlanning.Share(1.0), ArticlePlanning.Count(1))
    )
