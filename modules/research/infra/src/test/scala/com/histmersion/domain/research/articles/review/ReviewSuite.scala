package com.histmersion
package domain.research.articles.review

import domain.automation.subjects.{AgentRun, Approval, Item, Subject}
import domain.research.articles.Slug
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class ReviewSuite extends FunSuite:
  import ReviewWorld.*

  private def item(status: Item.Status, outcome: Option[Item.Outcome], attempts: Item.Attempts): Item =
    Item(
      id = Item.Id(7L),
      manager = Review.manager,
      kind = Review.kind,
      target = Subject("zz-art"),
      status = status,
      outcome = outcome,
      attempts = attempts,
      run = None,
      updated = updated("2026-12-01T10:00:00Z")
    )

  private object Text extends Newtype[String, Pure]:
    def of(text: String): T = carry(text)

  private def counts(openMajors: Int, openMinors: Int, findings: Int, runs: Int): Review.Counts =
    val open = Vector.fill(openMajors)(Ledger.Severity.Major) ++ Vector.fill(openMinors)(Ledger.Severity.Minor)
    val closed = Vector.fill(findings - open.size)(Ledger.Severity.Minor)
    val entries = (open.map(_ -> Ledger.Status.Open) ++ closed.map(_ -> Ledger.Status.Fixed)).zipWithIndex.map {
      case ((severity, status), index) =>
        entry(
          finding(Ledger.Finding.Id.lift.carried(Text.of(s"F$index")), Ledger.Reviewer.Rules, severity),
          run = AgentRun.Id.lift.carried(Text.of(s"run-${index % runs}")),
          round = Ledger.Round(1)
        ).modify(_.status).setTo(status)
    }
    Review.Counts.of(Ledger(slug = Slug("zz-art"), entries = entries, lessons = Vector.empty, task = None))

  private def facts(item: Option[Item], ledger: Option[Review.Counts], round: Option[AgentRun.Round]): Review.Facts =
    Review.Facts(item = item, ledger = ledger, round = round, waiting = Vector.empty)

  private def badge(facts: Review.Facts): (Review.State, Review.Badge.Label, Review.Badge.Detail) =
    val found = Review.Badge.of(facts)
    (found.state, found.label, found.detail)

  test("the counts helper builds the ledger it says"):
    assertEquals(
      counts(openMajors = 1, openMinors = 4, findings = 20, runs = 1),
      Review.Counts(
        openMajors = Review.Count(1),
        openMinors = Review.Count(4),
        findings = Review.Count(20),
        runs = Review.Count(1)
      )
    )

  test("no item and no ledger: not reviewed"):
    assertEquals(
      badge(facts(item = None, ledger = None, round = None)),
      (
        Review.State.Unreviewed,
        Review.Badge.Label("not reviewed"),
        Review.Badge.Detail("Not reviewed yet: no review of this article is recorded and none is queued.")
      )
    )

  test("an empty ledger and no item is still not reviewed; a cancelled item is no item"):
    val cancelled = Some(item(Item.Status.Cancelled, None, Item.Attempts(0)))
    assertEquals(badge(facts(item = None, ledger = Some(Review.Counts.none), round = None))._1, Review.State.Unreviewed)
    assertEquals(badge(facts(item = cancelled, ledger = None, round = None))._1, Review.State.Unreviewed)
    val reviewed = Some(counts(openMajors = 2, openMinors = 0, findings = 5, runs = 1))
    assertEquals(badge(facts(item = cancelled, ledger = reviewed, round = None))._1, Review.State.MajorsOpen)

  test("a pending item that never ran is queued; a held one too"):
    assertEquals(
      badge(facts(item = Some(item(Item.Status.Pending, None, Item.Attempts(0))), ledger = None, round = None)),
      (
        Review.State.Queued,
        Review.Badge.Label("queued"),
        Review.Badge.Detail("Queued for review. The review manager starts the panel when a run slot is free.")
      )
    )
    assertEquals(
      badge(facts(item = Some(item(Item.Status.Held, None, Item.Attempts(0))), ledger = None, round = None))._1,
      Review.State.Queued
    )

  test("a pending item after a run says how the run ended and what is open"):
    val waited = item(
      Item.Status.Pending,
      Some(Item.Outcome("1 open MAJOR after run 1; again after a 30-minute cooldown")),
      Item.Attempts(1)
    )
    assertEquals(
      badge(facts(Some(waited), Some(counts(openMajors = 1, openMinors = 4, findings = 20, runs = 1)), None))._3,
      Review.Badge.Detail(
        "Queued for review. Run 1 ended without converging: 1 open MAJOR after run 1; again after a 30-minute " +
          "cooldown. Open so far: 1 MAJOR, 4 minor."
      )
    )

  test("an active item is in review, with the pass its run is in"):
    val active = Review.Badge.of(
      facts(
        item = Some(item(Item.Status.Active, None, Item.Attempts(2))),
        ledger = Some(counts(openMajors = 2, openMinors = 1, findings = 9, runs = 2)),
        round = Some(AgentRun.Round(3))
      )
    )
    assertEquals(
      (active.state, active.label, active.detail, active.round),
      (
        Review.State.InReview,
        Review.Badge.Label("in review · round 3"),
        Review.Badge.Detail(
          "In review: the review panel is working on it now (round 3 of this run). Open so far: 2 MAJOR, 1 minor."
        ),
        Some(AgentRun.Round(3))
      )
    )
    assertEquals(
      badge(facts(item = Some(item(Item.Status.Active, None, Item.Attempts(0))), ledger = None, round = None)),
      (
        Review.State.InReview,
        Review.Badge.Label("in review"),
        Review.Badge.Detail("In review: the review panel is working on it now.")
      )
    )

  test("a round outside a run in progress is not reported"):
    val done = Review.Badge.of(
      facts(
        item = Some(item(Item.Status.Done, Some(Item.Outcome("converged after 1 run")), Item.Attempts(1))),
        ledger = Some(counts(openMajors = 0, openMinors = 0, findings = 3, runs = 1)),
        round = Some(AgentRun.Round(2))
      )
    )
    assertEquals(done.round, None)

  test("done with no open MAJOR: passed, with the minors still open and the manager's word"):
    assertEquals(
      badge(
        facts(
          item = Some(item(Item.Status.Done, Some(Item.Outcome("converged after 1 run")), Item.Attempts(1))),
          ledger = Some(counts(openMajors = 0, openMinors = 2, findings = 7, runs = 1)),
          round = None
        )
      ),
      (
        Review.State.Passed,
        Review.Badge.Label("passed"),
        Review.Badge.Detail(
          "Reviewed: passed — no MAJOR finding is open. 2 minor findings still open. 7 findings raised over 1 run. " +
            "Review manager: converged after 1 run."
        )
      )
    )

  test("a ledger without an item (a review run outside the manager) counts as reviewed"):
    assertEquals(
      badge(facts(item = None, ledger = Some(counts(openMajors = 0, openMinors = 0, findings = 4, runs = 2)), None)),
      (
        Review.State.Passed,
        Review.Badge.Label("passed"),
        Review.Badge.Detail("Reviewed: passed — no MAJOR finding is open. 4 findings raised over 2 runs.")
      )
    )

  test("done but MAJOR findings open: majors open"):
    val open = Review.Badge.of(
      facts(
        item = Some(item(Item.Status.Done, None, Item.Attempts(2))),
        ledger = Some(counts(openMajors = 3, openMinors = 0, findings = 12, runs = 2)),
        round = None
      )
    )
    assertEquals(
      (open.state, open.label, open.detail, open.counts.openMajors),
      (
        Review.State.MajorsOpen,
        Review.Badge.Label("3 majors open"),
        Review.Badge.Detail("Reviewed: 3 MAJOR findings are still open. Found over 2 runs."),
        Review.Count(3)
      )
    )

  test("a stopped or failed item: stopped, the manager's reason without its own lead, the larger run count"):
    val reason = Item.Outcome("stopped: the open MAJORs did not go down over 2 runs (now 1) (task #12)")
    assertEquals(
      badge(
        facts(
          item = Some(item(Item.Status.Stopped, Some(reason), Item.Attempts(2))),
          ledger = Some(counts(openMajors = 1, openMinors = 0, findings = 30, runs = 1)),
          round = None
        )
      ),
      (
        Review.State.Stopped,
        Review.Badge.Label("review stopped"),
        Review.Badge.Detail(
          "Review stopped after 2 runs: the open MAJORs did not go down over 2 runs (now 1) (task #12). " +
            "1 MAJOR finding is still open. A person decides what happens next."
        )
      )
    )
    assertEquals(
      badge(
        facts(
          item = Some(item(Item.Status.Failed, Some(Item.Outcome("failed: no model")), Item.Attempts(1))),
          ledger = None,
          round = None
        )
      ),
      (
        Review.State.Stopped,
        Review.Badge.Label("review failed"),
        Review.Badge.Detail(
          "Review failed after 1 run: no model. 0 MAJOR findings are still open. A person decides what happens next."
        )
      )
    )
    assertEquals(
      badge(
        facts(
          item = Some(item(Item.Status.Stopped, None, Item.Attempts(1))),
          ledger = Some(counts(openMajors = 2, openMinors = 0, findings = 9, runs = 3)),
          round = None
        )
      )._3,
      Review.Badge.Detail(
        "Review stopped after 3 runs. 2 MAJOR findings are still open. A person decides what happens next."
      )
    )

  test("approvals waiting for a person are named in the detail"):
    val waiting = Review.Facts(
      item = None,
      ledger = None,
      round = None,
      waiting = Vector(
        Approval(Approval.Id(741L), Review.Waiting.Filter.kind, Subject("zz-art"), Approval.State.open),
        Approval(Approval.Id(742L), Review.Waiting.Publish.kind, Subject("zz-art"), Approval.State.open)
      )
    )
    assertEquals(
      badge(waiting)._3,
      Review.Badge.Detail(
        "Not reviewed yet: no review of this article is recorded and none is queued. Waiting for a person: " +
          "approval #741 (article-filter), approval #742 (article-publish)."
      )
    )

  test("the counts: open findings by severity, every finding, every run that raised or closed one"):
    assertEquals(
      Review.Counts.of(history),
      Review.Counts(
        openMajors = Review.Count(1),
        openMinors = Review.Count(1),
        findings = Review.Count(4),
        runs = Review.Count(2)
      )
    )

  test("the history groups findings by run and pass, oldest first, with what became of each"):
    val starts = Map(first -> started("2026-10-01T10:00:00Z"), second -> started("2026-10-02T10:00:00Z"))
    val rounds = Review.history(history, starts)
    assertEquals(
      rounds.map(round =>
        (round.run, round.number, round.round, round.started, round.findings.map(_.entry.finding.id))
      ),
      Vector(
        (
          first,
          Review.RunNumber(1),
          Ledger.Round(1),
          starts.get(first),
          Vector(Ledger.Finding.Id("R1"), Ledger.Finding.Id("S1"))
        ),
        (first, Review.RunNumber(1), Ledger.Round(2), starts.get(first), Vector(Ledger.Finding.Id("C1"))),
        (second, Review.RunNumber(2), Ledger.Round(1), starts.get(second), Vector(Ledger.Finding.Id("M1")))
      )
    )
    assertEquals(
      rounds.flatMap(_.findings).map(found => found.entry.finding.id -> found.closedIn),
      Vector(
        Ledger.Finding.Id("R1") -> Some(Review.RunNumber(1)),
        Ledger.Finding.Id("S1") -> Some(Review.RunNumber(2)),
        Ledger.Finding.Id("C1") -> None,
        Ledger.Finding.Id("M1") -> None
      )
    )

  test("runs order by their start; a run with no record left goes first; otherwise ledger order"):
    assertEquals(
      Review.order(history, Map(first -> started("2026-10-03T00:00:00Z"), second -> started("2026-10-02T00:00:00Z"))),
      Vector(second, first)
    )
    assertEquals(Review.order(history, Map(first -> started("2026-10-03T00:00:00Z"))), Vector(second, first))
    assertEquals(Review.order(history, Map.empty), Vector(first, second))
    assertEquals(
      Review.history(
        Ledger(slug = Slug("zz-empty"), entries = Vector.empty, lessons = Vector.empty, task = None),
        Map.empty
      ),
      Vector.empty
    )

  test("a run named by no id is left out of the order and numbered unknown"):
    val unnamed = history.modify(_.entries).using(_.map(found => found.modify(_.run).setTo(AgentRun.Id(""))))
    assertEquals(Review.order(unnamed, Map.empty), Vector(first, second))
    assertEquals(
      Review.history(unnamed, Map.empty).map(round => (round.number, round.round)),
      Vector(Review.RunNumber.unknown -> Ledger.Round(1), Review.RunNumber.unknown -> Ledger.Round(2))
    )
