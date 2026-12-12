package com.histmersion.domain.library.acquisition

import com.histmersion.domain.kernel.problem.Problem
import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.sources.Source
import java.time.LocalDate
import munit.FunSuite

final class RulesSuite extends FunSuite:
  private val settings = Assessment.Settings(Work.Count(50), Work.Count(3), Year(2018L))

  test("an identifier is a DOI, an arXiv id or a citekey-shaped name; blank and other text are refused"):
    assertEquals(
      Identifier.parse(Work.Written(" 10.5555/zq.open ")),
      Right(Identifier.Doi(Work.Doi("10.5555/zq.open")))
    )
    assertEquals(
      Identifier.parse(Work.Written("arxiv:2101.00001")),
      Right(Identifier.Arxiv(Work.ArxivId("2101.00001")))
    )
    assertEquals(Identifier.parse(Work.Written("zqa_cited")), Right(Identifier.Named(Identifier.Name("zqa_cited"))))
    assertEquals(
      Identifier.parse(Work.Written("not an id!")).left.map(_.toVector),
      Left(Vector[Problem](Identifier.Problem.Unrecognised(Work.Written("not an id!"))))
    )
    assertEquals(
      Identifier.parse(Work.Written("  ")).left.map(_.toVector),
      Left(Vector[Problem](Identifier.Problem.Blank))
    )
    assertEquals(Identifier.Arxiv(Work.ArxivId("2101.00001")).resolved, Some(Work.Doi("10.48550/arxiv.2101.00001")))

  test("a verdict: retracted by any retracting notice, corrected by an amendment, else by citations and age"):
    val retraction = Assessment.Notice(Some(Assessment.Nature("Retraction")), None, None)
    val reinstated = Assessment.Notice(Some(Assessment.Nature("Retraction; Reinstatement")), None, None)
    val erratum = Assessment.Update(Some(Assessment.Update.Kind(" Erratum ")), None, None)
    def judged(
        notices: Vector[Assessment.Notice],
        updates: Vector[Assessment.Update],
        cited: Option[Work.Count],
        year: Long
    ): Assessment.Verdict =
      Assessment.verdict(
        notices = notices,
        updates = updates,
        standing = Work.Standing.Standing,
        citedBy = cited,
        year = Some(Year.fromLong(year).getOrElse(fail("year"))),
        settings = settings
      )
    val many = Some(Work.Count(80))
    val few = Some(Work.Count(2))
    assertEquals(judged(Vector(retraction), Vector.empty, many, 2012L), Assessment.Verdict.Retracted)
    assertEquals(judged(Vector(reinstated), Vector.empty, many, 2012L), Assessment.Verdict.Corrected)
    assertEquals(judged(Vector.empty, Vector(erratum), many, 2012L), Assessment.Verdict.Corrected)
    assertEquals(judged(Vector.empty, Vector.empty, None, 2012L), Assessment.Verdict.Unassessed)
    assertEquals(judged(Vector.empty, Vector.empty, few, 2001L), Assessment.Verdict.LowImpact)
    assertEquals(judged(Vector.empty, Vector.empty, few, 2020L), Assessment.Verdict.Current)
    assertEquals(judged(Vector.empty, Vector.empty, Some(Work.Count(3)), 1995L), Assessment.Verdict.Current)
    assertEquals(
      Assessment.verdict(Vector.empty, Vector.empty, Work.Standing.Retracted, None, None, settings),
      Assessment.Verdict.Retracted
    )

  test("a verdict's status is applied over an unassessed, an equal or a forced one; a retraction always"):
    assertEquals(
      Assessment.decision(Assessment.Verdict.Current, Source.Status.Unassessed, Assessment.Force.Respect),
      Some(Right(Source.Status.Current))
    )
    assertEquals(
      Assessment.decision(Assessment.Verdict.Current, Source.Status.Foundational, Assessment.Force.Respect),
      Some(Left(Source.Status.Foundational))
    )
    assertEquals(
      Assessment.decision(Assessment.Verdict.Current, Source.Status.Foundational, Assessment.Force.Force),
      Some(Right(Source.Status.Current))
    )
    assertEquals(
      Assessment.decision(Assessment.Verdict.Retracted, Source.Status.Contested, Assessment.Force.Respect),
      Some(Right(Source.Status.Retracted))
    )
    assertEquals(Assessment.decision(Assessment.Verdict.LowImpact, Source.Status.Current, Assessment.Force.Force), None)
    assertEquals(
      Assessment.Recommendation.of(Assessment.Verdict.Current, Some(Work.Count(3))),
      Assessment.Recommendation.Keep(Some(Work.Count(3)))
    )

  test("the Retraction Watch export: quoted commas and lines, columns by name, the last row for a DOI, dates"):
    val parsed = Retraction.parsed(
      Retraction.Csv(
        "﻿Record ID,Title,RetractionDate,OriginalPaperDOI,RetractionNature,Reason\n" +
          "1,\"A claim, \"\"quoted\"\"\",3/4/2020 0:00,https://doi.org/10.5555/ZQ.Retracted,Correction,\"+Error\nin text\"\n" +
          "2,Another,2021-05-06,10.5555/zq.retracted,Retraction,+Concerns\n" +
          "3,No DOI,1/2/2019 0:00,unavailable,Retraction,\n"
      )
    )
    assertEquals(
      parsed,
      Vector(
        Retraction(
          Work.Doi("10.5555/zq.retracted"),
          Assessment.Notice(
            Some(Assessment.Nature("Retraction")),
            Some(Assessment.Reason("+Concerns")),
            Some(Assessment.Day.of(LocalDate.of(2021, 5, 6)))
          )
        )
      )
    )

  test("follow-ups: the cues decide the kind, influence and intents and recency rank them"):
    def followup(
        context: Followup.Context,
        influence: Followup.Influence,
        year: Long,
        intents: Vector[Followup.Intent]
    ): Followup =
      Followup(
        title = None,
        year = Some(Year.fromLong(year).getOrElse(fail("year"))),
        doi = None,
        arxiv = None,
        citedBy = None,
        influence = influence,
        intents = intents,
        contexts = Vector(context)
      )
    val refuting = followup(Followup.Context("We refute it."), Followup.Influence.Background, 2020L, Vector.empty)
    val revising = followup(
      Followup.Context("We revise it with more data."),
      Followup.Influence.Influential,
      2020L,
      Vector(Followup.Intent("result"))
    )
    val challenging =
      followup(Followup.Context("However, it is wrong."), Followup.Influence.Background, 2021L, Vector.empty)
    val plain = followup(Followup.Context("As before."), Followup.Influence.Background, 2022L, Vector.empty)
    val target = Some(Year(2010L))
    assertEquals(refuting.proposed(target), Followup.Kind.Refutes)
    assertEquals(revising.proposed(target), Followup.Kind.Supersedes)
    assertEquals(revising.proposed(Some(Year(2018L))), Followup.Kind.Cites)
    assertEquals(challenging.proposed(target), Followup.Kind.Challenges)
    assertEquals(plain.proposed(target), Followup.Kind.Cites)
    assertEquals(
      Followup.ranked(Vector(refuting, plain, revising, challenging)),
      Vector(revising, plain, challenging, refuting)
    )
    assertEquals(Followup.since(Vector(refuting, plain), Some(Year(2021L))), Vector(plain))

  test("references resolve by DOI, then by the citekey their metadata proposes, then by one prefix"):
    val references = Vector(
      Reference(None, Vector.empty, None, Some(Work.Doi("10.5555/zq.ref1")), None),
      Reference(
        Some(Work.Title("The harbour at Zqcove")),
        Vector(Work.Author("Zqwriter")),
        Some(Year(2001L)),
        None,
        None
      ),
      Reference(Some(Work.Title("Walls")), Vector(Work.Author("Zqalpha")), Some(Year(1990L)), None, None),
      Reference(None, Vector.empty, None, None, Some(Reference.Raw("An unknown Zq work, 1904.")))
    )
    assertEquals(
      Reference
        .resolved(
          references,
          Map(Work.Doi("10.5555/zq.ref1") -> Citekey("zqa_ref")),
          Set(Citekey("zqwriter2001_harbour"), Citekey("zqalpha1990_tell"), Citekey("zqa_ref"))
        )
        .map(_.citekey),
      Vector(Some(Citekey("zqa_ref")), Some(Citekey("zqwriter2001_harbour")), Some(Citekey("zqalpha1990_tell")), None)
    )

  test("a Wikipedia URL names its article; the article's DOIs and arXiv ids are cited, sorted and held"):
    assertEquals(
      Wikirefs.Page.of(Work.Written("https://en.wikipedia.org/wiki/Zqland#History")),
      Some(Wikirefs.Page("Zqland"))
    )
    assertEquals(
      Wikirefs.Page.of(Work.Written("https://en.wikipedia.org/")),
      Some(Wikirefs.Page("https://en.wikipedia.org"))
    )
    val cited = Wikirefs.cited(
      Wikirefs.Article(
        Some(Wikirefs.Page("Zqland")),
        Wikirefs.Text(
          "{{cite |doi=10.5555/zq.unheld}} {{cite |doi=10.5555/zq.cited}} arXiv:2101.00001 doi:10.5555/zq.cited"
        )
      ),
      Wikirefs.Page("Zqland"),
      Work.Written("https://en.wikipedia.org/wiki/Zqland"),
      Set(Work.Doi("10.5555/zq.cited"))
    )
    assertEquals(cited.dois, Vector(Work.Doi("10.5555/zq.cited"), Work.Doi("10.5555/zq.unheld")))
    assertEquals(cited.arxiv, Vector(Work.ArxivId("2101.00001")))
    assertEquals(cited.known, Vector(Work.Doi("10.5555/zq.cited")))
