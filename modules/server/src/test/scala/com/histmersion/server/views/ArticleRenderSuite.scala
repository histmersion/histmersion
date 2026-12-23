package com.histmersion
package server.views

import api.kernel.creator.Creation
import api.kernel.time.Year as WireYear
import api.library.Citekey as WireCitekey
import api.library.formatting.{FormatIssue, FormatRule}
import api.library.sources.Source as WireSource
import api.research.articles.{Article as WireArticle, Backlink, Review, Slug as WireSlug}
import domain.kernel.time.Year
import domain.library.{Citekey, LibraryControllers}
import domain.library.sources.Source
import domain.research.articles.Article
import kernel.Newtype
import kernel.boundary.markdown.MarkdownHtml
import server.ServerPagesSuite

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Instant

import scala.util.Try

final class ArticleRenderSuite extends FunSuite:
  private object Moment extends Newtype[Instant, Pure]:
    def at(text: String): T = carry(Instant.parse(text))

  private def source(
      citekey: Citekey,
      title: Source.Title,
      authors: Vector[Source.Author],
      year: Option[Year],
      status: Source.Status,
      doi: Option[Source.Doi]
  ): WireSource.Detail =
    LibraryControllers.wire(
      ServerPagesSuite.tell
        .modify(_.citekey)
        .setTo(citekey)
        .modify(_.title)
        .setTo(title)
        .modify(_.authors)
        .setTo(authors)
        .modify(_.year)
        .setTo(year)
        .modify(_.status)
        .setTo(status)
        .modify(_.doi)
        .setTo(doi),
      None
    )

  private def cline: WireSource.Detail = source(
    Citekey("cline2014_year"),
    Source.Title("1177 BC: The Year \"Civilization\" Collapsed & <after>"),
    Vector(Source.Author("Eric H. Cline")),
    Some(Year(2014L)),
    Source.Status.Current,
    Some(Source.Doi("10.1515/9781400849987"))
  )

  private def drews: WireSource.Detail = source(
    Citekey("drews1993_end"),
    Source.Title("The End of the Bronze Age"),
    Vector(Source.Author("Robert Drews")),
    Some(Year(1993L)),
    Source.Status.Contested,
    None
  )

  private def anon: WireSource.Detail = source(
    Citekey("anon_tablets"),
    Source.Title("Ugarit tablets <RS 18.147> & \"letters\""),
    Vector.empty,
    None,
    Source.Status.Superseded,
    None
  )

  private def links: ArticleLinks = ArticleLinks(
    Map(
      Article.Target("cline2014") -> ArticleLinks.Target.Source(cline),
      Article.Target("cline2014_year") -> ArticleLinks.Target.Source(cline),
      Article.Target("drews1993_end") -> ArticleLinks.Target.Source(drews),
      Article.Target("anon_tablets") -> ArticleLinks.Target.Source(anon),
      Article.Target("bronze_age_collapse") -> ArticleLinks.Target
        .Article(WireSlug("bronze_age_collapse"), WireArticle.Title("The Bronze Age \"Collapse\" & after"))
    )
  )

  private def body: WireArticle.Body = WireArticle.Body(
    "# The Sea \"Peoples\" & <others>\n\n" +
      "Drews argued it [[drews1993_end]]; Cline disagreed [[cline2014]], again [[drews1993_end]]. The tablets\n" +
      "[[anon_tablets]] and [[bronze_age_collapse]] and [[ghost]]. A <b>bold</b> & \"quoted\" word.\n\n" +
      "| a | b |\n|:--|--:|\n| 1 | 2 |\n\n## Not used\n\n- **[[cline2014_year]]**: already cited above.\n\n" +
      "## Sources\n\n- [[drews1993_end]]\n"
  )

  private def issues: Vector[FormatIssue] = Vector(
    FormatIssue(
      FormatRule.UnclosedFence,
      FormatIssue.Severity.Error,
      FormatIssue.Field.Summary,
      FormatIssue.Line(3),
      FormatIssue.Column(1),
      FormatIssue.Excerpt("```scala & <b>"),
      FormatIssue.Message("the fence is never closed: the rest reads as \"code\""),
      None
    ),
    FormatIssue(
      FormatRule.IndentedCode,
      FormatIssue.Severity.Warning,
      FormatIssue.Field.Body,
      FormatIssue.Line(7),
      FormatIssue.Column(1),
      FormatIssue.Excerpt(""),
      FormatIssue.Message("indented four spaces"),
      Some(FormatIssue.Fix("dedent"))
    )
  )

  private def shown: WireArticle.Shown = WireArticle.Shown(
    article = WireArticle.Row(
      slug = WireSlug("sea_peoples"),
      title = WireArticle.Title("The Sea Peoples & <others>"),
      kind = WireArticle.Kind("concept"),
      body = body,
      summary = None,
      tags = Vector(WireArticle.Tag("sea_peoples"), WireArticle.Tag("trade & \"routes\"")),
      regions = Vector(WireArticle.Region("Levant")),
      periodStart = Some(WireYear(-1200L)),
      periodEnd = Some(WireYear(-1150L)),
      updatedAt = WireArticle.At.lift.carried(ServerPagesSuite.tell.updated),
      uid = WireArticle.Uid.lift.carried(ServerPagesSuite.tell.uid),
      creator = Creation(Creation.Kind.Unknown, None, None, None, None, None),
      createdAt = None
    ),
    backlinks = Vector(
      Backlink(Backlink.Id("bronze_age_collapse"), Backlink.Referrer.Article, WireArticle.Title("Collapse & after")),
      Backlink(Backlink.Id("cline2014_year"), Backlink.Referrer.Source, WireArticle.Title("cline2014 year"))
    ),
    sourcesCited = Vector(cline, drews).map(source =>
      WireArticle
        .Cited(source.citekey, Some(source.title), source.year, Some(source.status), source.authors, source.doi)
    ) :+
      WireArticle.Cited(WireCitekey("missing2001_x"), None, None, None, Vector.empty, None),
    formatting = issues,
    coverage = None
  )

  private def finding(
      id: Review.Finding.Id,
      reviewer: Review.Reviewer,
      kind: Review.Finding.Kind,
      where: Review.Finding.Where,
      problem: Review.Finding.Issue,
      fate: Review.Fate
  ): Review.Finding =
    val closed = fate == Review.Fate.Rejected
    Review.Finding(
      id,
      reviewer,
      Review.Severity.Major,
      kind,
      where,
      problem,
      Review.Finding.Fix(""),
      Review.Finding.Quote(""),
      fate,
      if closed then Review.Finding.Note("the record supports it") else Review.Finding.Note(""),
      Option.when(closed)(Review.Finding.Closer("fixer")),
      closedRound = Option.when(closed)(Review.Number(1)),
      closedRunNumber = Option.when(closed)(Review.Number(1)),
      reopened = Review.Count(0),
      deferred = Review.Finding.Deferred.open
    )

  private def review: Review = Review(
    slug = WireSlug("sea_peoples"),
    badge = Review.Badge(
      Review.State.MajorsOpen,
      Review.Label("1 major open"),
      Review.Detail("Reviewed: 1 MAJOR finding is still open & \"unresolved\"."),
      Review.Count(1),
      Review.Count(0),
      Review.Count(2),
      Review.Count(1),
      Some(Review.Number(1))
    ),
    outcome = None,
    updatedAt = None,
    rounds = Vector(
      Review.Round(
        Review.Run("run-a"),
        Review.Number(1),
        Review.Number(1),
        Some(Review.At.lift.carried(Moment.at("2026-10-01T10:00:00Z"))),
        Vector(
          finding(
            Review.Finding.Id("R1"),
            Review.Reviewer.Rules,
            Review.Finding.Kind("decorative-citation"),
            Review.Finding.Where("Background ¶2"),
            Review.Finding.Issue("a <cited> claim & \"more\""),
            Review.Fate.Rejected
          ),
          finding(
            Review.Finding.Id("S1"),
            Review.Reviewer.Skeptic,
            Review.Finding.Kind("omitted-critique"),
            Review.Finding.Where(""),
            Review.Finding.Issue("the 2019 critique is missing"),
            Review.Fate.Open
          )
        )
      )
    ),
    goals = Vector(
      Review.Goal(
        Review.Goal.Slug("sea-peoples-goal"),
        Review.Goal.Title("The Sea Peoples & the \"collapse\""),
        Review.Goal.Stage.Compiled
      )
    ),
    approvals = Vector.empty
  )

  private def drawn(page: ArticlePage): String =
    page.drawn(links, MarkdownHtml.tables, Source.Doi.Resolver("https://doi.org/")).markup

  private def ordered(page: String, parts: Vector[String]): Unit =
    val at = parts.map(part => part -> page.indexOf(part))
    at.foreach((part, index) => assert(index >= 0, s"missing $part in $page"))
    assertEquals(at.map(_._2), at.map(_._2).sorted, page)

  test("the article page orders heading, metadata, notice, prose, backlinks and footer, escaping every value"):
    val page = drawn(ArticlePage(shown, None))
    assert(page.startsWith("<h1>The Sea &quot;Peoples&quot; &amp; &lt;others&gt;</h1>"), page)
    ordered(
      page,
      Vector(
        "<h1>",
        "<p class=\"article-meta-line\">concept · ",
        "<details class=\"format-notice has-errors\">",
        "<div class=\"reading\">",
        "<h2>Backlinks (2)</h2>",
        "<h2 id=\"sources-cited\">Sources cited (4)</h2>"
      )
    )
    Vector(
      "href=\"/#place=Levant\">Levant</a>",
      "1200 BCE–1150 BCE",
      "data-value=\"sea_peoples\" href=\"/#tag=sea_peoples\">sea peoples</a>",
      "data-value=\"trade &amp; &quot;routes&quot;\" href=\"/#tag=trade%20%26%20%22routes%22\">trade &amp; &quot;routes&quot;</a>",
      "2 formatting problems",
      "<code class=\"fi-excerpt\">```scala &amp; &lt;b&gt;</code>",
      "repairs 1 of them",
      "<span class=\"dangling\" title=\"unresolved link\">ghost</span>",
      "<a class=\"art-ref\" data-slug=\"bronze_age_collapse\" href=\"/article/bronze_age_collapse\">The Bronze Age &quot;Collapse&quot; &amp; after</a>",
      "A <b>bold</b> &amp; &quot;quoted&quot; word.",
      "<th align=\"left\">a</th><th align=\"right\">b</th>",
      "href=\"/article/bronze_age_collapse\">Collapse &amp; after</a>",
      "href=\"/source/cline2014_year\">cline2014 year</a>",
      "<span class=\"dangling\" title=\"unresolved link\">missing2001_x</span> <span class=\"muted\">not in the corpus</span>"
    ).foreach(part => assert(page.contains(part), s"missing $part in $page"))
    assert(!page.contains("<h2>Sources</h2>"), page)
    assert(!page.contains("article-review-line") && !page.contains("review-history"), page)

  test("citations are numbered once per source in first-appearance order, the footer following that numbering"):
    val page = drawn(ArticlePage(shown, None))
    val prose = page.substring(page.indexOf("<div class=\"reading\">"), page.indexOf("<h2>Backlinks"))
    val jumps = "href=\"#cite-([0-9]+)\"".r.findAllMatchIn(prose).map(_.group(1)).toVector
    assertEquals(jumps, Vector("1", "2", "1", "3"))
    ordered(
      prose,
      Vector(
        "data-ck=\"drews1993_end\" href=\"/source/drews1993_end\">Drews 1993</a>",
        "data-ck=\"cline2014_year\" data-doi=\"10.1515/9781400849987\" href=\"/source/cline2014_year\">Cline 2014</a>",
        "href=\"/source/anon_tablets\">Ugarit tablets &lt;RS 18.147&gt; &amp; &quot;letters&quot;</a>"
      )
    )
    val footer = page.substring(page.indexOf("<h2 id=\"sources-cited\">"))
    ordered(
      footer,
      Vector(
        "<li id=\"cite-1\"><a class=\"src-ref\" data-ck=\"drews1993_end\"",
        "<i>The End of the Bronze Age</i> <span class=\"status-badge st-contested\"",
        "<code class=\"citekey\">drews1993_end</code>",
        "<li id=\"cite-2\"><a class=\"src-ref\" data-ck=\"cline2014_year\"",
        "<i>1177 BC: The Year &quot;Civilization&quot; Collapsed &amp; &lt;after&gt;</i>",
        "<a class=\"doi\" href=\"https://doi.org/10.1515/9781400849987\" rel=\"noopener\">",
        "<li id=\"cite-3\"><a class=\"src-ref\" data-ck=\"anon_tablets\"",
        "<span class=\"status-badge st-superseded\"",
        "missing2001_x"
      )
    )
    val bare = drawn(ArticlePage(shown.modify(_.sourcesCited).setTo(Vector.empty), None))
    assert(bare.contains("<h2 id=\"sources-cited\">Sources cited (3)</h2>"), bare)
    assert(!bare.contains("missing2001_x"), bare)
    assert(bare.contains("<h2>Sources</h2>"), bare)

  test("the review history lists each round and finding with its outcome; a goal links with its stage badge"):
    val history = ArticleReview(review).history.markup
    ordered(
      history,
      Vector(
        "<summary>Review history: 2 findings over 1 run, 1 still open</summary>",
        "<h3>Run 1, round 1 <span class=\"muted\">· run started 2026-10-01 10:00 UTC</span></h3>",
        "<li class=\"review-finding outcome-rejected\"><span class=\"review-sev sev-major\">major</span> <b>R1</b>",
        "rules reviewer · decorative-citation · Background ¶2</span> — a &lt;cited&gt; claim &amp; &quot;more&quot;",
        "rejected by fixer in run 1, round 1: the record supports it",
        "<li class=\"review-finding outcome-open\"><span class=\"review-sev sev-major\">major</span> <b>S1</b>",
        "<span class=\"muted\">skeptic · omitted-critique</span> — the 2019 critique is missing",
        "<div class=\"review-outcome\">open</div>"
      )
    )
    val goal = ArticleReview.goal(review.goals(0)).markup
    assert(goal.startsWith("<a class=\"goal-ref\" href=\"/research/goals/sea-peoples-goal\""), goal)
    assert(goal.contains("<span class=\"job-state goal-status state-compiled\""), goal)
    assert(goal.contains("The Sea Peoples &amp; the &quot;collapse&quot;</a>"), goal)
    assert(Try(readFromString[Review.Goal.Stage]("\"no-such-stage\"")).isFailure)

  test("a trailing Sources list is removed only with a footer; prose under Sources and later sections survive"):
    val prose = WireArticle.Body("# Title\n\nText.\n\n## Sources\n\nA paragraph.\n\n## After\n\nAfter.")
    assertEquals(WireArticle.Body.withoutSources(prose), prose)
    assertEquals(
      WireArticle.Body.withoutSources(WireArticle.Body("Text.\n\n## References\n\n- [[a_b]]")),
      WireArticle.Body("Text.")
    )

  test("numbering deduplicates aliases in first-appearance order and explicit labels are escaped"):
    val body = Article.Body("[[cline2014|<b>own</b>]] [[drews1993_end]] [[cline2014_year]] ![[anon_tablets]]")
    val numbers = links.numbering(body)
    assertEquals(numbers.keySet, Set(cline.citekey, drews.citekey))
    val written = links.rewritten(body, numbers)
    val html = MarkdownHtml.tables.html(written).markup
    assert(html.contains("&lt;b&gt;own&lt;/b&gt;"), html)
    assertEquals("href=\"#cite-1\"".r.findAllIn(html).size, 2)
    assertEquals("href=\"#cite-2\"".r.findAllIn(html).size, 1)

  test("a blank backlink title falls back to its readable id"):
    val page = ArticlePage(
      shown
        .modify(_.backlinks)
        .setTo(
          Vector(
            Backlink(Backlink.Id("other_article"), Backlink.Referrer.Article, WireArticle.Title(""))
          )
        ),
      None
    )
    assert(drawn(page).contains("href=\"/article/other_article\">other article</a>"))

  test("an empty level-one heading keeps the article's metadata title"):
    val page = ArticlePage(shown.modify(_.article.body).setTo(WireArticle.Body("# \n\nText.")), None)
    assert(drawn(page).startsWith("<h1>The Sea Peoples &amp; &lt;others&gt;</h1>"))

  test("footer bylines omit an absent year and retain a year without an author"):
    val undated = cline.modify(_.year).setTo(None)
    val anonymous = drews.modify(_.authors).setTo(Vector.empty)
    val lookup = ArticleLinks(
      links.found
        .updated(Article.Target("cline2014_year"), ArticleLinks.Target.Source(undated))
        .updated(Article.Target("cline2014"), ArticleLinks.Target.Source(undated))
        .updated(Article.Target("drews1993_end"), ArticleLinks.Target.Source(anonymous))
    )
    val page =
      ArticlePage(shown, None).drawn(lookup, MarkdownHtml.tables, Source.Doi.Resolver("https://doi.org/")).markup
    val footer = page.drop(page.indexOf("<h2 id=\"sources-cited\">"))
    assert(footer.contains("href=\"/source/cline2014_year\">Cline</a>"), footer)
    assert(footer.contains("href=\"/source/drews1993_end\">1993</a>"), footer)
