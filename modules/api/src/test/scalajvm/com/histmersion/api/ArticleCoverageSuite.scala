package com.histmersion
package api
import com.histmersion.util.json.RawJson.*
import com.histmersion.util.json.RawJson

import com.histmersion.util.problem.Text.sentence
import com.histmersion.util.problem.Problem
import com.histmersion.testsupport.ComparedByValue.given

import com.histmersion.api.catalogue.Period
import com.histmersion.api.checks.Lint
import com.histmersion.api.research.{CoverageSearch, CritiqueReason, DriftKind}
import com.histmersion.api.checks.lint.{LintItem, Rule}
import hearth.kindlings.optics.syntax.*
import com.histmersion.api.library.{Citekey, Source}
import com.histmersion.api.research.Article
import com.histmersion.api.research.Coverage
import com.histmersion.api.library.Title
import com.histmersion.api.catalogue.Year
import com.histmersion.api.library.AuthorName
import com.histmersion.api.library.Filter
import com.histmersion.lint.{tolerated, LintRule}

/** #958 — an article's coverage is computed and rendered by code from its recorded filter: the uncited remainder, the
  * status breakdown, the counts sentence, the reasons (present or missing), the Method note, the drift, and Markdown
  * that passes the article lints. Pure.
  */
@tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
class ArticleCoverageSuite extends munit.FunSuite:

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def src(ck: Citekey, st: Source.Status = Source.Status.Current) =
    Coverage.Source(ck, Title(s"Title of $ck"), Some(Year(2000)), st, List(AuthorName("Ann Author")))

  private val filter = Article.Filter(query = Some(Filter.Q("Theseus")), topics = List(Filter.Topics("greek_myth")))
  private val hits = List(
    src(Citekey("walker1995_theseus"), Source.Status.Foundational),
    src(Citekey("graves2017_greek"), Source.Status.Contested),
    src(Citekey("gantz1993_earlymyth")),
    src(Citekey("bremmer2008_religion")),
    src(Citekey("graf1993_mythology")),
    src(Citekey("nilsson1927_minoan"), Source.Status.Superseded)
  )
  private val cited =
    List(Citekey("walker1995_theseus"), Citekey("gantz1993_earlymyth"), Citekey("middleton2020_collapse"))
  private val reasons = Map(
    Citekey("graves2017_greek") -> Coverage.Rationale(
      "retells the myths with no dated finding on their origin"
    ),
    Citekey("bremmer2008_religion") -> Coverage.Rationale("a handbook; nothing on synoikism"),
    Citekey("graf1993_mythology") -> Coverage.Rationale("a handbook; nothing on synoikism"),
    Citekey("gantz1993_earlymyth") -> Coverage.Rationale("stale: it is cited now"),
    Citekey("zz2000_gone") -> Coverage.Rationale("the filter no longer returns it")
  )
  private val edges = List(
    Coverage.Edge(Citekey("simpson1970_catalogue"), Coverage.Edge.Kind("challenges"), Citekey("gantz1993_earlymyth")),
    Coverage.Edge(
      Citekey("walker1995_theseus"),
      Coverage.Edge.Kind("references"),
      Citekey("gantz1993_earlymyth")
    ), // not a disagreement
    Coverage.Edge(Citekey("roller1999_search"), Coverage.Edge.Kind("refutes"), Citekey("graves2017_greek"))
  ) // touches no cited source
  private val searches = List(
    CoverageSearch(CoverageSearch.Query("synoikism"), CoverageSearch.Total(4), List(Citekey("middleton2020_collapse")))
  )

  private def cov(
      total: Article.Coverage.ComputeTotal = Article.Coverage.ComputeTotal(6),
      hs: List[Coverage.Source] = hits,
      rs: Map[Citekey, Coverage.Rationale] = reasons
  ) =
    Article.Coverage.compute(
      Article.Coverage.ComputeSlug("theseus_origins"),
      filter,
      total,
      hs,
      Set(Citekey("walker1995_theseus"), Citekey("gantz1993_earlymyth")),
      cited,
      rs,
      edges,
      searches
    )

  test("compute: cited, the uncited remainder with reasons, citations outside the filter"):
    val c = cov()
    assertEquals(c.cited.map(_.citekey), List("gantz1993_earlymyth", "walker1995_theseus"))
    assertEquals(
      c.notUsed.map(e => (e.source.citekey, e.reason.isDefined)),
      List(
        "bremmer2008_religion" -> true,
        "graf1993_mythology" -> true,
        "graves2017_greek" -> true,
        "nilsson1927_minoan" -> false
      )
    )
    assertEquals(c.citedOutside, List("middleton2020_collapse"))
    assertEquals((c.total, c.checked, c.capped), (6, 6, false))
    assertEquals(c.filterLine, "search {query: \"Theseus\", topics: [\"greek_myth\"]}")

  test("compute: the status breakdown in taxonomy order; only disagreement edges touching a cited source"):
    val c = cov()
    assertEquals(
      c.statuses,
      List(
        StatusCount(Source.Status.Foundational, StatusCount.Count(1)),
        StatusCount(Source.Status.Current, StatusCount.Count(3)),
        StatusCount(Source.Status.Contested, StatusCount.Count(1)),
        StatusCount(Source.Status.Superseded, StatusCount.Count(1))
      )
    )
    assertEquals(
      c.edges,
      List(
        Coverage.Edge(
          Citekey("simpson1970_catalogue"),
          Coverage.Edge.Kind("challenges"),
          Citekey("gantz1993_earlymyth")
        )
      )
    )

  test("compute: drift — unplaced, a reason for a cited source, a reason outside the filter"):
    val c = cov()
    assertEquals(
      c.drift,
      List(
        Coverage.Drift(DriftKind.Unplaced, List(Citekey("nilsson1927_minoan"))),
        Coverage.Drift(DriftKind.ReasonForCited, List(Citekey("gantz1993_earlymyth"))),
        Coverage.Drift(DriftKind.ReasonOutside, List(Citekey("zz2000_gone")))
      )
    )
    assertEquals(c.unplaced, List("nilsson1927_minoan"))
    // the reasons travel whole, drifted ones included
    assertEquals(c.reasons.map(_.citekey), reasons.keys.toList.sorted)

  test("compute: a capped read says nothing about reasons outside what it read"):
    val c = cov(total = Article.Coverage.ComputeTotal(812))
    assert(c.capped)
    assertEquals(c.drift.map(_.kind), List(DriftKind.Unplaced, DriftKind.ReasonForCited))

  test("unplacedAfter: what a fixer's citations and reasons would leave unplaced"):
    val c = cov()
    assertEquals(
      Article.Coverage.unplacedAfter(c, Set(Citekey("walker1995_theseus")), reasons),
      List("nilsson1927_minoan")
    )
    assertEquals(Article.Coverage.unplacedAfter(c, Set(Citekey("nilsson1927_minoan")), reasons), Nil)
    assertEquals(
      Article.Coverage
        .unplacedAfter(
          c,
          Set.empty,
          reasons + (Citekey("nilsson1927_minoan") -> Coverage.Rationale("superseded"))
        ),
      Nil
    )

  test("render: the counts sentence, reasons grouped, a missing one is 'not yet assessed', statuses stated"):
    val text = Article.Coverage.notUsed(cov())
    assertEquals(
      text,
      """## Not used
        |
        |The filter returns 6 sources. 2 of them are cited above; the other 4 are listed here with the reason each is left out:
        |
        |- [[bremmer2008_religion]], [[graf1993_mythology]] — a handbook; nothing on synoikism.
        |- [[graves2017_greek]] (contested) — retells the myths with no dated finding on their origin.
        |- [[nilsson1927_minoan]] (superseded) — not yet assessed""".stripMargin
    )

  test("render: the other counts sentences — all cited, none returned, one left out, a capped read, none cited"):
    val allCited = Article.Coverage.compute(
      Article.Coverage.ComputeSlug("a"),
      filter,
      Article.Coverage.ComputeTotal(2),
      hits.take(2),
      Set.empty,
      List(Citekey("walker1995_theseus"), Citekey("graves2017_greek")),
      Map.empty,
      Nil,
      Nil
    )
    assert(
      Article.Coverage.notUsed(allCited).value.endsWith("_All 2 sources the filter returns are cited above._"),
      Article.Coverage.notUsed(allCited)
    )
    val none = Article.Coverage.compute(
      Article.Coverage.ComputeSlug("a"),
      filter,
      Article.Coverage.ComputeTotal(0),
      Nil,
      Set.empty,
      Nil,
      Map.empty,
      Nil,
      Nil
    )
    assert(Article.Coverage.notUsed(none).value.endsWith("_The filter returns no source._"))
    val one =
      Article.Coverage.compute(
        Article.Coverage.ComputeSlug("a"),
        filter,
        Article.Coverage.ComputeTotal(2),
        hits.take(2),
        Set.empty,
        List(Citekey("walker1995_theseus")),
        Map.empty,
        Nil,
        Nil
      )
    assert(
      Article.Coverage
        .notUsed(one)
        .value
        .contains("1 of them is cited above; the other one is listed here with the reason it is left out:"),
      Article.Coverage.notUsed(one)
    )
    val capped = Article.Coverage.notUsed(cov(total = Article.Coverage.ComputeTotal(812)))
    assert(
      capped.value.contains(
        "The filter returns 812 sources; the first 6 (by citekey) were checked. 2 of them are cited above"
      ),
      capped
    )
    val noneCited = Article.Coverage.compute(
      Article.Coverage.ComputeSlug("a"),
      filter,
      Article.Coverage.ComputeTotal(2),
      hits.take(2),
      Set.empty,
      Nil,
      Map.empty,
      Nil,
      Nil
    )
    assert(Article.Coverage.notUsed(noneCited).value.contains("None of them is cited above; the other 2 are listed"))

  test("render: the Method note — filter and total, statuses, further searches, outside citations, edges"):
    val m = Article.Coverage.method(cov())
    assertEquals(
      m,
      "_Method: search {query: \"Theseus\", topics: [\"greek\\_myth\"]} → 6; statuses: 1 foundational, 3 current, 1 contested, " +
        "1 superseded; none debunked or retracted; further search \"synoikism\" → 4 (cited: [[middleton2020_collapse]]); " +
        "cited from outside the filter: [[middleton2020_collapse]]; disagreement edges touching the cited sources: " +
        "[[simpson1970_catalogue]] challenges [[gantz1993_earlymyth]]._"
    )
    val quiet = Article.Coverage.method(
      Article.Coverage.compute(
        Article.Coverage.ComputeSlug("a"),
        Article.Filter(tags = List(Filter.Tags("tin"))),
        Article.Coverage.ComputeTotal(1),
        List(src(Citekey("a2019_tin"))),
        Set(Citekey("a2019_tin")),
        List(Citekey("a2019_tin")),
        Map.empty,
        Nil,
        Nil
      )
    )
    assert(quiet.value.contains("statuses: 1 current; none contested, superseded, debunked or retracted"), quiet)
    assert(
      quiet.value.contains(
        "no challenges, refutes, updates or superseded_by edge touches a cited source (not evidence of agreement)"
      ),
      quiet
    )

  test("render: the generated sections pass the article lints — no uncited paragraph, no filler"):
    val variants = List(
      cov(),
      cov(total = Article.Coverage.ComputeTotal(812)),
      cov(rs = Map.empty),
      Article.Coverage.compute(
        Article.Coverage.ComputeSlug("a"),
        filter,
        Article.Coverage.ComputeTotal(0),
        Nil,
        Set.empty,
        Nil,
        Map.empty,
        Nil,
        Nil
      ),
      Article.Coverage.compute(
        Article.Coverage.ComputeSlug("a"),
        filter,
        Article.Coverage.ComputeTotal(2),
        hits.take(2),
        Set.empty,
        List(Citekey("walker1995_theseus"), Citekey("graves2017_greek")),
        Map.empty,
        Nil,
        Nil
      )
    )
    variants.foreach { c =>
      val md = Article.Coverage.sections(c)
      assertEquals(Article.Lint.articleUncitedParagraphs(List(Article.Slug("a") -> Article.Body(md.value))), Nil, md)
      assertEquals(Article.Lint.articleFiller(List(Article.Slug("a") -> Article.Body(md.value))), Nil, md)
      assertEquals(Lint.extractParagraphs(Lint.ProseBody(md.value)), Nil, md)
    }
    // the Method note is ONE line (a metadata line), whatever the filter's text holds
    val odd = Article.Coverage.method(
      Article.Coverage.compute(
        Article.Coverage.ComputeSlug("a"),
        Article.Filter(query = Some(Filter.Q("a_b *c* \"d\""))),
        Article.Coverage.ComputeTotal(0),
        Nil,
        Set.empty,
        Nil,
        Map.empty,
        Nil,
        Nil
      )
    )
    assertEquals(odd.value.linesIterator.size, 1)
    assert(odd.value.contains("a\\_b \\*c\\* \\\"d\\\""), odd)

  test("filter: normalised, statuses checked, an empty one clears, extra queries need a filter"):
    assertEquals(
      Article.Filter.normalise(
        Article.Filter(
          query = Some(Filter.Q(" tin ")),
          topics = List(Filter.Topics("a, b"), Filter.Topics(" "), Filter.Topics("a")),
          status = List(Filter.Status("Current"))
        )
      ),
      Right(
        Some(
          Article.Filter(
            query = Some(Filter.Q("tin")),
            topics = List(Filter.Topics("a"), Filter.Topics("b")),
            status = List(Filter.Status("current"))
          )
        )
      )
    )
    assert(
      Article.Filter
        .normalise(Article.Filter(tags = List(Filter.Tags("x")), status = List(Filter.Status("famous"))))
        .left
        .exists(_.sentence.contains("'famous'"))
    )
    assert(
      Article.Filter
        .normalise(Article.Filter(tags = List(Filter.Tags("x")), from = Some(Year(-100)), to = Some(Year(-200))))
        .isLeft
    )
    assertEquals(Article.Filter.normalise(Article.Filter(query = Some(Filter.Q("  ")))), Right(None))
    assert(
      Article.Filter.normalise(Article.Filter(extraQueries = List(Article.Filter.ExtraQueries("synoikism")))).isLeft
    )
    assertEquals(
      Article
        .Filter(topics = List(Filter.Topics("tin")), from = Some(Year(-1300)), to = Some(Year(-1100)))
        .toFilter
        .period,
      Some(Period(Year(-1300), Year(-1100)))
    )

  test("reasons: set, replaced, removed by an empty one, folded onto one line; a non-citekey or an essay refused"):
    val m = Coverage.Reason
      .merge(
        Map(Citekey("a2019_tin") -> Coverage.Rationale("old")),
        List(
          Coverage.Reason(Citekey("[[A2019_tin]]"), Coverage.Rationale("new\n  reason")),
          Coverage.Reason(Citekey("b2020_iso"), Coverage.Rationale("about Egypt"))
        )
      )
      .toOption
      .get
    assertEquals(m.view.mapValues(w => s"$w").toMap, Map("a2019_tin" -> "new reason", "b2020_iso" -> "about Egypt"))
    assertEquals(
      Coverage.Reason
        .merge(m, List(Coverage.Reason(Citekey("b2020_iso"), Coverage.Rationale(" "))))
        .map(_.view.mapValues(w => s"$w").toMap),
      Right(Map("a2019_tin" -> "new reason"))
    )
    assert(
      Coverage.Reason
        .merge(m, List(Coverage.Reason(Citekey("Not A Key"), Coverage.Rationale("x"))))
        .isLeft
    )
    assert(
      Coverage.Reason
        .merge(m, List(Coverage.Reason(Citekey("a2019_tin"), Coverage.Rationale(("x" * 501)))))
        .isLeft
    )
    assertEquals(Coverage.Reason.list(m).map(_.citekey), List("a2019_tin", "b2020_iso"))

  test("bodies: a hand-written Not used section is not citation; the export block is dropped on import"):
    val body = "Intro [[a2019_tin]].\n\n## Not used\n\n- [[b2020_iso]]: Egypt\n\n## Glossary\n\n- term"
    assertEquals(Article.Coverage.withoutNotUsed(Article.Body(body)), "Intro [[a2019_tin]].\n\n## Glossary\n\n- term")
    val c = cov()
    val exported = "Intro [[a2019_tin]].\n\n" + Article.Coverage.exported(c)
    assertEquals(Article.Coverage.stripGenerated(Article.Body(exported)), "Intro [[a2019_tin]].")
    assertEquals(Article.Coverage.stripGenerated(Article.Body("No block.")), "No block.")
    assert(Article.Coverage.hasMethodLine("x\n_Method: y._") && !Article.Coverage.hasMethodLine("the _Method_ is"))

  test("the article model: put and patch carry the filter and reasons; an empty filter clears it"):
    val put = Article
      .applyPut(
        Article.Slug("tin"),
        Article.Put(
          Article.Title("Tin"),
          Article.Kind.Wire("concept"),
          Article.Body("Body [[a2019_tin]]."),
          filter = Some(Article.Filter(tags = List(Filter.Tags("tin")))),
          reasons = List(Coverage.Reason(Citekey("b2020_iso"), Coverage.Rationale("about Egypt")))
        )
      )
      .toOption
      .get
    assertEquals(put.filter, Some(Article.Filter(tags = List(Filter.Tags("tin")))))
    assertEquals(put.reasons.view.mapValues(w => s"$w").toMap, Map("b2020_iso" -> "about Egypt"))
    val kept = put
      .applyPatch(
        Article.Patch(summary =
          Some(Article.SummaryText("A summary of where the tin of the Aegean came from, by sea."))
        )
      )
      .toOption
      .get
    assertEquals((kept.filter, kept.reasons), (put.filter, put.reasons), "a patch that names neither leaves them")
    val more = put
      .applyPatch(
        Article.Patch(reasons =
          List(
            Coverage.Reason(Citekey("c2001_old"), Coverage.Rationale("older")),
            Coverage.Reason(Citekey("b2020_iso"), Coverage.Rationale(""))
          )
        )
      )
      .toOption
      .get
    assertEquals(more.reasons.view.mapValues(w => s"$w").toMap, Map("c2001_old" -> "older"))
    assertEquals(put.applyPatch(Article.Patch(filter = Some(Article.Filter()))).toOption.get.filter, None)
    assert(
      put.applyPatch(Article.Patch(filter = Some(Article.Filter(status = List(Filter.Status("nope")))))).isLeft
    )
    assertEquals(
      Article.Put.of(more).reasons,
      List(Coverage.Reason(Citekey("c2001_old"), Coverage.Rationale("older")))
    )

  test("an exported note sent back as a body: the generated block never enters the store"):
    val exported = "# T\n\nBody [[a2019_tin]].\n\n" + Article.Coverage.exported(cov())
    assertEquals(
      Article
        .applyPut(
          Article.Slug("t"),
          Article.Put(Article.Title("T"), Article.Kind.Wire("concept"), Article.Body(exported))
        )
        .toOption
        .get
        .body,
      "# T\n\nBody [[a2019_tin]]."
    )
    val a = Article
      .applyPut(Article.Slug("t"), Article.Put(Article.Title("T"), Article.Kind.Wire("concept"), Article.Body("# T")))
      .toOption
      .get
    assertEquals(
      a.applyPatch(Article.Patch(body = Some(Article.Body(exported)))).toOption.get.body,
      "# T\n\nBody [[a2019_tin]]."
    )

  test("JSON: a filter with an unknown key is refused (strict, #813)"):
    assert(RawJson.decode[Article.Filter]("""{"topic":["x"]}""").isLeft)
    assertEquals(
      RawJson.decode[Article.Filter]("""{"topics":["x"]}"""),
      Right(Article.Filter(topics = List(Filter.Topics("x"))))
    )
    assert(
      RawJson
        .decode[Article.Patch]("""{"filter":{"query":"tin"},"reasons":[{"citekey":"a2019_tin","reason":"x"}]}""")
        .isRight
    )

  private val disagreements = Coverage.Disagreements(
    Coverage.Disagreements.Markdown(
      "### Disagreements checked\n\n3 pairs — 1 addressed, 1 reasoned, 1 open (a pair is addressed when both sources are cited in one paragraph)." +
        "\n\nOpen (neither discussed in one paragraph nor given a reason):\n\n- d>b: [[d]] (not cited) updates [[b]] (cited)" +
        "\n\nSet aside with a reason:\n\n- [[c]] challenges [[b]] — not the point"
    ),
    Some(Coverage.Disagreements.Method("disagreements checked: 3 pairs — 1 addressed, 1 reasoned, 1 open"))
  )

  test("the Method note carries the checked disagreements only when there are some; coverage shows their Markdown"):
    val c = Coverage(
      Article.Slug("s"),
      Article.Filter(topics = List(Filter.Topics("t"))),
      Coverage.FilterLine("search {topics: [\"t\"]}"),
      Coverage.Total(1),
      Coverage.Checked(1),
      Nil,
      Nil,
      Nil,
      Nil,
      Nil,
      Nil,
      Nil,
      Nil,
      disagreements = disagreements
    )
    assert(
      Article.Coverage.method(c).value.endsWith("; disagreements checked: 3 pairs — 1 addressed, 1 reasoned, 1 open._"),
      Article.Coverage.method(c)
    )
    assert(
      !Article.Coverage
        .method(c.modify(_.disagreements).setTo(Coverage.Disagreements.Unchecked))
        .value
        .contains("disagreements checked")
    )
    val md = Article.Coverage.markdown(c)
    assert(md.value.contains("### Disagreements checked\n\n3 pairs — 1 addressed, 1 reasoned, 1 open"), md)
    assert(
      md.value.contains("- d>b: [[d]] (not cited) updates [[b]] (cited)") && md.value.contains(
        "- [[c]] challenges [[b]] — not the point"
      ),
      md
    )

  test("a critique reason as the CLI writes it; a patch of critique reasons alone"):
    assertEquals(
      CritiqueReason.parse(CritiqueReason.Spec("a2000_x>b2001_y=Not the point.  ")),
      Right(CritiqueReason(Citekey("a2000_x"), Citekey("b2001_y"), Coverage.Rationale("Not the point.")))
    )
    assertEquals(
      CritiqueReason.parse(CritiqueReason.Spec("a2000_x>b2001_y=")).map(_.reason),
      Right(Coverage.Rationale(""))
    )
    assert(CritiqueReason.parse(CritiqueReason.Spec("a2000_x>b2001_y")).isLeft)
    assert(
      Article
        .Patch(
          critiqueReasons = List(CritiqueReason(Citekey("a"), Citekey("b"), Coverage.Rationale("x"))),
          ifUpdatedAt = Some(Article.UpdatedAt("t"))
        )
        .onlyCritiques
    )
    assert(
      !Article
        .Patch(
          body = Some(Article.Body("b")),
          critiqueReasons = List(CritiqueReason(Citekey("a"), Citekey("b"), Coverage.Rationale("x")))
        )
        .onlyCritiques
    )
    assert(!Article.Patch().onlyCritiques)

  test("the critique pairing lint rule: one item per line, per article, by slug"):
    val items = Article.Lint.articleCritiquePairing(
      List(
        Article.Slug("clean") -> Nil,
        Article.Slug("achilles_origins") -> List("one (fixable)", "two (fixable)", "three (fixable)").map(
          LintItem.Detail(_)
        )
      )
    )
    assertEquals(items.map(_.citekey).distinct, List("achilles_origins"))
    assertEquals(items.size, 3)
    assert(items.forall(_.detail.value.contains("(fixable)")), items)
    assert(Rule.rule(Rule.Name(Lint.ArticleCritiquePairing)).isDefined)
