package com.histmersion
package domain.research.workflows

import domain.automation.agents.RunSteps
import domain.library.Citekey
import domain.research.articles.{Article, Slug}

import munit.FunSuite

final class FilterInferenceSuite extends FunSuite:
  private val slug = Slug("zq-walls")
  private val limits =
    FilterInference.Limits.bounded(FilterInference.Count(3), FilterInference.Count(10), FilterInference.Share(0.6))
  private val cited: Vector[Citekey] = Vector(Citekey("zqa"), Citekey("zqb"), Citekey("zqc"))
  private def answer(
      query: Option[Article.Filter.Query] = Some(Article.Filter.Query("walls")),
      topics: Vector[Article.Filter.Topic] = Vector.empty,
      rationale: FilterInference.Rationale = FilterInference.Rationale("the walls")
  ): FilterInference.Answer =
    FilterInference.Answer(rationale, query, topics, Vector.empty, Vector(Article.Filter.Query("towers")))
  private def reach(total: FilterInference.Count, citedIn: Set[Citekey]): FilterInference.Reach =
    FilterInference.Reach(total, citedIn, Vector(Citekey("zqsample")))

  test("an answer that selects nothing, or gives no rationale, is sent back on every round but the last"):
    val nothing = answer(query = None)
    assert(FilterInference.filtered(nothing).isLeft)
    assert(FilterInference.filtered(answer(query = Some(Article.Filter.Query("  ")))).isLeft)
    assert(FilterInference.filtered(answer(rationale = FilterInference.Rationale("   "))).isLeft)
    val more = FilterInference.answered(slug, nothing, cited, limits, RunSteps.Round.More)(_ => fail("not measured"))
    assert(more.isLeft)
    FilterInference.answered(slug, nothing, cited, limits, RunSteps.Round.Last)(_ => fail("not measured")) match
      case Right(FilterInference.Inferred(None, reasons)) => assertEquals(reasons.size, 1)
      case other => fail("nothing is proposed on the last round: " + other.toString)

  test("a filter is held to the least and most it may return and to the share of cited sources it returns"):
    val filter = FilterInference
      .filtered(answer(topics = Vector(Article.Filter.Topic("Walls, towers"))))
      .fold(_ => fail("filter"), identity)
    assertEquals(filter.topics, Vector(Article.Filter.Topic("Walls"), Article.Filter.Topic("towers")))
    def judged(total: FilterInference.Count, held: Set[Citekey]) =
      FilterInference.judged(
        slug,
        filter,
        FilterInference.Rationale(" why "),
        reach(total, held),
        cited,
        limits,
        RunSteps.Round.More
      )
    assert(judged(FilterInference.Count(2), cited.toSet).isLeft)
    assert(judged(FilterInference.Count(11), cited.toSet).isLeft)
    assert(judged(FilterInference.Count(5), Set(Citekey("zqa"))).isLeft)
    judged(FilterInference.Count(3), Set(Citekey("zqa"), Citekey("zqb"))) match
      case Right(FilterInference.Inferred(Some(proposal), Vector())) =>
        assertEquals(proposal.total, FilterInference.Count(3))
        assertEquals(proposal.cited, FilterInference.Count(3))
        assertEquals(proposal.citedIn, FilterInference.Count(2))
        assertEquals(proposal.missed, Vector(Citekey("zqc")))
        assertEquals(proposal.sample, Vector(Citekey("zqsample")))
        assertEquals(proposal.rationale, FilterInference.Rationale("why"))
      case other => fail("a filter within every limit is proposed: " + other.toString)

  test("an article that cites nothing never misses a cited source, and the reasons all reach the model"):
    val filter = FilterInference.filtered(answer()).fold(_ => fail("filter"), identity)
    assert(
      FilterInference
        .judged(
          slug,
          filter,
          FilterInference.Rationale("why"),
          reach(FilterInference.Count(4), Set.empty),
          Vector.empty,
          limits,
          RunSteps.Round.More
        )
        .isRight
    )
    FilterInference.judged(
      slug,
      filter,
      FilterInference.Rationale("why"),
      reach(FilterInference.Count(40), Set.empty),
      cited,
      limits,
      RunSteps.Round.More
    ) match
      case Left(feedback) =>
        val text = feedback.toString
        assert(text.contains("more than 10"), text)
        assert(text.contains("fewer than 60%"), text)
        assert(text.contains("zqa, zqb, zqc"), text)
      case Right(other) => fail("two failed checks are sent back: " + other.toString)

  test("the limits are bounded: at least one hit, the most never below the least, the share within 0..1"):
    val bounded =
      FilterInference.Limits.bounded(FilterInference.Count(-2), FilterInference.Count(0), FilterInference.Share(-0.5))
    assertEquals(bounded.minHits, FilterInference.Count(1))
    assertEquals(bounded.maxHits, FilterInference.Count(1))
    assertEquals(bounded.minCitedShare, FilterInference.Share(0.0))

  test("a corpus that cannot be searched is a reason, never a proposal"):
    FilterInference.answered(slug, answer(), cited, limits, RunSteps.Round.Last)(_ =>
      Left(Vector(FilterInference.unmeasured))
    ) match
      case Right(FilterInference.Inferred(None, Vector(reason))) => assertEquals(reason, FilterInference.unmeasured)
      case other                                                 => fail("unmeasured: " + other.toString)
