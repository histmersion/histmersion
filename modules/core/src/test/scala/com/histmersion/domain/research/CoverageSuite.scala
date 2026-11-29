package com.histmersion
package domain.research

import com.histmersion.testsupport.ComparedByValue.given
import hearth.kindlings.optics.syntax.*
import io.scalaland.chimney.dsl.*

import com.histmersion.api.checks.Lint
import com.histmersion.api.research.{Article as WireArticle, Coverage as WireCoverage}
import com.histmersion.api.library.{Citekey as WireCitekey, Filter as WireFilter}
import com.histmersion.domain.{AuthorName, Title}
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.Source.Status
import com.histmersion.domain.research.articles.ArticleNote
import com.histmersion.domain.research.workflows.ResearchTransformers.given
import com.histmersion.domain.research.workflows.ResearchTransformers.coverageView
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
class CoverageSuite extends munit.FunSuite:

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def src(ck: Citekey, st: Status = Status.Current) =
    Coverage.Source(ck, Title(s"Title of $ck"), Some(Year(2000)), st, List(AuthorName("Ann Author")))

  private val filter =
    WireArticle.Filter(query = Some(WireFilter.Q("Theseus")), topics = List(WireFilter.Topics("greek_myth")))
  private val hits = List(
    src(Citekey("walker1995_theseus"), Status.Foundational),
    src(Citekey("graves2017_greek"), Status.Contested),
    src(Citekey("gantz1993_earlymyth")),
    src(Citekey("bremmer2008_religion")),
    src(Citekey("graf1993_mythology")),
    src(Citekey("nilsson1927_minoan"), Status.Superseded)
  )
  private val cited =
    List(Citekey("walker1995_theseus"), Citekey("gantz1993_earlymyth"), Citekey("middleton2020_collapse"))
  private val reasons = Map(
    Citekey("graves2017_greek") -> Coverage.Rationale("retells the myths with no dated finding on their origin"),
    Citekey("bremmer2008_religion") -> Coverage.Rationale("a handbook; nothing on synoikism"),
    Citekey("graf1993_mythology") -> Coverage.Rationale("a handbook; nothing on synoikism"),
    Citekey("gantz1993_earlymyth") -> Coverage.Rationale("stale: it is cited now"),
    Citekey("zz2000_gone") -> Coverage.Rationale("the filter no longer returns it")
  )
  private val edges = List(
    Coverage.Edge(Citekey("simpson1970_catalogue"), Coverage.Edge.Kind("challenges"), Citekey("gantz1993_earlymyth")),
    Coverage.Edge(Citekey("walker1995_theseus"), Coverage.Edge.Kind("references"), Citekey("gantz1993_earlymyth")),
    Coverage.Edge(Citekey("roller1999_search"), Coverage.Edge.Kind("refutes"), Citekey("graves2017_greek"))
  )
  private val searches = List(
    Coverage.Search(
      Coverage.Search.Text("synoikism"),
      Coverage.Search.Total(4),
      List(Citekey("middleton2020_collapse"))
    )
  )

  private def computed(
      f: WireArticle.Filter,
      total: Int,
      hs: List[Coverage.Source],
      citedInFilter: Set[Citekey],
      cs: List[Citekey],
      rs: Map[Citekey, Coverage.Rationale] = Map.empty,
      es: List[Coverage.Edge] = Nil,
      ss: List[Coverage.Search] = Nil
  ): Coverage =
    Coverage.compute(
      Slug("theseus_origins"),
      f.transformInto[Coverage.Filter],
      Coverage.Line.stored(f.shownLine),
      RowCount(total),
      hs,
      citedInFilter,
      cs,
      rs,
      es,
      ss
    )

  private def cov(total: Int = 6, rs: Map[Citekey, Coverage.Rationale] = reasons) =
    computed(
      filter,
      total,
      hits,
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
    assertEquals((c.total, c.checked, c.capped), (RowCount(6), RowCount(6), false))
    assertEquals(c.filterLine, "search {query: \"Theseus\", topics: [\"greek_myth\"]}")

  test("compute: the status breakdown in taxonomy order; only disagreement edges touching a cited source"):
    val c = cov()
    assertEquals(
      c.statuses,
      List(
        Coverage.Tally(Status.Foundational, Coverage.Tally.Count(1)),
        Coverage.Tally(Status.Current, Coverage.Tally.Count(3)),
        Coverage.Tally(Status.Contested, Coverage.Tally.Count(1)),
        Coverage.Tally(Status.Superseded, Coverage.Tally.Count(1))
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
        Coverage.Drift(Coverage.Drift.Kind.Unplaced, List(Citekey("nilsson1927_minoan"))),
        Coverage.Drift(Coverage.Drift.Kind.ReasonForCited, List(Citekey("gantz1993_earlymyth"))),
        Coverage.Drift(Coverage.Drift.Kind.ReasonOutside, List(Citekey("zz2000_gone")))
      )
    )
    assertEquals(c.unplaced, List("nilsson1927_minoan"))
    assertEquals(c.reasons, reasons)
    assertEquals(
      c.transformInto[WireCoverage].reasons.map(_.citekey),
      reasons.keys.toList.sorted.transformInto[List[WireCitekey]]
    )

  test("the wire view carries the rendered sections; the stored checkpoint twin does not, and reads back whole"):
    val c = cov()
    assertEquals(coverageView.transform(c).sections, c.sections.transformInto[WireCoverage.Sections])
    assertEquals(c.transformInto[WireCoverage].sections, "")
    assertEquals(c.transformInto[WireCoverage].transformInto[Coverage], c)
    assertEquals(coverageView.transform(c).transformInto[Coverage], c)

  test("compute: a capped read says nothing about reasons outside what it read"):
    val c = cov(total = 812)
    assert(c.capped)
    assertEquals(c.drift.map(_.kind), List(Coverage.Drift.Kind.Unplaced, Coverage.Drift.Kind.ReasonForCited))

  test("unplacedAfter: what a fixer's citations and reasons would leave unplaced"):
    val c = cov()
    assertEquals(c.unplacedAfter(Set(Citekey("walker1995_theseus")), reasons), List("nilsson1927_minoan"))
    assertEquals(c.unplacedAfter(Set(Citekey("nilsson1927_minoan")), reasons), Nil)
    assertEquals(
      c.unplacedAfter(Set.empty, reasons + (Citekey("nilsson1927_minoan") -> Coverage.Rationale("superseded"))),
      Nil
    )

  test("render: the counts sentence, reasons grouped, a missing one is 'not yet assessed', statuses stated"):
    assertEquals(
      cov().notUsedSection,
      """## Not used
        |
        |The filter returns 6 sources. 2 of them are cited above; the other 4 are listed here with the reason each is left out:
        |
        |- [[bremmer2008_religion]], [[graf1993_mythology]] — a handbook; nothing on synoikism.
        |- [[graves2017_greek]] (contested) — retells the myths with no dated finding on their origin.
        |- [[nilsson1927_minoan]] (superseded) — not yet assessed""".stripMargin
    )

  test("render: the other counts sentences — all cited, none returned, one left out, a capped read, none cited"):
    val allCited = computed(
      filter,
      2,
      hits.take(2),
      Set.empty,
      List(Citekey("walker1995_theseus"), Citekey("graves2017_greek"))
    )
    assert(
      allCited.notUsedSection.value.endsWith("_All 2 sources the filter returns are cited above._"),
      allCited.notUsedSection
    )
    val none = computed(filter, 0, Nil, Set.empty, Nil)
    assert(none.notUsedSection.value.endsWith("_The filter returns no source._"))
    val one = computed(filter, 2, hits.take(2), Set.empty, List(Citekey("walker1995_theseus")))
    assert(
      one.notUsedSection.value
        .contains("1 of them is cited above; the other one is listed here with the reason it is left out:"),
      one.notUsedSection
    )
    val capped = cov(total = 812).notUsedSection
    assert(
      capped.value.contains(
        "The filter returns 812 sources; the first 6 (by citekey) were checked. 2 of them are cited above"
      ),
      capped
    )
    val noneCited = computed(filter, 2, hits.take(2), Set.empty, Nil)
    assert(noneCited.notUsedSection.value.contains("None of them is cited above; the other 2 are listed"))

  test("render: the Method note — filter and total, statuses, further searches, outside citations, edges"):
    assertEquals(
      cov().method,
      "_Method: search {query: \"Theseus\", topics: [\"greek\\_myth\"]} → 6; statuses: 1 foundational, 3 current, 1 contested, " +
        "1 superseded; none debunked or retracted; further search \"synoikism\" → 4 (cited: [[middleton2020_collapse]]); " +
        "cited from outside the filter: [[middleton2020_collapse]]; disagreement edges touching the cited sources: " +
        "[[simpson1970_catalogue]] challenges [[gantz1993_earlymyth]]._"
    )
    val quiet = computed(
      WireArticle.Filter(tags = List(WireFilter.Tags("tin"))),
      1,
      List(src(Citekey("a2019_tin"))),
      Set(Citekey("a2019_tin")),
      List(Citekey("a2019_tin"))
    ).method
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
      cov(total = 812),
      cov(rs = Map.empty),
      computed(filter, 0, Nil, Set.empty, Nil),
      computed(filter, 2, hits.take(2), Set.empty, List(Citekey("walker1995_theseus"), Citekey("graves2017_greek")))
    )
    variants.foreach { c =>
      val md = c.sections
      val body = WireArticle.Body(md.value)
      assertEquals(WireArticle.Lint.articleUncitedParagraphs(List(WireArticle.Slug("a") -> body)), Nil, md)
      assertEquals(WireArticle.Lint.articleFiller(List(WireArticle.Slug("a") -> body)), Nil, md)
      assertEquals(Lint.extractParagraphs(Lint.ProseBody(md.value)), Nil, md)
    }
    val odd = computed(WireArticle.Filter(query = Some(WireFilter.Q("a_b *c* \"d\""))), 0, Nil, Set.empty, Nil).method
    assertEquals(odd.value.linesIterator.size, 1)
    assert(odd.value.contains("a\\_b \\*c\\* \\\"d\\\""), odd)

  test("bodies: a hand-written Not used section is not citation; the export block is dropped on import"):
    val body = "Intro [[a2019_tin]].\n\n## Not used\n\n- [[b2020_iso]]: Egypt\n\n## Glossary\n\n- term"
    assertEquals(Coverage.withoutNotUsed(Article.Body(body)), "Intro [[a2019_tin]].\n\n## Glossary\n\n- term")
    val exported = "Intro [[a2019_tin]].\n\n" + WireArticle.Coverage.exported(coverageView.transform(cov()))
    assertEquals(WireArticle.Coverage.stripGenerated(WireArticle.Body(exported)), "Intro [[a2019_tin]].")
    assertEquals(WireArticle.Coverage.stripGenerated(WireArticle.Body("No block.")), "No block.")
    assert(Coverage.hasMethodLine("x\n_Method: y._") && !Coverage.hasMethodLine("the _Method_ is"))

  test("an exported note sent back as a body: the generated block never enters the store"):
    val exported =
      "# T\n\nBody [[a2019_tin]].\n\n" + WireArticle.Coverage.exported(coverageView.transform(cov()))
    assertEquals(
      WireArticle
        .applyPut(
          WireArticle.Slug("t"),
          WireArticle.Put(WireArticle.Title("T"), WireArticle.Kind.Wire("concept"), WireArticle.Body(exported))
        )
        .toOption
        .get
        .body,
      "# T\n\nBody [[a2019_tin]]."
    )
    val a = WireArticle
      .applyPut(
        WireArticle.Slug("t"),
        WireArticle.Put(WireArticle.Title("T"), WireArticle.Kind.Wire("concept"), WireArticle.Body("# T"))
      )
      .toOption
      .get
    assertEquals(
      a.applyPatch(WireArticle.Patch(body = Some(WireArticle.Body(exported)))).toOption.get.body,
      "# T\n\nBody [[a2019_tin]]."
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
      Slug("s"),
      Coverage.Filter(topics = List(Coverage.Filter.Topics("t"))),
      Coverage.Line("search {topics: [\"t\"]}"),
      RowCount(1),
      RowCount(1),
      Nil,
      Nil,
      Nil,
      Nil,
      Nil,
      Nil,
      Map.empty,
      Nil,
      disagreements = disagreements
    )
    assert(c.method.value.endsWith("; disagreements checked: 3 pairs — 1 addressed, 1 reasoned, 1 open._"), c.method)
    assert(
      !c.modify(_.disagreements).setTo(Coverage.Disagreements.Unchecked).method.value.contains("disagreements checked")
    )
    val md = WireArticle.Coverage.markdown(coverageView.transform(c))
    assert(md.value.contains("### Disagreements checked\n\n3 pairs — 1 addressed, 1 reasoned, 1 open"), md)
    assert(
      md.value.contains("- d>b: [[d]] (not cited) updates [[b]] (cited)") && md.value.contains(
        "- [[c]] challenges [[b]] — not the point"
      ),
      md
    )
    assert(md.value.contains(s"### Generated sections\n\n${c.sections}"), md)

  test(
    "#958: the filter and reasons travel in the frontmatter; the generated sections are exported and dropped on import"
  ):
    val a = WireArticle(
      slug = WireArticle.Slug("theseus_origins"),
      title = WireArticle.Title("Theseus"),
      kind = WireArticle.KindValue("myth"),
      body = WireArticle.Body("# Theseus\n\nAn Attic hero [[walker1995_theseus]]."),
      summary = Some(WireArticle.SummaryText("Where the hero Theseus came from.")),
      filter = Some(
        WireArticle.Filter(
          query = Some(WireFilter.Q("Theseus")),
          topics = List(WireFilter.Topics("greek_myth")),
          from = Some(api.catalogue.Year(-1500)),
          to = Some(api.catalogue.Year(-400)),
          extraQueries = List(WireArticle.Filter.ExtraQueries("synoikism"))
        )
      ),
      reasons = Map(
        WireCitekey("graves2017_greek") -> WireCoverage.Rationale("retells the myths"),
        WireCitekey("nilsson1927_minoan") -> WireCoverage.Rationale("Attic origin only in passing")
      )
    )
    val c = computed(
      a.filter.get,
      1,
      List(Coverage.Source(Citekey("graves2017_greek"), Title("Greek Myths"), Some(Year(2017)), Status.Current)),
      Set.empty,
      List(Citekey("walker1995_theseus")),
      a.reasons.transformInto[Map[Citekey, Coverage.Rationale]]
    )
    val exported = WireArticle.Coverage.exported(coverageView.transform(c)).value
    val text = ArticleNote.render(a, Some(exported))
    assert(
      text.contains(
        "filter:\n  query: Theseus\n  topics:\n  - greek_myth\n  from: -1500\n  to: -400\n  extra_queries:\n  - synoikism\n"
      ),
      text
    )
    assert(text.contains("reasons:\n  graves2017_greek: retells the myths\n"), text)
    assert(
      text.contains("## Not used") && text.contains(WireArticle.Coverage.GeneratedStart) && text.contains("_Method: "),
      text
    )
    val back = ArticleNote.parse(text, WireArticle.Slug("zz"), WireArticle.KindValue("zz")).get
    assertEquals(back.body, a.body, "the generated sections never reach the stored body")
    assertEquals((back.filter, back.reasons), (a.filter, a.reasons))
    assertEquals(ArticleNote.render(back, Some(exported)), text)
    assert(!ArticleNote.render(a.modify(_.filter).setTo(None).modify(_.reasons).setTo(Map.empty)).contains("filter:"))
