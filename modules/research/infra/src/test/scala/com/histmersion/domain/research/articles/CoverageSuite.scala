package com.histmersion
package domain.research.articles

import domain.kernel.paging.Paging
import domain.kernel.time.Year
import domain.library.search.{Filter, Search}
import domain.library.sources.Source
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class CoverageSuite extends FunSuite:
  import CoverageWorld.*

  private def read(selected: Vector[Source]): Coverage.Read = Coverage.Read(
    selection = Search.Selection(Paging.Total(4), selected),
    inFilter = Set(alpha.citekey, beta.citekey, gamma.citekey),
    cited = Vector(alpha.citekey, beta.citekey, gamma.citekey, eps.citekey),
    edges = Vector(superseded, references, refutes, challenges),
    searches = Vector(Coverage.Search(Article.Filter.Query("harbour"), Coverage.Count(2), Vector(alpha.citekey))),
    critiques = Vector.empty
  )

  test("the recorded filter selects as the library's filter: lists split at commas, bounds in order, words trimmed"):
    val recorded = filter
      .modify(_.query)
      .setTo(Some(Article.Filter.Query("  walls  ")))
      .modify(_.tags)
      .setTo(Vector(Article.Tag("zr-oracle, stone")))
      .modify(_.status)
      .setTo(Vector(Article.Filter.Status("Current, contested")))
      .modify(_.from)
      .setTo(Some(Year(-1100L)))
      .modify(_.to)
      .setTo(Some(Year(-1200L)))
    val selected = Coverage.selecting(Slug("zr_walls"), recorded)
    assertEquals(selected.map(_.words), Right(Some(Filter.Words("walls"))))
    assertEquals(selected.map(_.tags), Right(Vector(Filter.Tag("zr-oracle"), Filter.Tag("stone"))))
    assertEquals(selected.map(_.statuses), Right(Vector(Source.Status.Current, Source.Status.Contested)))
    assertEquals(selected.map(_.span), Right(Filter.Bounds(lower = Some(Year(-1200L)), upper = Some(Year(-1100L)))))
    assertEquals(Coverage.searching(Article.Filter.Query(" harbour ")).words, Some(Filter.Words("harbour")))

  test("a stored status no source can have is refused, not dropped (dropping would widen the filter)"):
    assertEquals(
      Coverage.selecting(Slug("zr_walls"), filter.modify(_.status).setTo(Vector(Article.Filter.Status("bogus")))),
      Left(NonEmptyVector.one(Coverage.Problem.UnknownStatus(Slug("zr_walls"), Article.Filter.Status("bogus"))))
    )

  test("coverage partitions the selection into cited and not used, names cited works outside it, counts statuses"):
    val covered = Coverage.computed(walls, filter, read(Vector(gamma, delta, alpha, beta, alpha)))
    assertEquals(covered.total, Coverage.Count(4))
    assertEquals(covered.checked, Coverage.Count(4))
    assertEquals(covered.cited, Vector(alpha, beta, gamma))
    assertEquals(covered.notUsed, Vector(Coverage.Entry(delta, Some(Article.Rationale("Region-wide; no walls.")))))
    assertEquals(covered.citedOutside, Vector(eps.citekey))
    assertEquals(
      covered.statuses,
      Vector(
        Coverage.Tally(Source.Status.Current, Coverage.Count(2)),
        Coverage.Tally(Source.Status.Contested, Coverage.Count(1)),
        Coverage.Tally(Source.Status.Superseded, Coverage.Count(1))
      )
    )
    assertEquals(covered.edges, Vector(challenges, refutes, superseded))
    assertEquals(covered.reasons.map(_.target), walls.reasons.keys.toVector.sorted)
    assertEquals(
      covered.drift,
      Vector(
        Coverage.Drift(Coverage.Drift.Kind.ReasonForCited, Vector(Article.Target("zrgamma1975_kings"))),
        Coverage.Drift(Coverage.Drift.Kind.ReasonOutside, Vector(Article.Target("zrzeta2000_gone")))
      )
    )

  test("a capped selection checks only what it read: no reason is called outside, the rest of the counts stay exact"):
    val covered = Coverage.computed(walls.modify(_.reasons).setTo(Map.empty), filter, read(Vector(alpha, beta)))
    assertEquals((covered.total, covered.checked), (Coverage.Count(4), Coverage.Count(2)))
    assertEquals(covered.cited, Vector(alpha, beta))
    assertEquals(covered.notUsed, Vector.empty)
    assertEquals(covered.citedOutside, Vector(eps.citekey))
    assertEquals(covered.drift, Vector.empty)
    val reasoned = Coverage.computed(walls, filter, read(Vector(alpha, beta)))
    assertEquals(reasoned.drift.map(_.kind), Vector(Coverage.Drift.Kind.ReasonForCited))

  test("a work with no reason is unplaced drift"):
    val covered = Coverage.computed(walls.modify(_.reasons).setTo(Map.empty), filter, read(Vector(alpha, delta)))
    assertEquals(
      covered.drift,
      Vector(Coverage.Drift(Coverage.Drift.Kind.Unplaced, Vector(Article.Target("zrdelta2010_survey"))))
    )
    assertEquals(covered.notUsed, Vector(Coverage.Entry(delta, None)))
