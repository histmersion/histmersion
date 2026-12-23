package com.histmersion
package domain.library.workflows

import domain.automation.agents.RunSteps
import domain.kernel.time.{Period, Year}
import domain.library.findings.Finding
import domain.library.sources.Body
import domain.library.sources.Source
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class EnrichmentCheckSuite extends FunSuite:
  private object Words extends Newtype[String, Pure]:
    def feedback(value: String): RunSteps.Feedback = RunSteps.Feedback.lift.carried(carry(value))
    def location(index: Int): EnrichmentCheck.Text =
      EnrichmentCheck.Text.lift.carried(carry(s"finding $index (Tin came from Cornwall.)"))

  private val maximum = EnrichmentCheck.MaximumYear(1_000_000L)
  private def dated(
      value: EnrichmentCheck.StatedYear.Number,
      unit: EnrichmentCheck.Text
  ): EnrichmentCheck.StatedPeriod =
    val year = EnrichmentCheck.StatedYear(value, unit)
    EnrichmentCheck.StatedPeriod(start = year, end = year, name = None)
  private val raw = EnrichmentCheck.Classification(
    Source.Summary("  A summary of the synthetic evidence.  "),
    Vector(Source.Topic(" evidence "), Source.Topic("evidence")),
    Vector.empty,
    Vector(Source.Tag("Synthetic Evidence"), Source.Tag("synthetic-evidence")),
    None,
    status = EnrichmentCheck.Text(" current "),
    statusEvidence = EnrichmentCheck.Text("The source supplies the evidence")
  )
  private val window = Enrichment.Window(
    Enrichment.Window.Index(1),
    None,
    Body.Text("The settlement was inhabited in the eleventh century. A coin was minted in 79 CE.")
  )
  private val proposed = EnrichmentCheck.Proposal(
    claim = Finding.Claim("The settlement was inhabited"),
    quote = Enrichment.Quote("The settlement was inhabited in the eleventh century."),
    place = None,
    placeKind = None,
    start = None,
    end = None,
    periodName = None,
    tags = Vector.empty,
    confidence = EnrichmentCheck.Text("high")
  )
  private val guards = EnrichmentCheck.Guards(
    EnrichmentCheck.Share(1.0),
    EnrichmentCheck.Gap(500L),
    Vector(EnrichmentCheck.Text("this date"))
  )
  private val places = new EnrichmentCheck.Places:
    def resolves(
        place: Finding.Region,
        kind: Option[EnrichmentCheck.Text],
        period: Option[Period]
    ): EnrichmentCheck.Located = EnrichmentCheck.Located.No

  private def check(
      answer: EnrichmentCheck.Findings,
      round: RunSteps.Round
  ): Either[RunSteps.Feedback, EnrichmentCheck.Checked[EnrichmentCheck.VerifiedFindings]] =
    EnrichmentCheck.findings(
      answer,
      window,
      Enrichment.Minimum(1.0),
      maximum,
      within = None,
      Set.empty,
      guards,
      places,
      round
    )

  test("bad quotes and confidence retry, then drop only refused findings on the final round"):
    val bad = proposed
      .modify(_.quote)
      .setTo(Enrichment.Quote("An invented sentence absent from the source."))
      .modify(_.confidence)
      .setTo(EnrichmentCheck.Text("certain"))
    val answer = EnrichmentCheck.Findings(Vector(proposed, bad))
    assert(check(answer, RunSteps.Round.More).isLeft)
    val last = check(answer, RunSteps.Round.Last).fold(error => fail(error.toString), identity)
    assertEquals(last.value.findings.map(_.claim), Vector(proposed.claim))
    assertEquals(last.value.proposed, EnrichmentCheck.Count(2))
    assertEquals(last.value.quoteFailed, EnrichmentCheck.Count(1))
    assertEquals(last.warnings.size, 2)

  test("quote rejections retain each finding's location and measured match for retry and storage"):
    val bad = proposed
      .modify(_.claim)
      .setTo(Finding.Claim("Tin came from Cornwall."))
      .modify(_.quote)
      .setTo(Enrichment.Quote("Cornish tin was shipped east by Phoenician traders every summer."))
    val source = window
      .modify(_.text)
      .setTo(
        Body.Text(
          "Tin was essential for bronze. The Uluburun ship carried ten tons of copper and one ton of tin.\nIts cargo dates to about 1320 BCE."
        )
      )
    val rejected = EnrichmentCheck
      .checkedFindings(
        EnrichmentCheck.Findings(Vector(bad, bad)),
        source,
        Enrichment.Minimum(0.9),
        maximum,
        None,
        Set.empty,
        guards,
        places,
        RunSteps.Round.More
      )
      .swap
      .toOption
      .getOrElse(fail("the invented quotes must be refused"))
    val expected = Vector(1, 2).map(index =>
      s"finding $index (Tin came from Cornwall.): the quote is not in the text (best match 0.20) — copy it exactly"
    )
    assertEquals(rejected.feedback, Words.feedback(expected.mkString("\n")))
    val problems = rejected.problems.getOrElse(fail("missing structured quote problems"))
    assertEquals(
      problems.toVector,
      Vector(1, 2).map(index =>
        EnrichmentCheck.Refused.QuoteNotInWindow(
          Words.location(index),
          Enrichment.Ratio(0.2)
        )
      )
    )
    val mixed = bad.modify(_.confidence).setTo(EnrichmentCheck.Text("certain"))
    val incomplete = EnrichmentCheck
      .checkedFindings(
        EnrichmentCheck.Findings(Vector(mixed)),
        source,
        Enrichment.Minimum(0.9),
        maximum,
        None,
        Set.empty,
        guards,
        places,
        RunSteps.Round.More
      )
      .swap
      .toOption
      .getOrElse(fail("mixed validation must retry"))
    assertEquals(incomplete.problems, None)
    assertEquals(
      incomplete.feedback,
      Words.feedback(expected.head + "; state confidence as high, medium, low or contested")
    )

  test("existing normalized claims and repeated quotations are removed before a patch is built"):
    val other = proposed.modify(_.claim).setTo(Finding.Claim("Another description of the same evidence"))
    val duplicate = check(EnrichmentCheck.Findings(Vector(proposed, other)), RunSteps.Round.More)
      .fold(error => fail(error.toString), identity)
    assertEquals(duplicate.value.findings.map(_.claim), Vector(proposed.claim))
    val stored = EnrichmentCheck
      .findings(
        EnrichmentCheck.Findings(Vector(proposed)),
        window,
        Enrichment.Minimum(1.0),
        maximum,
        within = None,
        Set(Finding.Claim("THE settlement was inhabited")),
        guards,
        places,
        RunSteps.Round.More
      )
      .fold(error => fail(error.toString), identity)
    assertEquals(stored.value.findings, Vector.empty)

  test("century, pointer and placement guards retry but retain verified findings with warnings on the final round"):
    val year = EnrichmentCheck.StatedYear(EnrichmentCheck.StatedYear.Number(11L), EnrichmentCheck.Text("CE"))
    val answer = proposed
      .modify(_.claim)
      .setTo(Finding.Claim("This date describes the settlement"))
      .modify(_.start)
      .setTo(Some(year))
      .modify(_.end)
      .setTo(Some(year))
      .modify(_.place)
      .setTo(Some(Finding.Region("Unknown place")))
    assert(check(EnrichmentCheck.Findings(Vector(answer)), RunSteps.Round.More).isLeft)
    val last =
      check(EnrichmentCheck.Findings(Vector(answer)), RunSteps.Round.Last).fold(error => fail(error.toString), identity)
    assertEquals(last.value.findings.size, 1)
    assertEquals(last.warnings.size, 3)

  test("a year explicitly stated with its era is retained even outside the source's own period"):
    val year = EnrichmentCheck.StatedYear(EnrichmentCheck.StatedYear.Number(79L), EnrichmentCheck.Text("CE"))
    val answer = proposed
      .modify(_.claim)
      .setTo(Finding.Claim("A coin was minted in 79 CE"))
      .modify(_.quote)
      .setTo(Enrichment.Quote("A coin was minted in 79 CE."))
      .modify(_.start)
      .setTo(Some(year))
      .modify(_.end)
      .setTo(Some(year))
    val within = Period.from(start = Year(1001L), end = Year(1100L)).getOrElse(fail("period"))
    val found = EnrichmentCheck
      .findings(
        EnrichmentCheck.Findings(Vector(answer)),
        window,
        Enrichment.Minimum(1.0),
        maximum,
        Some(within),
        Set.empty,
        guards,
        places,
        RunSteps.Round.More
      )
      .fold(error => fail(error.toString), identity)
    assertEquals(found.value.findings.size, 1)

  test("stated years use historical BCE and CE, calibrated BP crosses year zero, and raw BP is refused"):
    val calibrated =
      EnrichmentCheck.period(dated(EnrichmentCheck.StatedYear.Number(1950L), EnrichmentCheck.Text("calBP")), maximum)
    assertEquals(calibrated.toOption, Period.from(start = Year(-1L), end = Year(-1L)).toOption)
    val bce =
      EnrichmentCheck.period(dated(EnrichmentCheck.StatedYear.Number(3300L), EnrichmentCheck.Text("BCE")), maximum)
    assertEquals(bce.toOption, Period.from(start = Year(-3300L), end = Year(-3300L)).toOption)
    assert(
      EnrichmentCheck
        .period(dated(EnrichmentCheck.StatedYear.Number(4000L), EnrichmentCheck.Text("BP")), maximum)
        .isLeft
    )
    assert(
      EnrichmentCheck.period(dated(EnrichmentCheck.StatedYear.Number(0L), EnrichmentCheck.Text("CE")), maximum).isLeft
    )
    assert(
      EnrichmentCheck
        .period(dated(EnrichmentCheck.StatedYear.Number(Long.MaxValue), EnrichmentCheck.Text("calBP")), maximum)
        .isLeft
    )

  test("classification trims, merges vocabulary and canonicalizes duplicate tags"):
    val checked =
      EnrichmentCheck.classification(raw, maximum, RunSteps.Round.More).fold(error => fail(error.toString), identity)
    assertEquals(checked.value.summary, Source.Summary("A summary of the synthetic evidence."))
    assertEquals(checked.value.topics, Vector(Source.Topic("evidence")))
    assertEquals(checked.value.tags, Vector(Source.Tag("synthetic_evidence")))
    assertEquals(checked.value.status, Source.Status.Current)
    assertEquals(checked.warnings, Vector.empty)

  test("period and evidence problems retry, then salvage; missing summaries and unknown status remain fatal"):
    val answer = raw
      .modify(_.period)
      .setTo(Some(dated(EnrichmentCheck.StatedYear.Number(4000L), EnrichmentCheck.Text("BP"))))
      .modify(_.statusEvidence)
      .setTo(EnrichmentCheck.Text(" "))
    assert(EnrichmentCheck.classification(answer, maximum, RunSteps.Round.More).isLeft)
    val last =
      EnrichmentCheck.classification(answer, maximum, RunSteps.Round.Last).fold(error => fail(error.toString), identity)
    assertEquals(last.value.period, None)
    assertEquals(last.warnings.size, 2)
    assert(
      EnrichmentCheck
        .classification(raw.modify(_.summary).setTo(Source.Summary(" ")), maximum, RunSteps.Round.Last)
        .isLeft
    )
    assert(
      EnrichmentCheck
        .classification(raw.modify(_.status).setTo(EnrichmentCheck.Text("invented")), maximum, RunSteps.Round.Last)
        .isLeft
    )

  test(
    "notes must contain prose and every source or article link must resolve, including links with headings and labels"
  ):
    val links = new EnrichmentCheck.Links:
      def known(target: EnrichmentCheck.Text): EnrichmentCheck.Known =
        if target == EnrichmentCheck.Text("zqsource2000_evidence") || target == EnrichmentCheck.Text(
            "synthetic-article"
          )
        then EnrichmentCheck.Known.Yes
        else EnrichmentCheck.Known.No
    val text = Source.Notes(" See [[zqsource2000_evidence#passage|the evidence]] and [[synthetic-article]]. ")
    assertEquals(
      EnrichmentCheck.notes(text, links),
      Right(Source.Notes("See [[zqsource2000_evidence#passage|the evidence]] and [[synthetic-article]]."))
    )
    assert(EnrichmentCheck.notes(Source.Notes(" "), links).isLeft)
    assert(EnrichmentCheck.notes(Source.Notes("See [[missing]]."), links).isLeft)
