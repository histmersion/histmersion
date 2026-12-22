package com.histmersion
package domain.library.workflows

import domain.automation.agents.RunSteps
import domain.automation.subjects.Goal
import domain.kernel.time.Year
import domain.library.acquisition.{Work, Worklist}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class AcquisitionSweepSuite extends FunSuite:
  private val first = Work.Doi("10.5555/zq.first")
  private val second = Work.Doi("10.5555/zq.second")
  private val third = Work.Doi("10.5555/zq.third")
  private val query = AcquisitionSweep.Text("tin trade")
  private val bounds = AcquisitionSweep.Bounds(
    candidates = AcquisitionSweep.Limit(2),
    authors = AcquisitionSweep.Limit(1),
    abstractChars = AcquisitionSweep.Limit(6)
  )
  private def found(doi: Work.Doi): AcquisitionSweep.Found = AcquisitionSweep.Found(
    query,
    Work
      .empty(doi)
      .modify(_.authors)
      .setTo(Vector(Work.Author("Synthetic One"), Work.Author("Synthetic Two")))
      .modify(_.summary)
      .setTo(Some(Work.Abstract("A bounded synthetic abstract")))
  )

  test("discovery keeps first-query order, bounds data and counts exclusions before ranking"):
    val rows = Vector(
      found(first),
      found(first).modify(_.query).setTo(AcquisitionSweep.Text("another query")),
      found(second),
      found(third),
      found(Work.Doi("10.5555/zq.held")),
      found(Work.Doi("10.5555/zq.queued")),
      found(Work.Doi("10.5555/zq.retracted")).modify(_.work.standing).setTo(Work.Standing.Retracted),
      found(first).modify(_.work.doi).setTo(None)
    )
    val result = AcquisitionSweep.discover(
      rows,
      corpus = Set(Work.Doi("10.5555/zq.held")),
      queued = Set(Work.Doi("10.5555/zq.queued")),
      bounds
    )
    assertEquals(result.offered.map(_.doi), Vector(first, second))
    assertEquals(result.offered.map(_.query), Vector(query, query))
    assertEquals(result.offered.map(_.authors), Vector.fill(2)(Vector(Work.Author("Synthetic One"))))
    assertEquals(result.offered.map(_.summary), Vector.fill(2)(Some(AcquisitionSweep.Text("A boun"))))
    assertEquals(
      result.skipped.map(_.reason).toSet,
      Set(
        AcquisitionSweep.LeftOut.NoDoi,
        AcquisitionSweep.LeftOut.Retracted,
        AcquisitionSweep.LeftOut.InCorpus,
        AcquisitionSweep.LeftOut.AlreadyQueued,
        AcquisitionSweep.LeftOut.OverLimit
      )
    )
    assert(result.skipped.forall(_.count == AcquisitionSweep.Count(1)))

  test("unknown ranking DOIs retry, then salvage listed picks in model order without duplicates"):
    val offered = AcquisitionSweep
      .discover(Vector(found(first), found(second)), corpus = Set.empty, queued = Set.empty, bounds)
      .offered
    val answer = AcquisitionSweep.Ranking(
      Vector(
        AcquisitionSweep.Pick(
          AcquisitionSweep.Text("https://doi.org/10.5555/zq.second"),
          AcquisitionSweep.Text("  Relevant evidence  ")
        ),
        AcquisitionSweep.Pick(AcquisitionSweep.Text("10.5555/zq.unknown"), AcquisitionSweep.Text("invented")),
        AcquisitionSweep.Pick(AcquisitionSweep.Text("10.5555/zq.second"), AcquisitionSweep.Text("duplicate")),
        AcquisitionSweep.Pick(AcquisitionSweep.Text("10.5555/zq.first"), AcquisitionSweep.Text(""))
      )
    )
    assert(AcquisitionSweep.check(answer, offered, RunSteps.Round.More).isLeft)
    val kept = AcquisitionSweep.check(answer, offered, RunSteps.Round.Last).getOrElse(fail("last round"))
    assertEquals(kept.picks.map(_.candidate.doi), Vector(second, first))
    assertEquals(kept.picks.map(_.why), Vector(AcquisitionSweep.Text("Relevant evidence"), AcquisitionSweep.Text("")))
    assertEquals(kept.warnings.size, 1)

  test("a ranked acquisition item carries the DOI resolver, goal and trimmed rationale"):
    val row = found(first)
      .modify(_.work.title)
      .setTo(Some(Work.Title("Synthetic tin evidence")))
      .modify(_.work.year)
      .setTo(Some(Year(2000L)))
      .modify(_.work.access)
      .setTo(Work.Access.Open)
    val offered = AcquisitionSweep.discover(Vector(row), corpus = Set.empty, queued = Set.empty, bounds).offered
    val answer = AcquisitionSweep.Ranking(
      Vector(
        AcquisitionSweep.Pick(
          AcquisitionSweep.Text("10.5555/zq.first"),
          AcquisitionSweep.Text("  Explains the cargo  ")
        )
      )
    )
    val checked = AcquisitionSweep.check(answer, offered, RunSteps.Round.More).getOrElse(fail("ranking"))
    assertEquals(
      checked.picks.map(_.acquire(Goal.Slug("zq-tin"))),
      Vector(
        Worklist.Text(
          "Synthetic One (2000). Synthetic tin evidence. https://doi.org/10.5555/zq.first (open access) — for goal zq-tin: Explains the cargo"
        )
      )
    )
