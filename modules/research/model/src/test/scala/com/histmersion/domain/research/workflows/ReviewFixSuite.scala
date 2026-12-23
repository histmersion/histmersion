package com.histmersion
package domain.research.workflows

import domain.automation.agents.RunSteps
import domain.automation.models.{ModelStep, ToolLoop}
import domain.automation.subjects.AgentRun
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.citations.Edge
import domain.research.articles.review.Ledger
import domain.research.articles.{Article, Critique, Draft, Slug}
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Duration

final class ReviewFixSuite extends FunSuite:
  private object Typed extends Newtype[String, Pure]:
    def of(text: String): T = carry(text)
    def raw(body: Article.Body): String = unwrap(lift.carried(body))

  private def text(value: String): ReviewPanel.Text = ReviewPanel.Text.lift.carried(Typed.of(value))
  private def body(value: String): Article.Body = Article.Body.lift.carried(Typed.of(value))

  private val tin = Citekey("zq2019_tin")
  private val isotopes = Citekey("zq2024_isotopes")
  private val slug = Slug("zq-tin")
  private val run = AgentRun.Id("6a1f0c2e-0000-4000-8000-000000000002")

  private val before = body(
    "Tin reached the Aegean by sea [[zq2019_tin]].\n\nThe tin came from Anatolia [[zq2019_tin]].\n\n" +
      "## Disagreements\n\nThe date is argued [[zq2019_tin]].\n\n## Open questions\n\nMines [[zq2019_tin]]."
  )

  private val records = new ReviewPanel.Records:
    def record(citekey: Citekey): Option[ReviewPanel.Record] =
      Option.when(citekey == tin)(
        ReviewPanel.Record(tin, text("The Uluburun ship carried ten tons of copper and one ton of tin."))
      )

  private val rule = ReviewPanel.Rule(records, ReviewPanel.MinRatio(0.9), ReviewPanel.Count(500))

  private def side(citekey: Citekey, citing: Critique.Citing): Critique.Side =
    Critique.Side(citekey, None, None, citing, Critique.Mentions(1))

  private def critique(state: Critique.State): Critique =
    Critique(
      src = side(isotopes, Critique.Citing.Uncited),
      kinds = Vector(Edge.Kind.Refutes),
      dst = side(tin, Critique.Citing.Cited),
      state = state,
      reason = None
    )

  private def snapshot(critiques: Vector[Critique]): ReviewArticle.Snapshot =
    ReviewArticle.Snapshot(
      slug = slug,
      title = Article.Title("Tin"),
      kind = Article.Kind.Word("concept"),
      body = before,
      updatedAt = None,
      truncated = ReviewArticle.Snapshot.Truncated.Whole,
      coverage = None,
      cited = Vector.empty,
      critiques = critiques
    )

  private def finding(
      id: Ledger.Finding.Id,
      reviewer: Ledger.Reviewer,
      kind: Ledger.Finding.Kind,
      quote: Ledger.Finding.Quote,
      pair: Option[Ledger.Pair] = None
  ): Ledger.Finding =
    Ledger.Finding(
      id = id,
      reviewer = reviewer,
      severity = Ledger.Severity.Major,
      kind = kind,
      where = Ledger.Finding.Where("Intro"),
      quote = quote,
      issue = Ledger.Finding.Issue("a problem"),
      fix = Ledger.Finding.Fix("fix it"),
      evidence = Vector.empty,
      escalated = Ledger.Escalated.Regular,
      pair = pair
    )

  private val define =
    finding(
      Ledger.Finding.Id("R1"),
      Ledger.Reviewer.Rules,
      Ledger.Finding.Kind("term"),
      Ledger.Finding.Quote("Tin reached")
    )
  private val date =
    finding(
      Ledger.Finding.Id("S1"),
      Ledger.Reviewer.Skeptic,
      Ledger.Finding.Kind("date"),
      Ledger.Finding.Quote("The date")
    )
  private val missing = finding(
    Ledger.Finding.Id("S2"),
    Ledger.Reviewer.Skeptic,
    Ledger.Finding.Kind("missing-critique"),
    Ledger.Finding.Quote("The tin came from Anatolia"),
    Some(Ledger.Pair(src = isotopes, dst = tin))
  )

  private def merged(found: Vector[Ledger.Finding]): ReviewArticle.Merged =
    ReviewArticle.Merged(
      round = Ledger.Round(1),
      verdict = ReviewArticle.Verdict.Major,
      findings = found,
      explainBack = None,
      emptySlots = Vector.empty,
      proposals = Vector.empty,
      deferred = Vector.empty
    )

  private val empty = Ledger(slug, Vector.empty, Vector.empty, None)

  private def revise(pairs: Article.Body -> Vector[Critique]): ReviewFix.Revise = new ReviewFix.Revise:
    def revised(edits: Vector[Draft.Edit]): Either[Problems, ReviewFix.Revision] =
      val corpus = Draft.Corpus(sources = Set(tin, isotopes), targets = Set.empty, sections = Draft.Sections.Given)
      val applied = Draft.applied(before = before, draft = Draft.Edits(edits), corpus = corpus)
      val checked = Draft.checked(
        slug = slug,
        kind = Article.Kind.Word("concept"),
        applied = applied,
        corpus = corpus,
        formattedBefore = Vector.empty,
        formattedAfter = Vector.empty
      )
      Right(ReviewFix.Revision(checked, checked.after, Vector.empty, pairs(checked.after)))

  private def unchanged: ReviewFix.Revise = revise(_ => Vector(critique(Critique.State.Open)))

  private def replace(anchor: String, passage: String): Draft.Edit =
    Draft.Edit(
      op = Draft.Op.Replace,
      anchor = Draft.Anchor.lift.carried(Typed.of(anchor)),
      text = Some(Draft.Passage.lift.carried(Typed.of(passage)))
    )

  private def answer(
      edits: Vector[Draft.Edit] = Vector.empty,
      applied: Vector[String] = Vector.empty,
      rejected: Vector[ReviewFix.Rejection] = Vector.empty,
      setAside: Vector[ReviewFix.SetAside] = Vector.empty
  ): ReviewFix.Answer =
    ReviewFix.Answer(
      edits = edits,
      applied = applied.map(text),
      rejected = rejected,
      unresolvedMoved = Vector.empty,
      notes = text(""),
      reasons = Vector.empty,
      wontFix = Vector.empty,
      setAside = setAside
    )

  private def fixed(answer: Either[RunSteps.Feedback, ReviewArticle.Fix]): ReviewArticle.Fix =
    answer.fold(feedback => fail(s"sent back: $feedback"), identity)

  test("every MAJOR is applied or rejected; on the last round an unanswered one is recorded not fixed"):
    val partial =
      answer(edits = Vector(replace(anchor = "Tin reached", passage = "Tin, a metal, reached")), applied = Vector("R1"))
    val shown = merged(Vector(define, date))
    val open = snapshot(Vector(critique(Critique.State.Open)))
    assert(ReviewFix.checked(partial, shown, empty, open, unchanged, rule, RunSteps.Round.More).isLeft)
    val last = fixed(ReviewFix.checked(partial, shown, empty, open, unchanged, rule, RunSteps.Round.Last))
    assertEquals(last.applied, Vector(Ledger.Finding.Id("R1")))
    assertEquals(last.notFixed.map(_.id), Vector(Ledger.Finding.Id("S1")))
    assertNotEquals(last.body, before)

  test("a rejection stands only with the record's sentence, and never of a mechanical or reader finding"):
    def rejection(id: String, quote: String) =
      ReviewFix.Rejection(
        id = text(id),
        reason = text("the record dates it"),
        citekey = text("zq2019_tin"),
        quote = text(quote)
      )
    val shown = merged(Vector(date))
    val open = snapshot(Vector(critique(Critique.State.Open)))
    val wrong = answer(rejected = Vector(rejection("S1", "a sentence no record holds anywhere")))
    assert(ReviewFix.checked(wrong, shown, empty, open, unchanged, rule, RunSteps.Round.More).isLeft)
    val right = answer(rejected = Vector(rejection("S1", "one ton of tin")))
    val done = fixed(ReviewFix.checked(right, shown, empty, open, unchanged, rule, RunSteps.Round.More))
    assertEquals(done.rejected.map(_.citekey), Vector(tin))
    val mechanical =
      date.modify(_.reviewer).setTo(Ledger.Reviewer.Mechanical).modify(_.id).setTo(Ledger.Finding.Id("M1"))
    val machine = answer(rejected = Vector(rejection("M1", "one ton of tin")))
    assert(
      ReviewFix.checked(machine, merged(Vector(mechanical)), empty, open, unchanged, rule, RunSteps.Round.More).isLeft
    )

  test("an applied missing critique leaves its pair answered, else it is sent back and on the last round not fixed"):
    val shown = merged(Vector(missing))
    val open = snapshot(Vector(critique(Critique.State.Open)))
    val claimed = answer(
      edits = Vector(replace(anchor = "Anatolia", passage = "Anatolia, as one study holds")),
      applied = Vector("S2")
    )
    assert(ReviewFix.checked(claimed, shown, empty, open, unchanged, rule, RunSteps.Round.More).isLeft)
    val last = fixed(ReviewFix.checked(claimed, shown, empty, open, unchanged, rule, RunSteps.Round.Last))
    assertEquals(last.applied, Vector.empty)
    assertEquals(last.notFixed.map(_.id), Vector(missing.id))
    val answered = revise(_ => Vector(critique(Critique.State.Addressed)))
    val cited = answer(
      edits = Vector(
        replace(
          anchor = "Anatolia [[zq2019_tin]]",
          passage = "Anatolia [[zq2019_tin]], disputed by [[zq2024_isotopes]]"
        )
      ),
      applied = Vector("S2")
    )
    assertEquals(
      fixed(ReviewFix.checked(cited, shown, empty, open, answered, rule, RunSteps.Round.More)).applied,
      Vector(missing.id)
    )

  test("a missing critique set aside with a reason closes; a pair-only set-aside is kept as a pair reason"):
    val shown = merged(Vector(missing))
    val open = snapshot(Vector(critique(Critique.State.Open)))
    val aside = answer(
      setAside = Vector(
        ReviewFix.SetAside(id = text("S2"), pair = None, reason = text("the article cites it for the cargo only")),
        ReviewFix.SetAside(id = text(""), pair = Some(text("zq2024_isotopes>zq2019_tin")), reason = text("same reason"))
      )
    )
    val done = fixed(ReviewFix.checked(aside, shown, empty, open, unchanged, rule, RunSteps.Round.More))
    assertEquals(done.setAside.map(_.id), Vector(missing.id))
    assertEquals(done.pairsAside.map(_.pair), Vector(Ledger.Pair(src = isotopes, dst = tin)))
    assertEquals(done.notFixed, Vector.empty)

  test(
    "a revision that brings back the text a closed finding fixed is sent back, and the edit is dropped on the last round"
  ):
    val closedFinding = finding(
      Ledger.Finding.Id("R7"),
      Ledger.Reviewer.Rules,
      Ledger.Finding.Kind("language"),
      Ledger.Finding.Quote("plainly the finest metal of all")
    )
    val withFixed = empty
      .absorbed(Vector(closedFinding), run, Ledger.Round(1))
      .ledger
      .fixed(
        Ledger.Answer(
          applied = Vector(Ledger.Finding.Id("R1")),
          repaired = Vector.empty,
          notFixed = Vector.empty,
          rejected = Vector.empty,
          wontFix = Vector.empty,
          setAside = Vector.empty
        ),
        run,
        Ledger.Round(1)
      )
      .checked(
        Ledger.Reviewer.Rules,
        Vector(
          Ledger.Check(
            id = Ledger.Finding.Id("R1"),
            fixed = Ledger.Check.Fixed.Fixed,
            quote = Ledger.Closure.Quote(""),
            note = Ledger.Closure.Note("gone")
          )
        ),
        run,
        Ledger.Round(2)
      )
    assertEquals(withFixed.entries.map(_.status), Vector(Ledger.Status.Fixed))
    val shown = merged(Vector(define))
    val open = snapshot(Vector(critique(Critique.State.Open)))
    val back = answer(
      edits = Vector(
        replace(anchor = "Tin reached", passage = "Tin, a metal, reached"),
        replace(anchor = "Mines [[zq2019_tin]]", passage = "Mines, plainly the finest metal of all [[zq2019_tin]]")
      ),
      applied = Vector("R1")
    )
    assert(ReviewFix.checked(back, shown, withFixed, open, unchanged, rule, RunSteps.Round.More).isLeft)
    val last = fixed(ReviewFix.checked(back, shown, withFixed, open, unchanged, rule, RunSteps.Round.Last))
    assert(!Typed.raw(last.body).contains("finest"))
    assertEquals(last.applied, Vector(Ledger.Finding.Id("R1")))

  test("the fixer's turns grow with the findings that may need a lookup, never past the cap"):
    val settings = ReviewArticle.Settings(
      maxRounds = ReviewPanel.Count(3),
      roundsCap = ReviewPanel.Count(5),
      articleChars = ReviewPanel.Count(60000),
      fixerMaxTokens = ToolLoop.MaxTokens(16000),
      fixerTurnsPerFinding = ReviewPanel.Count(1),
      fixerTurnsCap = ReviewPanel.Count(4),
      recheckTurns = ReviewPanel.Count(6),
      spotChecks = ReviewPanel.Count(3),
      ledgerClosedLines = ReviewPanel.Count(60),
      finalPanel = ReviewArticle.FinalPanel.Clear,
      critiquePairs = ReviewPanel.Count(40),
      critiqueReasoned = ReviewPanel.Count(40),
      minRatio = ReviewPanel.MinRatio(0.9),
      reasonChars = ReviewPanel.Count(500),
      backlogChars = Ledger.Backlog.Chars(1500),
      steps = ModelStep.Limits(
        ToolLoop.Iteration(3),
        ToolLoop.MaxTokens(1024),
        ModelStep.Retries(1),
        ModelStep.Chars(60000),
        ModelStep.Retry(ModelStep.Chars(60000), ModelStep.Points(20))
      ),
      limit = Duration.ofSeconds(30)
    )
    assertEquals(ReviewFix.turns(ReviewPanel.Count(2), merged(Vector(define)), settings), ReviewPanel.Count(3))
    assertEquals(
      ReviewFix.turns(ReviewPanel.Count(2), merged(Vector(define, date, missing)), settings),
      ReviewPanel.Count(4)
    )
    assertEquals(ReviewFix.turns(ReviewPanel.Count(6), merged(Vector(define)), settings), ReviewPanel.Count(6))
