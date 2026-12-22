package com.histmersion
package domain.research.workflows

import domain.automation.agents.RunSteps
import domain.library.Citekey
import domain.library.citations.Edge
import domain.research.articles.review.Ledger
import domain.research.articles.{Article, Coverage, Critique, Draft, Slug}
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class ReviewPanelSuite extends FunSuite:
  private object Typed extends Newtype[String, Pure]:
    def of(text: String): T = carry(text)

  private def text(value: String): ReviewPanel.Text = ReviewPanel.Text.lift.carried(Typed.of(value))
  private def body(value: String): Article.Body = Article.Body.lift.carried(Typed.of(value))

  private val tin = Citekey("zq2019_tin")
  private val isotopes = Citekey("zq2024_isotopes")

  private val records = new ReviewPanel.Records:
    def record(citekey: Citekey): Option[ReviewPanel.Record] =
      if citekey == tin then
        Some(
          ReviewPanel.Record(
            tin,
            text("The Uluburun ship carried ten tons of copper and one ton of tin. Its cargo dates to about 1320 BCE.")
          )
        )
      else if citekey == isotopes then
        Some(ReviewPanel.Record(isotopes, text("We show that the tin of the Uluburun cargo came from Central Asia.")))
      else None

  private val rule = ReviewPanel.Rule(records, ReviewPanel.MinRatio(0.9), ReviewPanel.Count(500))

  private val article = body(
    "Tin reached the Aegean by sea [[zq2019_tin]].\n\n" +
      "The tin came from Anatolia [[zq2019_tin]].\n\n## Disagreements\n\nNone [[zq2019_tin]].\n\n## Open questions\n\nMines [[zq2019_tin]]."
  )

  private def prior(asked: Vector[Ledger.Finding] = Vector.empty): ReviewPanel.Prior = ReviewPanel.Prior(asked, article)

  private def finding(
      severity: String,
      kind: String = "date",
      quote: String = "",
      evidence: Vector[ReviewPanel.Evidence] = Vector.empty,
      pair: Option[String] = None
  ): ReviewPanel.Finding =
    ReviewPanel.Finding(
      severity = text(severity),
      kind = text(kind),
      where = text("Intro"),
      quote = text(quote),
      problem = text("a problem"),
      fix = text("fix it"),
      evidence = evidence,
      pair = pair.map(text)
    )

  private def evidence(citekey: String, quote: String): ReviewPanel.Evidence =
    ReviewPanel.Evidence(citekey = text(citekey), offset = None, quote = text(quote))

  private def spot(claim: String, recordQuote: String): ReviewPanel.SpotCheck =
    ReviewPanel.SpotCheck(
      citekey = text("zq2019_tin"),
      claim = text(claim),
      verdict = text("attributable"),
      recordQuote = text(recordQuote)
    )

  private def rules(
      findings: Vector[ReviewPanel.Finding],
      verdict: String,
      spots: Vector[ReviewPanel.SpotCheck] = Vector.empty
  ): ReviewPanel.Rules =
    ReviewPanel.Rules(
      verdict = text(verdict),
      findings = findings,
      filter = text("none"),
      uncitedRelevant = Vector.empty,
      statusesSilent = Vector.empty,
      spotChecks = spots,
      checks = Vector.empty
    )

  private def skeptic(
      findings: Vector[ReviewPanel.Finding],
      verdict: String,
      notMaterial: Vector[ReviewPanel.NotMaterial] = Vector.empty,
      proposals: Vector[ReviewPanel.Proposal] = Vector.empty
  ): ReviewPanel.Skeptic =
    ReviewPanel.Skeptic(
      verdict = text(verdict),
      findings = findings,
      proposals = proposals,
      claimsChecked = ReviewPanel.Count(3),
      checks = Vector.empty,
      notMaterial = notMaterial
    )

  private val noSpots = ReviewPanel.Spots(ReviewPanel.Count(0), Vector.empty)
  private val noCritiques =
    ReviewPanel.Critiques(pairs = Vector.empty, shown = Vector.empty, full = ReviewPanel.Full.Full)

  private def critiques(pair: Critique, shown: Boolean): ReviewPanel.Critiques =
    ReviewPanel.Critiques(
      pairs = Vector(pair),
      shown = if shown then Vector(pair) else Vector.empty,
      full = ReviewPanel.Full.Full
    )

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

  private def pair(src: Citekey, dst: Citekey): Ledger.Pair = Ledger.Pair(src = src, dst = dst)

  private def report(answer: Either[RunSteps.Feedback, ReviewArticle.Report]): ReviewArticle.Report =
    answer.fold(feedback => fail(s"sent back: $feedback"), identity)

  private def ruled(answer: ReviewPanel.Rules, round: RunSteps.Round) =
    ReviewPanel.rules(answer, round, prior(), noSpots, noCritiques, rule)

  test(
    "evidence is kept only when its quote is in the record, OCR slips allowed; a stated MAJOR needs a major finding"
  ):
    val evidenced = finding(
      severity = "minor",
      evidence = Vector(
        evidence(citekey = "[[zq2019_tin]]", quote = "The Uluburun shlp carried ten tons of copper"),
        evidence(citekey = "zq2019_tin", quote = "the tin came from Cornwall by the sea route")
      )
    )
    val accepted = report(ruled(rules(Vector(evidenced), "MINOR"), RunSteps.Round.More))
    assertEquals(accepted.findings.map(_.evidence.map(_.citekey)), Vector(Vector(tin)))
    assertEquals(accepted.findings.map(_.id), Vector(Ledger.Finding.Id("R1")))
    assert(ruled(rules(Vector(evidenced), "MAJOR"), RunSteps.Round.More).isLeft)
    assertEquals(
      report(ruled(rules(Vector(evidenced), "MAJOR"), RunSteps.Round.Last)).verdict,
      ReviewArticle.Verdict.Minor
    )
    assertEquals(
      report(ruled(rules(Vector(evidenced), "PASS"), RunSteps.Round.More)).verdict,
      ReviewArticle.Verdict.Minor
    )

  test("spot-checks are held to the required number of verified sources, sent back until the last round"):
    val spots = ReviewPanel.Spots(ReviewPanel.spotsRequired(ReviewPanel.Count(3), Vector(tin)), Vector(tin))
    val wrong = spot(claim = "reached the Aegean by sea", recordQuote = "not in the record at all, nowhere")
    val right = spot(claim = "reached the Aegean by sea", recordQuote = "one ton of tin")
    def checked(said: ReviewPanel.SpotCheck, round: RunSteps.Round) =
      ReviewPanel.rules(rules(Vector.empty, "PASS", Vector(said)), round, prior(), spots, noCritiques, rule)
    assert(checked(wrong, RunSteps.Round.More).isLeft)
    assertEquals(report(checked(wrong, RunSteps.Round.Last)).spotChecks, Vector.empty)
    assertEquals(report(checked(right, RunSteps.Round.More)).spotChecks.map(_.citekey), Vector(tin))

  test("the cold reader's empty slots are MAJOR and a long term count is a minor count finding"):
    val answer = ReviewPanel.ColdReader(
      verdict = text("MAJOR"),
      explainBack = text("It asks how tin reached the Aegean."),
      emptySlots = Vector(text("Disagreements:"), text("none")),
      findings = Vector.empty,
      termsUndefined = ReviewPanel.Count(9),
      opaqueSentences = ReviewPanel.Count(0),
      lostAt = None,
      checks = Vector.empty
    )
    val read = report(ReviewPanel.coldReader(answer, RunSteps.Round.More, prior(), rule))
    assertEquals(
      read.findings.map(found => (found.id, found.severity)),
      Vector(Ledger.Finding.Id("C1") -> Ledger.Severity.Major, Ledger.Finding.Id("C2") -> Ledger.Severity.Minor)
    )
    assertEquals(read.verdict, ReviewArticle.Verdict.Major)
    val unexplained = answer.modify(_.explainBack).setTo(text(" "))
    assert(ReviewPanel.coldReader(unexplained, RunSteps.Round.More, prior(), rule).isLeft)
    val oddSlot = answer.modify(_.emptySlots).setTo(Vector(text("plot")))
    assert(ReviewPanel.coldReader(oddSlot, RunSteps.Round.More, prior(), rule).isLeft)

  test("a missing-critique MAJOR stands only on an open pair whose claim the article states unqualified"):
    val open = critiques(critique(Critique.State.Open), shown = true)
    val missing = finding(
      severity = "major",
      kind = "missing-critique",
      quote = "The tin came from Anatolia",
      pair = Some("zq2024_isotopes>zq2019_tin")
    )
    val stands =
      report(ReviewPanel.skeptic(skeptic(Vector(missing), "MAJOR"), RunSteps.Round.More, prior(), open, rule))
    assertEquals(stands.findings.map(_.severity), Vector(Ledger.Severity.Major))
    val hedged = ReviewPanel.Prior(Vector.empty, body("The tin may have come from Anatolia [[zq2019_tin]]."))
    val hedging = missing.modify(_.quote).setTo(text("tin may have come from Anatolia"))
    val qualified =
      report(ReviewPanel.skeptic(skeptic(Vector(hedging), "MAJOR"), RunSteps.Round.More, hedged, open, rule))
    assertEquals(qualified.findings.map(_.severity), Vector(Ledger.Severity.Minor))
    val addressed = critiques(critique(Critique.State.Addressed), shown = false)
    val answered =
      report(ReviewPanel.skeptic(skeptic(Vector(missing), "MAJOR"), RunSteps.Round.Last, prior(), addressed, rule))
    assertEquals(answered.findings.map(_.severity), Vector(Ledger.Severity.Minor))
    val unnamed = skeptic(Vector(missing.modify(_.pair).setTo(None)), "MAJOR")
    assert(ReviewPanel.skeptic(unnamed, RunSteps.Round.More, prior(), open, rule).isLeft)

  test("every open pair shown is ruled on: a not-material ruling becomes an aside, an unruled pair is sent back"):
    val open = critiques(critique(Critique.State.Open), shown = true)
    assert(ReviewPanel.skeptic(skeptic(Vector.empty, "PASS"), RunSteps.Round.More, prior(), open, rule).isLeft)
    val ruling = ReviewPanel.NotMaterial(
      pair = text("zq2019_tin>zq2024_isotopes"),
      reason = text("the article cites it for the date only")
    )
    val answer = skeptic(Vector.empty, "PASS", Vector(ruling))
    val asides = report(ReviewPanel.skeptic(answer, RunSteps.Round.More, prior(), open, rule))
    assertEquals(asides.notMaterial.map(_.pair), Vector(pair(src = isotopes, dst = tin)))

  test("a skeptic's proposal is kept only with a known citekey and a quote from its record"):
    def proposal(quote: String) = ReviewPanel.Proposal(
      kind = text("edge"),
      citekey = text("zq2024_isotopes"),
      status = None,
      edgeKind = Some(text("refutes")),
      target = Some(text("zq2019_tin")),
      evidence = text("the newer study reassigns the tin"),
      quote = text(quote)
    )
    val answer = skeptic(
      Vector.empty,
      "PASS",
      proposals = Vector(
        proposal("the tin of the Uluburun cargo came from Central Asia"),
        proposal("an invented sentence of no record")
      )
    )
    val short = noCritiques.modify(_.full).setTo(ReviewPanel.Full.Short)
    assertEquals(report(ReviewPanel.skeptic(answer, RunSteps.Round.More, prior(), short, rule)).proposals.size, 1)

  test(
    "checks of earlier findings quote the current article, and a fixed missing critique whose pair still bears stays open"
  ):
    val asked = Ledger.Finding(
      id = Ledger.Finding.Id("S1"),
      reviewer = Ledger.Reviewer.Skeptic,
      severity = Ledger.Severity.Major,
      kind = Ledger.Finding.Kind("missing-critique"),
      where = Ledger.Finding.Where("Intro"),
      quote = Ledger.Finding.Quote("The tin came from Anatolia"),
      issue = Ledger.Finding.Issue("the critique is missing"),
      fix = Ledger.Finding.Fix("cite it"),
      evidence = Vector.empty,
      escalated = Ledger.Escalated.Regular,
      pair = Some(pair(src = isotopes, dst = tin))
    )
    def check(quote: String, fixed: Ledger.Check.Fixed, note: String) =
      ReviewPanel.Check(id = text("S1"), fixed = fixed, quote = text(quote), note = text(note))
    val short = noCritiques.modify(_.full).setTo(ReviewPanel.Full.Short)
    def answered(said: Vector[ReviewPanel.Check]) =
      ReviewPanel.skeptic(
        skeptic(Vector.empty, "PASS").modify(_.checks).setTo(said),
        RunSteps.Round.More,
        prior(Vector(asked)),
        short,
        rule
      )
    assert(
      answered(Vector(check(quote = "words not there at all", fixed = Ledger.Check.Fixed.Fixed, note = ""))).isLeft
    )
    assert(
      answered(
        Vector(check(quote = "The tin came from Anatolia", fixed = Ledger.Check.Fixed.Unfixed, note = ""))
      ).isLeft
    )
    assert(answered(Vector.empty).isLeft)
    val fixed = report(
      answered(Vector(check(quote = "The tin came from Anatolia", fixed = Ledger.Check.Fixed.Fixed, note = "")))
    )
    assertEquals(
      ReviewPanel.heldPairs(fixed.checks, Vector(asked), Vector(critique(Critique.State.Open))).map(_.fixed),
      Vector(Ledger.Check.Fixed.Unfixed)
    )
    assertEquals(
      ReviewPanel.heldPairs(fixed.checks, Vector(asked), Vector(critique(Critique.State.Addressed))).map(_.fixed),
      Vector(Ledger.Check.Fixed.Fixed)
    )

  test("one missing-critique finding per pair: the skeptic's is kept, and one an open skeptic entry holds is dropped"):
    def missing(reviewer: Ledger.Reviewer, id: Ledger.Finding.Id) = Ledger.Finding(
      id = id,
      reviewer = reviewer,
      severity = Ledger.Severity.Major,
      kind = Ledger.Finding.Kind("missing-critique"),
      where = Ledger.Finding.Where("Intro"),
      quote = Ledger.Finding.Quote(""),
      issue = Ledger.Finding.Issue("the critique is missing"),
      fix = Ledger.Finding.Fix("cite it"),
      evidence = Vector.empty,
      escalated = Ledger.Escalated.Regular,
      pair = Some(pair(src = isotopes, dst = tin))
    )
    val rules = missing(Ledger.Reviewer.Rules, Ledger.Finding.Id("R1"))
    val skeptical =
      missing(Ledger.Reviewer.Skeptic, Ledger.Finding.Id("S1"))
        .modify(_.pair)
        .setTo(Some(pair(src = tin, dst = isotopes)))
    assertEquals(
      ReviewPanel.onePerPair(Vector(rules, skeptical), Vector.empty).map(_.id),
      Vector(Ledger.Finding.Id("S1"))
    )
    assertEquals(ReviewPanel.onePerPair(Vector(rules), Vector(pair(src = tin, dst = isotopes))), Vector.empty)
    assertEquals(ReviewPanel.onePerPair(Vector(rules), Vector.empty), Vector(rules))

  test("a verification pass's MAJOR outside the edited passages is recorded minor unless factual with evidence"):
    val recheck = ReviewPanel.Recheck(
      checks = Vector.empty,
      findings = Vector(
        finding(severity = "major", kind = "term", quote = "Tin reached the Aegean by sea"),
        finding(severity = "major", kind = "term", quote = "The tin came from Anatolia"),
        finding(
          severity = "major",
          kind = "date",
          quote = "The tin came from Anatolia",
          evidence = Vector(evidence(citekey = "zq2019_tin", quote = "Its cargo dates to about 1320 BCE."))
        )
      ),
      lessons = Vector(text(" cite the critic beside the claim "), text(""))
    )
    val checked = ReviewPanel
      .recheck(
        Ledger.Reviewer.Rules,
        recheck,
        RunSteps.Round.More,
        prior(),
        body("Tin reached the Aegean by sea [[zq2019_tin]]."),
        Vector.empty,
        rule
      )
      .fold(feedback => fail(s"sent back: $feedback"), identity)
    assertEquals(
      checked.findings.map(_.severity),
      Vector(Ledger.Severity.Major, Ledger.Severity.Minor, Ledger.Severity.Major)
    )
    assertEquals(checked.lessons, Vector(Ledger.Lesson.Text("cite the critic beside the claim")))

  test("the mechanical findings: the draft's flaws, missing and duplicated sections and the coverage drift, numbered"):
    val filtered = ReviewArticle.Snapshot.Filtered(
      filter = Article.Filter(
        query = Some(Article.Filter.Query("tin")),
        topics = Vector.empty,
        tags = Vector.empty,
        status = Vector.empty,
        places = Vector.empty,
        authors = Vector.empty,
        from = None,
        to = None,
        extraQueries = Vector.empty
      ),
      line = ReviewArticle.Snapshot.Line("\"tin\""),
      total = Coverage.Count(2),
      checked = Coverage.Count(2),
      cited = Vector.empty,
      notUsed = Vector.empty,
      citedOutside = Vector.empty,
      statuses = Vector.empty,
      edges = Vector.empty,
      searches = Vector.empty,
      reasons = Vector.empty,
      drift = Vector(Coverage.Drift(Coverage.Drift.Kind.Unplaced, Vector(Article.Target("zq2024_isotopes")))),
      leads = Vector.empty,
      critiques = Vector.empty
    )
    val found = ReviewPanel.mechanical(
      Article.Kind.Word("concept"),
      body("Text [[zq2019_tin]].\n\n## Notes\n\nA.\n\n## Notes\n\nB [[zq2019_tin]]."),
      ReviewPanel.Sections.Generated,
      Vector(Draft.Issue.plain(Draft.Flaw.Uncited(Draft.Prose("A."))), Draft.Issue.plain(Draft.Flaw.Escaped)),
      Vector.empty,
      Vector(filtered)
    )
    assertEquals(
      found.map(_.id),
      Vector(
        Ledger.Finding.Id("M1"),
        Ledger.Finding.Id("M2"),
        Ledger.Finding.Id("M3"),
        Ledger.Finding.Id("M4"),
        Ledger.Finding.Id("M5"),
        Ledger.Finding.Id("M6")
      )
    )
    assertEquals(
      found.map(_.severity),
      Vector(
        Ledger.Severity.Major,
        Ledger.Severity.Major,
        Ledger.Severity.Major,
        Ledger.Severity.Major,
        Ledger.Severity.Minor,
        Ledger.Severity.Major
      )
    )
    assertEquals(found.lastOption.map(_.kind), Some(Ledger.Finding.Kind("coverage")))

  test("a pass keeps one finding per where and problem across reviewers, joining their evidence"):
    val held = Ledger.Evidence(
      citekey = tin,
      offset = None,
      quote = Ledger.Evidence.Quote("one ton of tin"),
      ratio = Ledger.Evidence.Ratio(1.0)
    )
    val base = Ledger.Finding(
      id = Ledger.Finding.Id("R1"),
      reviewer = Ledger.Reviewer.Rules,
      severity = Ledger.Severity.Minor,
      kind = Ledger.Finding.Kind("date"),
      where = Ledger.Finding.Where("Intro"),
      quote = Ledger.Finding.Quote(""),
      issue = Ledger.Finding.Issue("The date is unsupported"),
      fix = Ledger.Finding.Fix("fix"),
      evidence = Vector.empty,
      escalated = Ledger.Escalated.Regular,
      pair = None
    )
    def reported(reviewer: Ledger.Reviewer, found: Ledger.Finding) = ReviewArticle.Report(
      reviewer = reviewer,
      verdict = ReviewArticle.Verdict.Minor,
      findings = Vector(found),
      explainBack = None,
      emptySlots = Vector.empty,
      proposals = Vector.empty,
      checks = Vector.empty,
      spotChecks = Vector.empty,
      notMaterial = Vector.empty
    )
    val skeptical = base
      .modify(_.reviewer)
      .setTo(Ledger.Reviewer.Skeptic)
      .modify(_.id)
      .setTo(Ledger.Finding.Id("S1"))
      .modify(_.issue)
      .setTo(Ledger.Finding.Issue("the  date is unsupported"))
      .modify(_.evidence)
      .setTo(Vector(held))
    val pass = ReviewPanel.pass(
      Vector.empty,
      Vector(reported(Ledger.Reviewer.Skeptic, skeptical), reported(Ledger.Reviewer.Rules, base)),
      Ledger(Slug("zq-tin"), Vector.empty, Vector.empty, None),
      Vector.empty
    )
    assertEquals(
      pass.findings.map(found => (found.id, found.evidence)),
      Vector(Ledger.Finding.Id("R1") -> Vector(held))
    )

  test("#1840: a rules report kept with fewer verified spot-checks than required warns on the run"):
    def rules(spots: Vector[ReviewArticle.SpotCheck]) = ReviewArticle.Report(
      reviewer = Ledger.Reviewer.Rules,
      verdict = ReviewArticle.Verdict.Pass,
      findings = Vector.empty,
      explainBack = None,
      emptySlots = Vector.empty,
      proposals = Vector.empty,
      checks = Vector.empty,
      spotChecks = spots,
      notMaterial = Vector.empty
    )
    val spot = ReviewArticle.SpotCheck(
      citekey = Citekey("zq2019_tin"),
      claim = ReviewArticle.SpotCheck.Claim("reached the Aegean by sea"),
      verdict = ReviewArticle.SpotCheck.Verdict("attributable"),
      recordQuote = Ledger.Evidence.Quote("carried tin"),
      ratio = Ledger.Evidence.Ratio(1.0),
      tool = ReviewArticle.SpotCheck.Tool("get_source")
    )
    val one = ReviewPanel.Spots(ReviewPanel.Count(1), Vector(Citekey("zq2019_tin")))
    assertEquals(
      ReviewPanel.unverified(Vector(rules(Vector.empty)), one),
      Some(
        ReviewArticle.Line("rules: unverified — spot-checks: 0 of the 1 required were verified on different sources")
      )
    )
    assertEquals(ReviewPanel.unverified(Vector(rules(Vector(spot))), one), None)
    assertEquals(ReviewPanel.unverified(Vector(rules(Vector.empty)), noSpots), None)
    assertEquals(ReviewPanel.unverified(Vector.empty, one), None)
