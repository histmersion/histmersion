package com.histmersion
package domain.research.workflows

import domain.automation.agents.OutputComparison
import domain.research.articles.review.Ledger
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class ReviewComparisonSuite extends FunSuite:
  private def finding(
      id: Ledger.Finding.Id,
      reviewer: Ledger.Reviewer,
      severity: Ledger.Severity,
      where: Ledger.Finding.Where,
      quote: Ledger.Finding.Quote,
      issue: Ledger.Finding.Issue
  ): Ledger.Finding =
    Ledger.Finding(
      id = id,
      reviewer = reviewer,
      severity = severity,
      kind = Ledger.Finding.Kind("date"),
      where = where,
      quote = quote,
      issue = issue,
      fix = Ledger.Finding.Fix("fix it"),
      evidence = Vector.empty,
      escalated = Ledger.Escalated.Regular,
      pair = None
    )

  private def report(
      reviewer: Ledger.Reviewer,
      verdict: ReviewArticle.Verdict,
      findings: Vector[Ledger.Finding]
  ): ReviewArticle.Report =
    ReviewArticle.Report(
      reviewer,
      verdict,
      findings,
      None,
      Vector.empty,
      Vector.empty,
      Vector.empty,
      Vector.empty,
      Vector.empty
    )

  private def merged(findings: Vector[Ledger.Finding]): ReviewArticle.Merged =
    ReviewArticle.Merged(
      Ledger.Round(1),
      ReviewArticle.Verdict.of(findings),
      findings,
      None,
      Vector.empty,
      Vector.empty,
      Vector.empty
    )

  private val undefined = finding(
    Ledger.Finding.Id("R1"),
    Ledger.Reviewer.Rules,
    Ledger.Severity.Major,
    Ledger.Finding.Where("Intro"),
    Ledger.Finding.Quote(""),
    Ledger.Finding.Issue("tin is not defined")
  )
  private val undefinedAtAll = finding(
    Ledger.Finding.Id("R1"),
    Ledger.Reviewer.Rules,
    Ledger.Severity.Major,
    Ledger.Finding.Where("Intro"),
    Ledger.Finding.Quote(""),
    Ledger.Finding.Issue("tin is not defined at all")
  )
  private val unsupported = finding(
    Ledger.Finding.Id("S1"),
    Ledger.Reviewer.Skeptic,
    Ledger.Severity.Major,
    Ledger.Finding.Where("Disagreements"),
    Ledger.Finding.Quote("The date of the wreck is argued"),
    Ledger.Finding.Issue("the date has no support in the record")
  )
  private val missing = finding(
    Ledger.Finding.Id("S1"),
    Ledger.Reviewer.Skeptic,
    Ledger.Severity.Minor,
    Ledger.Finding.Where("Open questions"),
    Ledger.Finding.Quote(""),
    Ledger.Finding.Issue("a source is missing")
  )

  private val one = OutputComparison.Label("0190d6a1")
  private val two = OutputComparison.Label("0190d6a2")

  private val first = ReviewComparison.Outputs(
    one,
    Vector(merged(Vector(undefined, unsupported))),
    Vector(
      report(Ledger.Reviewer.Rules, ReviewArticle.Verdict.Major, Vector(undefined)),
      report(Ledger.Reviewer.ColdReader, ReviewArticle.Verdict.Pass, Vector.empty),
      report(Ledger.Reviewer.Skeptic, ReviewArticle.Verdict.Major, Vector(unsupported))
    ),
    Some(Vector.empty)
  )
  private val second = ReviewComparison.Outputs(
    two,
    Vector(merged(Vector(undefinedAtAll, missing))),
    Vector(
      report(Ledger.Reviewer.Rules, ReviewArticle.Verdict.Major, Vector(undefinedAtAll)),
      report(Ledger.Reviewer.ColdReader, ReviewArticle.Verdict.Pass, Vector.empty),
      report(Ledger.Reviewer.Skeptic, ReviewArticle.Verdict.Minor, Vector(missing))
    ),
    Some(Vector.empty)
  )

  private object Tally extends Newtype[Int, Pure]:
    def of(number: Int): T = carry(number)

  private def count(number: Int): ReviewPanel.Count = ReviewPanel.Count.lift.carried(Tally.of(number))

  private def reviewed(
      reviewer: Ledger.Reviewer,
      verdict: Option[ReviewArticle.Verdict],
      majors: Int,
      minors: Int
  ): ReviewComparison.Reviewed =
    ReviewComparison.Reviewed(reviewer, verdict, majors = count(majors), minors = count(minors))

  test("a review run's side: the last verdict, the rounds, round 1 per reviewer and by kind, and its majors"):
    val sides = Vector(first, second).map(ReviewComparison.side)
    assertEquals(
      sides.map(side => (side.verdict, side.rounds)),
      Vector.fill(2)(Some(ReviewArticle.Verdict.Major) -> count(1))
    )
    assertEquals(
      sides.map(_.reviewers.filter(_.reviewer != Ledger.Reviewer.Mechanical)),
      Vector(
        Vector(
          reviewed(Ledger.Reviewer.Rules, Some(ReviewArticle.Verdict.Major), majors = 1, minors = 0),
          reviewed(Ledger.Reviewer.ColdReader, Some(ReviewArticle.Verdict.Pass), majors = 0, minors = 0),
          reviewed(Ledger.Reviewer.Skeptic, Some(ReviewArticle.Verdict.Major), majors = 1, minors = 0)
        ),
        Vector(
          reviewed(Ledger.Reviewer.Rules, Some(ReviewArticle.Verdict.Major), majors = 1, minors = 0),
          reviewed(Ledger.Reviewer.ColdReader, Some(ReviewArticle.Verdict.Pass), majors = 0, minors = 0),
          reviewed(Ledger.Reviewer.Skeptic, Some(ReviewArticle.Verdict.Minor), majors = 0, minors = 1)
        )
      )
    )
    assertEquals(
      sides.map(_.reviewers.last),
      Vector.fill(2)(reviewed(Ledger.Reviewer.Mechanical, None, majors = 0, minors = 0))
    )
    assertEquals(
      sides.map(_.kinds),
      Vector.fill(2)(Vector(ReviewComparison.Kinds(Ledger.Finding.Kind("date"), count(2))))
    )
    assertEquals(
      sides.map(_.majors),
      Vector(
        Vector(
          Ledger.Finding.Line("R1 major (Intro): tin is not defined"),
          Ledger.Finding.Line("S1 major (Disagreements): the date has no support in the record")
        ),
        Vector(Ledger.Finding.Line("R1 major (Intro): tin is not defined at all"))
      )
    )

  test("the majors two runs share: the same place and a similar problem, or the same quote, matched one to one"):
    val overlaps = ReviewComparison.overlaps(Vector(first.majors, second.majors))
    assertEquals(
      overlaps,
      Vector(
        ReviewComparison.Overlap(
          first = one,
          second = two,
          firstMajors = count(2),
          secondMajors = count(1),
          pairs = Vector(ReviewComparison.Pair(first = Ledger.Finding.Id("R1"), second = Ledger.Finding.Id("R1")))
        )
      )
    )
    assertEquals(
      ReviewComparison.shared(first = Vector(undefined, undefined), second = Vector(undefinedAtAll)).size,
      1
    )
    assertEquals(ReviewComparison.shared(first = Vector(unsupported), second = Vector(missing)), Vector.empty)

  test("the shared measure is symmetric and every finding is its own match"):
    val all = Vector(undefined, undefinedAtAll, unsupported, missing)
    all.foreach(finding => assert(Ledger.sameMajor(one = finding, other = finding)))
    for a <- all; b <- all do assertEquals(Ledger.sameMajor(one = a, other = b), Ledger.sameMajor(one = b, other = a))

  test("the comparison table holds master's rows and sections"):
    val compared = ReviewComparison.compared(
      Vector(ReviewComparison.side(first), ReviewComparison.side(second)),
      ReviewComparison.overlaps(Vector(first.majors, second.majors))
    )
    assertEquals(
      compared.rows,
      Vector(
        OutputComparison.Row(
          OutputComparison.Label("verdict (last round)"),
          Vector(OutputComparison.Cell("MAJOR"), OutputComparison.Cell("MAJOR"))
        ),
        OutputComparison
          .Row(OutputComparison.Label("rounds"), Vector(OutputComparison.Cell("1"), OutputComparison.Cell("1"))),
        OutputComparison.Row(
          OutputComparison.Label("rules (round 1)"),
          Vector(OutputComparison.Cell("MAJOR · 1 major, 0 minor"), OutputComparison.Cell("MAJOR · 1 major, 0 minor"))
        ),
        OutputComparison.Row(
          OutputComparison.Label("cold-reader (round 1)"),
          Vector(OutputComparison.Cell("PASS · 0 major, 0 minor"), OutputComparison.Cell("PASS · 0 major, 0 minor"))
        ),
        OutputComparison.Row(
          OutputComparison.Label("skeptic (round 1)"),
          Vector(OutputComparison.Cell("MAJOR · 1 major, 0 minor"), OutputComparison.Cell("MINOR · 0 major, 1 minor"))
        ),
        OutputComparison.Row(
          OutputComparison.Label("mechanical (round 1)"),
          Vector(OutputComparison.Cell("0 major, 0 minor"), OutputComparison.Cell("0 major, 0 minor"))
        ),
        OutputComparison.Row(
          OutputComparison.Label("kind: date (round 1)"),
          Vector(OutputComparison.Cell("2"), OutputComparison.Cell("2"))
        )
      )
    )
    assertEquals(
      compared.sections,
      Vector(
        OutputComparison.Section(
          OutputComparison.Label("Major findings in common (round 1)"),
          Vector(OutputComparison.Cell("0190d6a1 × 0190d6a2: 1 shared of 2 and 1 (R1 ↔ R1)"))
        ),
        OutputComparison.Section(
          OutputComparison.Label("Major findings of 0190d6a1 (round 1)"),
          Vector(
            OutputComparison.Cell("R1 major (Intro): tin is not defined"),
            OutputComparison.Cell("S1 major (Disagreements): the date has no support in the record")
          )
        ),
        OutputComparison.Section(
          OutputComparison.Label("Major findings of 0190d6a2 (round 1)"),
          Vector(OutputComparison.Cell("R1 major (Intro): tin is not defined at all"))
        )
      )
    )
