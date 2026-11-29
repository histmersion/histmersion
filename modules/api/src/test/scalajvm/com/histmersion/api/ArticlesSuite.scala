package com.histmersion
package api
import com.histmersion.util.nonempty.NonEmptyVector

import com.histmersion.util.problem.Problem
import com.histmersion.util.problem.Text.sentence
import com.histmersion.testsupport.ComparedByValue.given

import hearth.kindlings.optics.syntax.*

import com.histmersion.api.catalogue.Period
import com.histmersion.api.research.{Article, ArticleMarkdown, Backlink, CitedSource}
import com.histmersion.api.library.Source
import com.histmersion.api.catalogue.Year
import com.histmersion.api.library.Citekey
import com.histmersion.api.library.Title
import com.histmersion.api.personal.UnreadPage
import com.histmersion.lint.{tolerated, LintRule}

/** The pure write rules for articles (plan §5.2 stream 2.7): validation, full replace, and the selective merge that
  * makes `patch_article` safe to call without re-uploading the prose.
  */
@tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
class ArticlesSuite extends munit.FunSuite:

  private val existing = Article(
    slug = Article.Slug("sea_peoples"),
    title = Article.Title("The Sea Peoples"),
    kind = Article.KindValue("concept"),
    body = Article.Body("# The Sea Peoples\n\nMedinet Habu [[cline2014_year]]."),
    summary = Some(Article.SummaryText("A loose label.")),
    tags = List(Article.Tags("collapse"), Article.Tags("levant")),
    regions = List(Article.Regions("Levant")),
    period = Some(Period(Year(-1220), Year(-1100))),
    updatedAt = Some(Article.UpdatedAt("2026-08-25T10:00:00.000000Z"))
  )

  // ── kinds ────────────────────────────────────────────────────────────────────────────────────
  test("a wiki directory maps to the singular kind it holds"):
    assertEquals(Article.kindOfDir("concepts"), "concept")
    assertEquals(Article.kindOfDir("myths"), "myth")
    assertEquals(Article.kindOfDir("Reports"), "report")
    assertEquals(Article.kindOfDir("timeline"), "timeline") // already singular, and never "timelin"
    assertEquals(Article.kindOfDir("regions"), "region")

  // ── the Markdown surface (MCP, CLI and — through flexmark — the HTML page) ───────────────────
  private def view(body: Article.Body, backs: List[Backlink] = Nil, cited: List[CitedSource] = Nil) =
    Article.View(
      Article.Row(
        Article.Slug("sea_peoples"),
        Article.Title("The Sea Peoples"),
        Article.Kind.Wire("concept"),
        body,
        Some(Article.SummaryText("A lede.")),
        List(Article.Tags("collapse")),
        List(Article.Regions("Levant")),
        Some(Year(-1220)),
        Some(Year(-1100))
      ),
      backs,
      cited
    )

  test("the metadata line goes UNDER the article's own title, never above it"):
    val md = ArticleMarkdown.article(view(Article.Body("# The Sea Peoples\n\nprose")))
    assertEquals(
      md,
      "# The Sea Peoples\n\n_concept · [Levant](/#place=Levant) · 1220 BCE–1100 BCE · " +
        "[collapse](/#tag=collapse)_\n\nprose"
    )

  test("a body with no heading of its own gets one from the title"):
    val md = ArticleMarkdown.article(view(Article.Body("prose only")))
    assert(md.startsWith("# The Sea Peoples\n\n_concept"), md)
    assert(md.endsWith("prose only"), md)

  test("backlinks and the cited-sources footer render as wikilinks the page can resolve"):
    val md = ArticleMarkdown.article(
      view(
        Article.Body("# T\n\nprose"),
        backs = List(
          Backlink(Backlink.Kind("article"), Backlink.Id("bronze_age_collapse"), Some(Backlink.Title("LBA Collapse")))
        ),
        cited = List(
          CitedSource(
            Citekey("cline2014_year"),
            (Some("1177 B.C.")).map(Title.apply),
            (Some(2014)).map(Year.apply),
            Some(Source.Status.Foundational)
          ),
          CitedSource(Citekey("zz_ghost"), None, None, None)
        )
      )
    )
    assert(md.contains("## Backlinks (1)\n\n- [[bronze_age_collapse]] — LBA Collapse"), md)
    assert(md.contains("- [[cline2014_year]] — 2014 · _1177 B.C._ · **foundational**"), md)
    assert(md.contains("_(not in the corpus)_"), "a dangling citation is shown, not dropped: " + md)

  test("no backlinks and no citations means no empty sections"):
    val md = ArticleMarkdown.article(view(Article.Body("# T\n\nprose")))
    assert(!md.contains("Backlinks") && !md.contains("Sources cited"), md)

  test("list renders slug, title, meta and the page size against the total"):
    val row = Article.Summary(
      Article.Slug("sea_peoples"),
      Article.Title("The Sea Peoples"),
      Article.Kind.Wire("concept"),
      Some(Article.SummaryText("A lede.")),
      List(Article.Tags("collapse")),
      List(Article.Regions("Levant")),
      Some(Year(-1220)),
      Some(Year(-1100))
    )
    assert(ArticleMarkdown.list(Article.List(RowCount(1), List(row))).startsWith("### 1 article(s)"))
    assert(ArticleMarkdown.list(Article.List(RowCount(9), List(row))).startsWith("### 1 of 9 article(s)"))
    assertEquals(ArticleMarkdown.list(Article.List(RowCount(0), Nil)), "_No matching articles._")

  test("a cut article list carries the offset page fields and says where the next page starts"):
    val row = Article.Summary(
      Article.Slug("sea_peoples"),
      Article.Title("The Sea Peoples"),
      Article.Kind.Wire("concept"),
      None,
      Nil,
      Nil,
      None,
      None
    )
    val first = Article.List.of(Article.List.Total(9), List(row, row), UnreadPage.Offset(0))
    assertEquals(((first.offset.value: Int), first.next.map(n => (n.value: Int))), (0, Some(2)))
    assert(
      ArticleMarkdown.list(first).endsWith("_showing 1–2 of 9 — next: offset=2 — full set: limit=9_"),
      ArticleMarkdown.list(first)
    )
    val last = Article.List.of(Article.List.Total(9), List(row), UnreadPage.Offset(8))
    assertEquals(last.next, None)
    assert(
      ArticleMarkdown
        .list(Article.List.of(Article.List.Total(9), Nil, UnreadPage.Offset(20)))
        .contains("offset=20 is past the end")
    )

  // ── section-targeted append (A16) ───────────────────────────────────────────────────────────

  test("a body that opens with `## Summary` supplies the lede"):
    val body = Article.Body("## Summary\n\n*Hephaestus is the divine craftsman.*\n\n## Evidence\n\nMore.")
    assertEquals(Article.lede(body), Some("Hephaestus is the divine craftsman."))

  // #366: the page showed "mystery_cults, greek_religion, …" verbatim under the title
  test("the line under an article's title shows readable tag and region links, not raw snake_case"):
    val line = ArticleMarkdown.metaLine(
      "concept",
      List("Greece", "Near East"),
      "1500 BCE – 400",
      List("mystery_cults", "ergot_hypothesis")
    )
    assertEquals(
      line,
      "_concept · [Greece](/#place=Greece), [Near East](/#place=Near%20East) · 1500 BCE – 400 · " +
        "[mystery cults](/#tag=mystery_cults), [ergot hypothesis](/#tag=ergot_hypothesis)_"
    )
    assertEquals(ArticleMarkdown.metaLine("", Nil, "", Nil), "")
