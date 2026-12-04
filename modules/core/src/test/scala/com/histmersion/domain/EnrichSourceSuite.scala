package com.histmersion
package domain

import com.histmersion.domain.library.workflows.FindingGuards
import com.histmersion.domain.library.workflows.Frame
import com.histmersion.domain.library.workflows.StatedYear
import com.histmersion.domain.library.workflows.FindingProposal
import com.histmersion.domain.library.workflows.Classification
import com.histmersion.domain.library.workflows.StatedPeriod
import com.histmersion.domain.library.workflows.Findings
import com.histmersion.domain.library.workflows.Loaded
import com.histmersion.api.catalogue.geocode.KindHint
import com.histmersion.domain.library.workflows.VerifiedFindings
import com.histmersion.domain.library.workflows.EnrichmentTransformers.given
import com.histmersion.testsupport.CheckpointCodecs.given
import com.histmersion.domain.library.workflows.Notes
import com.histmersion.domain.library.workflows.Classified
import com.histmersion.util.json.RawJson

import com.histmersion.util.problem.Text.{sentence, sentences}
import com.histmersion.testsupport.ComparedByValue.given

import hearth.kindlings.optics.syntax.*

import com.histmersion.config.*
import com.histmersion.api.given
import com.histmersion.config.given

import com.histmersion.domain.EnrichSource.*
import com.histmersion.api.catalogue.{Geocode, Period}
import com.histmersion.api.checks.Lint
import com.histmersion.api.library.WorkRef
import com.histmersion.api.library.Source
import com.histmersion.api.library.Finding
import com.histmersion.domain.library.sources.LibraryTransformers.patchOut
import io.scalaland.chimney.dsl.*
import com.histmersion.domain.library.Confidence
import com.histmersion.api.catalogue.Year
import com.histmersion.domain.library.Citekey
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
@tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
@tolerated(LintRule.SilentCompare, "pending G53 (no comparison of unrelated types)")
class EnrichSourceSuite extends munit.FunSuite:

  /** No guard fires: every place resolves, no phrase, a gap no source reaches (#1424 has its own suite). */
  private val open = FindingGuards(
    FindingGuards.MinPlacedShare(0.0),
    FindingGuards.CenturyGapYears(1000000L),
    Nil,
    (_, _, _) => true
  )

  private val window = Frame(
    Frame.Index(1),
    Some(Frame.Heading("Results")),
    Frame.Text(
      "The Uluburun ship carried ten tons of copper and one ton of tin. Its cargo dates to about 1320 BCE."
    )
  )

  private def finding(
      quote: Proposal.Quote,
      conf: Confidence.Wire = Confidence.Wire("high"),
      start: Option[StatedYear] = None
  ) =
    FindingProposal(
      FindingProposal.Claim("The ship carried copper and tin."),
      quote,
      Some(FindingProposal.Place("Uluburun")),
      None,
      start,
      None,
      None,
      List(EnrichSource.Tag("Bronze Age")),
      conf
    )

  test("windows: paragraph-aligned, under the size, each under its heading"):
    val body = Body("# One\n\n" + ("a" * 400) + "\n\n" + ("b" * 400) + "\n\n# Two\n\n" + ("c" * 400))
    val ws = windows(body, EnrichSource.WindowChars(900), EnrichSource.MaxWindows(10))
    assert(ws.forall(_.text.value.length <= 900), ws.map(_.text.value.length))
    assertEquals(ws.head.heading, Some("One"))
    assertEquals(ws.last.heading, Some("Two"))
    assertEquals(ws.map(_.index), (1 to ws.size).toList)

  test("windows: more than the cap are spread evenly from first to last"):
    val body = Body((1 to 20).map(i => s"# H$i\n\n" + ("x" * 450)).mkString("\n\n"))
    val ws = windows(body, EnrichSource.WindowChars(500), EnrichSource.MaxWindows(4))
    assertEquals(ws.size, 4)
    assertEquals(ws.head.heading, Some("H1"))
    assertEquals(ws.last.heading, Some("H20"))

  test("classification: status vocabulary, summary, period converted in code"):
    val c = Classification(
      Classification.Summary("A summary."),
      List(EnrichSource.Topic("trade")),
      List(EnrichSource.Region("Anatolia")),
      List(EnrichSource.Tag("Bronze Age"), EnrichSource.Tag("tin trade")),
      Some(
        StatedPeriod(
          StatedYear(AgentVerify.ToSignedYearValue(1600), AgentVerify.YearUnit.Wire("BCE")),
          StatedYear(AgentVerify.ToSignedYearValue(1200), AgentVerify.YearUnit.Wire("BCE"))
        )
      ),
      library.Source.Status.Wire("current"),
      Classification.StatusEvidence("widely cited")
    )
    val (v, ws) = c
      .checkClassification(EnrichSource.CheckClassificationMaxAbsYear(3000000), last = EnrichSource.Last(false))
      .toOption
      .get
    assertEquals(v.period, Some(Period(Year(-1600), Year(-1200))))
    assertEquals(v.status, library.Source.Status.Current)
    assertEquals(v.tags, List("bronze_age", "tin_trade"))
    assertEquals(ws, Nil)

  test("classification: a bad status is rejected; a raw-BP period is retried, then dropped on the last attempt"):
    val bad = Classification(
      Classification.Summary("S"),
      Nil,
      Nil,
      Nil,
      None,
      library.Source.Status.Wire("debunk"),
      Classification.StatusEvidence("")
    )
    assert(
      bad
        .checkClassification(EnrichSource.CheckClassificationMaxAbsYear(3000000), last = EnrichSource.Last(true))
        .isLeft
    )
    val bp = Classification(
      Classification.Summary("S"),
      Nil,
      Nil,
      Nil,
      Some(
        StatedPeriod(
          StatedYear(AgentVerify.ToSignedYearValue(3270), AgentVerify.YearUnit.Wire("BP")),
          StatedYear(AgentVerify.ToSignedYearValue(3200), AgentVerify.YearUnit.Wire("BP"))
        )
      ),
      library.Source.Status.Wire("unassessed"),
      Classification.StatusEvidence("")
    )
    assert(
      bp.checkClassification(EnrichSource.CheckClassificationMaxAbsYear(3000000), last = EnrichSource.Last(false))
        .left
        .exists(
          _.exists(
            _.sentence == "period: 3270 BP is an uncalibrated radiocarbon age; it cannot be stored as a calendar year"
          )
        )
    )
    val mya = StatedPeriod(
      StatedYear(AgentVerify.ToSignedYearValue(3), AgentVerify.YearUnit.Wire("Ma")),
      StatedYear(AgentVerify.ToSignedYearValue(2), AgentVerify.YearUnit.Wire("Ma"))
    )
    assertEquals(
      mya.convert(AgentVerify.MaxAbsYear(3000000), None).left.map(_.sentences),
      Left(Vector("period: unknown year unit 'Ma' (one of: BCE, CE, calBP, BP)"))
    )
    val (v, ws) = bp
      .checkClassification(EnrichSource.CheckClassificationMaxAbsYear(3000000), last = EnrichSource.Last(true))
      .toOption
      .get
    assertEquals(v.period, None)
    assert(ws.exists(_.value.contains("period dropped")))

  test("findings: a quote that is not in the window sends the answer back; on the last attempt it is dropped"):
    val f = Findings(
      List(
        finding(Proposal.Quote("The Uluburun ship carried ten tons of copper and one ton of tin.")),
        finding(Proposal.Quote("The ship was built from Lebanese cedar in a Phoenician yard."))
      )
    )
    val first = f.checkFindings(
      window,
      MinRatio(0.9),
      EnrichSource.CheckFindingsMaxAbsYear(3000000),
      None,
      Set.empty,
      open,
      last = EnrichSource.Last(false)
    )
    assert(first.left.exists(ps => ps.size == 1 && ps.head.sentence.contains("quote is not in the text")), first)
    val (kept, warnings) = f
      .checkFindings(
        window,
        MinRatio(0.9),
        EnrichSource.CheckFindingsMaxAbsYear(3000000),
        None,
        Set.empty,
        open,
        last = EnrichSource.Last(true)
      )
      .toOption
      .get
    assertEquals(kept.findings.size, 1)
    assertEquals(kept.findings.head.ratio, 1.0)
    assert(warnings.exists(_.value.startsWith("dropped finding 2")))
    // #992: what the verifier checked travels with what it kept (agent compare's quote check)
    assertEquals((kept.proposed, kept.quoteFailed), (Some(2), Some(1)))

  test("findings: years converted, confidence checked, existing claims and repeated quotes skipped"):
    val q = Proposal.Quote("Its cargo dates to about 1320 BCE.")
    val f = Findings(
      List(
        finding(q, start = Some(StatedYear(AgentVerify.ToSignedYearValue(1320), AgentVerify.YearUnit.Wire("BCE")))),
        finding(q),
        finding(q, conf = Confidence.Wire("sure"))
      )
    )
    assert(
      f.checkFindings(
        window,
        MinRatio(0.9),
        EnrichSource.CheckFindingsMaxAbsYear(3000000),
        None,
        Set.empty,
        open,
        last = EnrichSource.Last(false)
      ).left
        .exists(_.exists(_.sentence.contains("confidence")))
    )
    val (kept, _) = f
      .checkFindings(
        window,
        MinRatio(0.9),
        EnrichSource.CheckFindingsMaxAbsYear(3000000),
        None,
        Set.empty,
        open,
        last = EnrichSource.Last(true)
      )
      .toOption
      .get
    assertEquals(kept.findings.map(_.start), List(Some(-1320L))) // the repeat is gone, the bad one dropped
    assertEquals(kept.findings.head.tags, List("bronze_age"))
    val (none, _) = f
      .checkFindings(
        window,
        MinRatio(0.9),
        EnrichSource.CheckFindingsMaxAbsYear(3000000),
        None,
        Set(Loaded.ExistingClaims("the ship carried copper and tin.")),
        open,
        last = EnrichSource.Last(true)
      )
      .toOption
      .get
    assertEquals(none.findings, Nil)

  test("findings outside the source's own period are kept with a warning"):
    val f = Findings(
      List(
        finding(
          Proposal.Quote("Its cargo dates to about 1320 BCE."),
          start = Some(StatedYear(AgentVerify.ToSignedYearValue(1320), AgentVerify.YearUnit.Wire("BCE")))
        )
      )
    )
    val (kept, ws) =
      f.checkFindings(
        window,
        MinRatio(0.9),
        EnrichSource.CheckFindingsMaxAbsYear(3000000),
        Some(Period(Year(-3000), Year(-2000))),
        Set.empty,
        open,
        last = EnrichSource.Last(false)
      ).toOption
        .get
    assertEquals(kept.findings.size, 1)
    assert(ws.exists(_.value.contains("outside")), ws)

  test("#981 findings: the model's place kind becomes a typed hint; a word it does not know is no hint"):
    val q = Proposal.Quote("The Uluburun ship carried ten tons of copper and one ton of tin.")
    def kind(k: Option[KindHint.Wire]) =
      Findings(List(finding(q).modify(_.placeKind).setTo(k)))
        .checkFindings(
          window,
          MinRatio(0.85),
          EnrichSource.CheckFindingsMaxAbsYear(3000000),
          None,
          Set.empty,
          open,
          last = EnrichSource.Last(false)
        )
        .toOption
        .get
        ._1
        .findings
        .head
        .placeKind
    assertEquals(kind(Some(KindHint.Wire("site"))), Some(KindHint.Site))
    assertEquals(kind(Some(KindHint.Wire("Water"))), Some(KindHint.Water))
    assertEquals(kind(Some(KindHint.Wire("unknown"))), None)
    assertEquals(kind(Some(KindHint.Wire("nebula"))), None)
    assertEquals(kind(None), None)

  test("#981 findings: a checkpoint written before placeKind existed still decodes (a paused run resumes)"):
    val old = """{"findings":[{"claim":"c","quote":"q","ratio":1.0,"place":"Albania","start":800,"end":900,""" +
      """"periodName":null,"tags":[],"confidence":"high"}]}"""
    val v = RawJson.decode[VerifiedFindings](old).fold(e => fail(e), identity)
    assertEquals(v.findings.head.place, Some("Albania"))
    assertEquals(v.findings.head.placeKind, None)
    assertEquals(v.findings.head.period, Some(Period(Year(800), Year(900))))

  test("notes: dangling links are rejected"):
    assert(Notes(Notes.Value("See [[zz2020_x]].")).checkNotes(Set("zz2020_x"), _ => false).isRight)
    assert(Notes(Notes.Value("See [[nope]].")).checkNotes(Set("zz2020_x"), _ => false).isLeft)
    assert(Notes(Notes.Value("  ")).checkNotes(_ => true, _ => true).isLeft)

  @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
  private val loaded = Loaded(
    Citekey("zz2020_x"),
    Loaded.Title("T"),
    Nil,
    Some(com.histmersion.Year(2020)),
    None,
    library.Source.Status.Wire("unassessed"),
    hasSummary = Loaded.HasSummary(false),
    hasNotes = Loaded.HasNotes(true),
    hasPeriod = Loaded.HasPeriod(false),
    None,
    List(EnrichSource.Topic("trade")),
    Nil,
    Nil,
    Some(library.Source.UpdatedAt("2026-01-01T00:00:00.000000Z")),
    Loaded.Head(""),
    Nil
  )
  private val classified = Classified(
    Classified.Summary("Summary."),
    List(EnrichSource.Topic("trade"), EnrichSource.Topic("metallurgy")),
    List(EnrichSource.Region("Anatolia")),
    List(EnrichSource.Tag("tin")),
    Some(Period(Year(-1600), Year(-1200))),
    None,
    library.Source.Status.Current,
    Classified.StatusEvidence("cited")
  )

  test("patch: fills only what is empty, merges lists, carries the read's updatedAt"):
    val (written, fields, proposal) = loaded.patch(
      classified,
      List(library.Source.Finding.Input(library.Source.Finding.Claim("c"))),
      Some(EnrichSource.PatchNotes("Notes [[zz2020_x]]."))
    )
    assertEquals(written.ifUpdatedAt, loaded.updatedAt)
    val p = written.transformInto[Source.Patch]
    assertEquals(p.summary, Some("Summary."))
    assertEquals(p.notes, None) // the source already has notes
    assertEquals(p.topics, Some(List("trade", "metallurgy")))
    assertEquals(p.period, Some(Period.Input(Year(-1600), Year(-1200))))
    assertEquals(p.metadata.flatMap(_.status), Some(Source.Status.Current))
    assertEquals(p.ifUpdatedAt, Some(Source.UpdatedAt("2026-01-01T00:00:00.000000Z")))
    assertEquals(p.findings.map(_.add.map(_.claim)), Some(List(Finding.Claim("c"))))
    assertEquals(proposal, None)
    assert(fields.contains("1 finding(s)") && !fields.contains("notes"), fields)
    // a tag the source already has is neither re-sent nor reported
    val (p2, fields2, _) = loaded.modify(_.tags).setTo(List(EnrichSource.Tag("tin"))).patch(classified, Nil, None)
    assertEquals(p2.tags, None)
    assert(!fields2.contains("tags"), fields2)

  test("patch: a status other than current/foundational is proposed to a person, not written"):
    val (p, _, proposal) =
      loaded.patch(
        classified
          .modify(_.status)
          .setTo(library.Source.Status.Debunked)
          .modify(_.statusEvidence)
          .setTo(Classified.StatusEvidence("refuted by X")),
        Nil,
        None
      )
    assertEquals(p.metadata, None)
    assertEquals(proposal, Some("debunked: refuted by X"))
    val (p2, _, prop2) =
      loaded.modify(_.status).setTo(library.Source.Status.Wire("contested")).patch(classified, Nil, None)
    assertEquals(p2.metadata, None) // never overwrites an assessed status
    assertEquals(prop2, Some("current: cited"))

  test("metadata: the record against the upstream one — title, year, first author, the citekey's year"):
    val w = WorkRef(
      title = (Some("Bronze Age Tin: a Review")).map(api.library.Title.apply),
      year = (Some(2017)).map(Year.apply),
      authors = (List("A. Bernard Knapp")).map(api.library.AuthorName.apply)
    )
    val diffs = compareMetadata(
      Citekey("knapp2016_tin"),
      Title("Bronze age tin — a review"),
      List(AuthorName("Knapp, A. Bernard")),
      Some(com.histmersion.Year(2016)),
      w
    )
    assertEquals(diffs.size, 2, diffs)
    assert(diffs.exists(_.value.contains("year 2016 differs from the upstream record's 2017")), diffs)
    assert(diffs.exists(_.value.startsWith("citekey year:")), diffs)
    assertEquals(
      compareMetadata(
        Citekey("knapp2016_tin"),
        Title("Bronze Age Tin: a Review"),
        List(AuthorName("Knapp, A. Bernard")),
        Some(com.histmersion.Year(2016)),
        w.modify(_.year).setTo(Some(Year(2016)))
      ),
      Nil
    )
    val other =
      compareMetadata(
        Citekey("knapp2016_tin"),
        Title("Another title"),
        List(AuthorName("Smith, J.")),
        Some(com.histmersion.Year(2016)),
        w.modify(_.year).setTo(Some(Year(2016)))
      )
    assert(other.exists(_.value.startsWith("title differs")), other)
    assert(other.exists(_.value.contains("A. Bernard Knapp is not among")), other)
    assert(
      compareMetadata(Citekey("x2016_y"), Title("T"), Nil, None, WorkRef(year = (Some(2016)).map(Year.apply)))
        .exists(_.value.contains("no year recorded"))
    )

  test("close lint: no findings, no period, still unassessed"):
    assertEquals(
      closeLint(
        EnrichSource.FindingCount(0),
        hasPeriod = Loaded.HasPeriod(false),
        Source.Status.Unassessed
      ).map(_.value.takeWhile(_ != ':')),
      List(Lint.NoFindings, Lint.NoPeriod, Lint.UnassessedStatus)
    )
    assertEquals(
      closeLint(EnrichSource.FindingCount(3), hasPeriod = Loaded.HasPeriod(true), Source.Status.Current),
      Nil
    )
