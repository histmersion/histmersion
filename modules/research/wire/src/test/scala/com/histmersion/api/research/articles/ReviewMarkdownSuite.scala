package com.histmersion
package api.research.articles

import kernel.Newtype
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Instant

final class ReviewMarkdownSuite extends FunSuite:
  private object Moment extends Newtype[Instant, Pure]:
    def at(text: String): T = carry(Instant.parse(text))

  private def finding(
      outcome: Review.Fate,
      closedBy: Option[Review.Finding.Closer],
      reopened: Review.Count,
      deferred: Review.Finding.Deferred
  ): Review.Finding =
    val closed = closedBy.isDefined
    Review.Finding(
      id = Review.Finding.Id("S2"),
      reviewer = Review.Reviewer.Skeptic,
      severity = Review.Severity.Major,
      kind = Review.Finding.Kind("omitted-critique"),
      where = Review.Finding.Where("Debate"),
      problem = Review.Finding.Issue("no critique"),
      fix = Review.Finding.Fix(""),
      quote = Review.Finding.Quote(""),
      outcome = outcome,
      note = if closed then Review.Finding.Note("the record does not bear on it") else Review.Finding.Note(""),
      closedBy = closedBy,
      closedRound = Option.when(closed)(Review.Number(2)),
      closedRunNumber = Option.when(closed)(Review.Number(1)),
      reopened = reopened,
      deferred = deferred
    )

  private def rejected: Review.Finding =
    finding(
      outcome = Review.Fate.Rejected,
      closedBy = Some(Review.Finding.Closer("fixer")),
      reopened = Review.Count(0),
      deferred = Review.Finding.Deferred.open
    )

  private def open(outcome: Review.Fate, reopened: Review.Count, deferred: Review.Finding.Deferred): Review.Finding =
    finding(outcome = outcome, closedBy = None, reopened = reopened, deferred = deferred)

  test("reviewers by the names a person reads"):
    assertEquals(
      Review.Reviewer.values.toVector.map(Review.reviewer),
      Vector("mechanical check", "rules reviewer", "cold reader", "skeptic")
    )

  test("a finding's fate in words: who closed it, when, how often it came back, and the note"):
    val plain = Review.Finding.Deferred.open
    assertEquals(Review.fate(rejected), "rejected by fixer in run 1, round 2: the record does not bear on it")
    assertEquals(Review.fate(open(Review.Fate.Open, Review.Count(0), plain)), "open")
    assertEquals(
      Review.fate(open(Review.Fate.Open, Review.Count(2), Review.Finding.Deferred.deferred)),
      "open (left for the next run) (reopened 2 times)"
    )
    assertEquals(Review.fate(open(Review.Fate.Open, Review.Count(1), plain)), "open (reopened 1 time)")
    assertEquals(Review.fate(open(Review.Fate.WontFix, Review.Count(0), plain)), "won't fix")
    assertEquals(Review.fate(open(Review.Fate.SetAside, Review.Count(0), plain)), "set aside")
    assertEquals(
      Review.fate(
        finding(
          outcome = Review.Fate.Fixed,
          closedBy = Some(Review.Finding.Closer("cold-reader")),
          reopened = Review.Count(0),
          deferred = plain
        )
      ),
      "fixed by cold reader in run 1, round 2: the record does not bear on it"
    )

  private def reviewed(rounds: Vector[Review.Round], goals: Vector[Review.Goal], approvals: Vector[Review.Approval]) =
    Review(
      slug = Slug("zz-art"),
      badge = Review.Badge(
        state = Review.State.Passed,
        label = Review.Label("passed"),
        detail = Review.Detail("Reviewed: passed — no MAJOR finding is open."),
        openMajors = Review.Count(0),
        openMinors = Review.Count(0),
        findings = Review.Count(1),
        runs = Review.Count(1),
        round = None
      ),
      outcome = Some(Review.Outcome("converged after 1 run")),
      updatedAt = Some(Review.At.lift.carried(Moment.at("2026-10-02T09:00:00Z"))),
      rounds = rounds,
      goals = goals,
      approvals = approvals
    )

  private def passed: Review =
    reviewed(
      rounds = Vector(
        Review.Round(
          run = Review.Run("r"),
          runNumber = Review.Number(1),
          round = Review.Number(1),
          startedAt = None,
          findings = Vector(rejected)
        )
      ),
      goals = Vector(Review.Goal(Review.Goal.Slug("g"), Review.Goal.Title("A goal"), Review.Goal.Stage.Reviewed)),
      approvals = Vector(Review.Approval(Review.Approval.Id(7L), Review.Approval.Kind("article-filter")))
    )

  test("the Markdown: state, the manager's word, goals, approvals waiting, then the history by run and round"):
    assertEquals(
      Review.markdown(passed).shown,
      "## Review of [[zz-art]]\n\n**passed** — Reviewed: passed — no MAJOR finding is open.\n\n" +
        "Review manager: converged after 1 run (2026-10-02T09:00:00Z)\n\n### Research goals\n\n- `g` (reviewed) A goal" +
        "\n\n### Waiting for a person\n\n- approval #7 (article-filter)\n\n### Review history\n\n#### Run 1, round 1\n\n" +
        "- **S2** MAJOR · skeptic · omitted-critique · Debate: no critique — *rejected by fixer in run 1, round 2: the " +
        "record does not bear on it*"
    )
    assertEquals(
      Review.markdown(reviewed(rounds = Vector.empty, goals = Vector.empty, approvals = Vector.empty)).shown,
      "## Review of [[zz-art]]\n\n**passed** — Reviewed: passed — no MAJOR finding is open.\n\n" +
        "Review manager: converged after 1 run (2026-10-02T09:00:00Z)\n\n### Review history\n\nNo finding recorded."
    )

  test("a review crosses the wire with its words and reads back; its times are to the second"):
    val written = KindlingsJsonValueCodec.writeToString(passed)
    Vector("\"state\":\"passed\"", "\"outcome\":\"rejected\"", "\"status\":\"reviewed\"", "\"deferred\":false")
      .foreach(part => assert(written.contains(part), s"$part in $written"))
    assertEquals(KindlingsJsonValueCodec.readFromString[Review](written), Right(passed))
    assertEquals(
      Review.At.toSecond(Review.At.lift.carried(Moment.at("2026-12-11T23:24:36.399923Z"))),
      Review.At.lift.carried(Moment.at("2026-12-11T23:24:36Z"))
    )
