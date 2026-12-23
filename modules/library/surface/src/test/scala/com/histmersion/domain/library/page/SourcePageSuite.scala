package com.histmersion
package domain.library.page

import api.kernel.creator.Creation
import api.kernel.time.Year
import api.library.Citekey as WireCitekey
import api.library.citations.Edge as WireEdge
import api.library.findings.Finding as WireFinding
import api.library.sources.Source as WireSource
import domain.library.sources.Source
import kernel.Newtype
import kernel.boundary.markdown.MarkdownHtml
import kernel.boundary.text.Show.shown

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.net.URLEncoder
import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Instant, LocalDate}
import java.util.UUID

import scala.util.matching.Regex

final class SourcePageSuite extends FunSuite:
  import SourcePageSuite.*

  private def all(pattern: Regex, markup: String): Vector[String] =
    pattern.findAllMatchIn(markup).flatMap(found => Option(found.group(1))).toVector

  private def escapes(markup: String, raw: String*): Unit =
    raw.foreach(text => assert(!markup.contains(text), s"unescaped $text in $markup"))

  private def escaped(text: String): String =
    text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

  private def formEncoded(text: String): String = URLEncoder.encode(text, UTF_8)

  private def encoded(text: String): String = formEncoded(text).replace("+", "%20")

  test("chips: each value once, trimmed, the stored value in the link, underscores read as spaces"):
    val markup = SourcePage.Chip.Tag.all(Vector("sea_peoples", " trade & \"routes\" ", "", "sea_peoples")).markup
    val values = Vector("sea_peoples", "trade & \"routes\"")
    assertEquals(all("""data-value="([^"]*)"""".r, markup), values.map(escaped))
    assertEquals(all("""href="([^"]*)"""".r, markup), values.map(value => "/#tag=" + encoded(value)))
    assertEquals(all(""">([^<]+)</a>""".r, markup), values.map(value => escaped(value.replace('_', ' '))))
    escapes(markup, "\"routes\"", " & ")

  test("statuses: one badge for each standing, its class and its title naming the same word"):
    val badges = WireSource.Status.values.toVector.map(SourcePage.status(_).markup)
    val words = badges.map(badge => all("""st-([a-z]+)""".r, badge))
    assert(words.forall(_.size == 1), words)
    assertEquals(words.flatten.distinct.size, badges.size)
    badges.zip(words.flatten).foreach((badge, word) => assert(badge.contains(s"($word)"), badge))
    assertEquals(badges.map(badge => all(""">([^<]+)</span>""".r, badge)).distinct.size, badges.size)

  test("confidences: one badge for each confidence, its class, title and word agreeing, each icon its own"):
    val badges = WireFinding.Confidence.values.toVector.map(SourcePage.confidence(_).markup)
    badges.foreach { badge =>
      val word = all("""conf-badge conf-([a-z]+)""".r, badge)
      assertEquals(word.size, 1, badge)
      assert(badge.contains(s"""title="${word.head} confidence""""), badge)
      assert(badge.contains(s">${word.head}</span></span>"), badge)
    }
    assertEquals(badges.map(badge => all("""(<svg.*</svg>)""".r, badge)).distinct.size, badges.size)

  test("identifiers: the DOI as a resolver link, else the citekey"):
    val doi = SourcePage.identifier(cline, resolver).markup
    assert(doi.contains("""href="https://doi.org/10.1515/9781400849987""""), doi)
    assert(doi.contains(">10.1515/9781400849987</a>"), doi)
    assertEquals(SourcePage.identifier(anon, resolver).markup, """<code class="citekey">anon_tablets</code>""")

  test("readable: the first author's surname and the year, else the title"):
    assertEquals(SourcePage.readable(cline).shown, "Cline 2014")
    assertEquals(SourcePage.readable(anon).shown, "Ugarit tablets <RS 18.147> & \"letters\"")

  test("dangling: a link nothing answers to is marked, escaped text"):
    val markup = SourcePage.dangling(SourcePage.Label.of("<ghost> & \"x\"")).markup
    assert(markup.contains("class=\"dangling\""), markup)
    assert(markup.contains(escaped("<ghost> & \"x\"")), markup)
    escapes(markup, "<ghost>")

  test("findings: the escaped claim first, then confidence before place, period and significance"):
    val items = findings.map(SourcePage.finding(_).markup)
    items.zip(findings).foreach { (item, finding) =>
      assert(item.startsWith("<li class=\"finding\">"), item)
      assert(item.contains(escaped(finding.claim.shown)), item)
    }
    escapes(items.head, "<sea raiders>")
    assert(items.head.contains("primary topic"), items.head)
    assert(items(1).endsWith("A claim with no place</div></li>"), items(1))
    assert(items(2).indexOf("conf-contested") < items(2).indexOf("Hatti"), items(2))
    assert(items.head.indexOf("conf-medium") < items.head.indexOf("primary topic"), items.head)

  test("match nav: nothing without a match, the count and a link to the first otherwise"):
    val navs = Vector(0, 1, 7).map(count => SourcePage.matches(SourcePage.Matches.of(count)).markup)
    assertEquals(navs.head, "")
    assert(navs(1).contains("data-matches=\"1\"") && navs(1).contains("1 match ·"), navs(1))
    assert(navs(2).contains("data-matches=\"7\"") && navs(2).contains("7 matches ·"), navs(2))
    assert(navs.drop(1).forall(_.contains("href=\"#hl1\"")), navs)

  test("toggles: show the whole text, or hide it keeping the search"):
    val show = SourcePage.toggle(WireCitekey("abc_d"), SourcePage.Full.SummaryOnly, None).markup
    val hide =
      SourcePage.toggle(WireCitekey("abc_d"), SourcePage.Full.Full, Some(SourcePage.Query("q&a \"x\""))).markup
    assertEquals(all("""href="([^"]*)"""".r, show), Vector("/source/abc_d?full=true"))
    assertEquals(all("""href="([^"]*)"""".r, hide), Vector("/source/abc_d?q=" + formEncoded("q&a \"x\"")))

  test("the source page: escaped heading, byline, notes, findings, then the text with its links resolved"):
    val markup =
      SourcePage.drawn(page(SourcePage.Text.Shown(SourcePage.Prose.of(body)), withQuery), rendering).markup
    val heading = markup.indexOf(s"<h1>${escaped(cline.title.shown)}</h1>")
    val listed = markup.indexOf("Findings (3)")
    val text = markup.indexOf("The text, citing")
    assert(heading >= 0 && heading < listed && listed < text, markup)
    escapes(markup, "<after>", "<Co>", "<sea raiders>")
    assert(markup.contains("""href="/source/drews1993_end">Drews 1993</a>"""), markup)
    assert(markup.contains("""<span class="dangling" title="unresolved link">nothing here</span>"""), markup)
    assert(markup.contains("""src="/source/cline2014_year/assets/fig_1.png""""), markup)
    assert(markup.contains("""src="/source/cline2014_year/assets/map.png""""), markup)
    assert(markup.contains("<td>1</td><td>2</td>"), markup)
    assert(markup.contains("""href="https://example.org/?a=1&amp;b=2""""), markup)

  test("the source page with its text hidden offers the text and shows none of it"):
    val markup = SourcePage.drawn(page(SourcePage.Text.Hidden, withoutQuery), rendering).markup
    assert(markup.contains("Findings (3)"), markup)
    assert(!markup.contains("The text, citing"), markup)
    assert(markup.contains("""href="/source/cline2014_year?full=true""""), markup)

  test("the source page when no text is stored shows the rest and no text"):
    val markup = SourcePage.drawn(page(SourcePage.Text.Missing, withQuery), rendering).markup
    assert(markup.contains("Findings (3)"), markup)
    assert(!markup.contains("The text, citing"), markup)
    assert(!markup.contains("?full=true"), markup)

  test("a search marks the page's text, never its markup, and leads with the count"):
    val drawn = SourcePage.drawn(page(SourcePage.Text.Hidden, withoutQuery), rendering)
    val marked = SourcePage.highlighted(drawn, Some(SourcePage.Query("  Ugarit ")))
    assert(
      marked.markup.startsWith(
        """<p class="toggle" data-matches="4">4 matches · <a href="#hl1">"""
      ),
      marked.markup
    )
    assert(marked.markup.contains("""<div><mark id="hl2">Ugarit</mark> destroyed"""), marked.markup)
    assert(
      marked.markup.contains("""data-ck="anon_tablets" href="/source/anon_tablets"><mark id="hl1">"""),
      marked.markup
    )
    assertEquals(SourcePage.highlighted(drawn, Some(SourcePage.Query("   "))), drawn)
    assertEquals(SourcePage.highlighted(drawn, Some(SourcePage.Query("or -ugarit"))), drawn)

object SourcePageSuite:
  object Moment extends Newtype[Instant, Pure]:
    def at(text: String): T = carry(Instant.parse(text))

  object Day extends Newtype[LocalDate, Pure]:
    def of(text: String): T = carry(LocalDate.parse(text))

  object Id extends Newtype[UUID, Pure]:
    def of(text: String): T = carry(UUID.fromString(text))

  def resolver: Source.Doi.Resolver = Source.Doi.Resolver("https://doi.org/")

  def creation: Creation = Creation(Creation.Kind.Unknown, None, None, None, None, None)

  def listed(
      citekey: WireCitekey,
      doi: Option[WireSource.Doi],
      authors: Vector[WireSource.Author],
      year: Option[Year],
      title: WireSource.Title,
      status: WireSource.Status
  ): WireSource.Detail =
    WireSource.Detail(
      citekey = citekey,
      uid = WireSource.Uid.lift.carried(Id.of("0193a000-0000-7000-8000-000000000001")),
      title = title,
      authors = authors,
      doi = doi,
      year = year,
      venue = None,
      status = status,
      topics = Vector.empty,
      regions = Vector.empty,
      tags = Vector.empty,
      periodStart = None,
      periodEnd = None,
      summary = None,
      notes = None,
      provenance = None,
      ocrMarkdown = None,
      creator = creation,
      createdAt = WireSource.Added.lift.carried(Day.of("2026-01-02")),
      updatedAt = WireSource.At.lift.carried(Moment.at("2026-01-02T03:04:05Z")),
      origin = WireSource.Origin.lift.carried(Id.of("0193a000-0000-7000-8000-000000000002"))
    )

  def cline: WireSource.Detail = listed(
    citekey = WireCitekey("cline2014_year"),
    doi = Some(WireSource.Doi("10.1515/9781400849987")),
    authors = Vector(WireSource.Author("Eric H. Cline")),
    year = Some(Year(2014L)),
    title = WireSource.Title("1177 BC: The Year \"Civilization\" Collapsed & <after>"),
    status = WireSource.Status.Current
  )

  def drews: WireSource.Detail = listed(
    citekey = WireCitekey("drews1993_end"),
    doi = None,
    authors = Vector(WireSource.Author("Robert Drews")),
    year = Some(Year(1993L)),
    title = WireSource.Title("The End of the Bronze Age"),
    status = WireSource.Status.Contested
  )

  def anon: WireSource.Detail = listed(
    citekey = WireCitekey("anon_tablets"),
    doi = None,
    authors = Vector.empty,
    year = None,
    title = WireSource.Title("Ugarit tablets <RS 18.147> & \"letters\""),
    status = WireSource.Status.Superseded
  )

  def topicSlug: Linked.Slug = Linked.Slug("bronze_age_collapse")

  def topicTitle: Linked.Title = Linked.Title("The Bronze Age \"Collapse\" & after")

  def rendering: SourcePage.Rendering = SourcePage.Rendering(
    prose = MarkdownHtml.tables,
    resolver = resolver,
    links = Linked.Lookup(
      Map(
        Linked.Target("cline2014_year") -> Linked.ToSource(cline),
        Linked.Target("cline2014") -> Linked.ToSource(cline),
        Linked.Target("drews1993_end") -> Linked.ToSource(drews),
        Linked.Target("anon_tablets") -> Linked.ToSource(anon),
        Linked.Target("bronze_age_collapse") -> Linked.ToArticle(topicSlug, topicTitle)
      )
    )
  )

  def finding(
      claim: WireFinding.Claim,
      region: Option[WireFinding.Region],
      at: Option[(WireFinding.Degrees, WireFinding.Degrees)],
      start: Option[Year],
      end: Option[Year],
      periodName: Option[WireFinding.PeriodName],
      confidence: Option[WireFinding.Confidence],
      significance: Option[WireFinding.Significance]
  ): WireFinding =
    WireFinding(
      uid = WireFinding.Uid.lift.carried(Id.of("0193a000-0000-7000-8000-000000000003")),
      claim = claim,
      regionName = region,
      lat = at.map(_._1),
      lon = at.map(_._2),
      periodStart = start,
      periodEnd = end,
      periodName = periodName,
      tags = Vector.empty,
      confidence = confidence,
      significance = significance,
      creator = creation,
      createdAt = None
    )

  def findings: Vector[WireFinding] = Vector(
    finding(
      claim = WireFinding.Claim("Ugarit destroyed \"by fire\" & <sea raiders>"),
      region = Some(WireFinding.Region("north_levant")),
      at = Some(WireFinding.Degrees(35.60) -> WireFinding.Degrees(35.78)),
      start = Some(Year(-1190L)),
      end = Some(Year(-1185L)),
      periodName = Some(WireFinding.PeriodName("late_bronze_age")),
      confidence = Some(WireFinding.Confidence.Medium),
      significance = Some(WireFinding.Significance.PrimaryTopic)
    ),
    finding(
      claim = WireFinding.Claim("A claim with no place"),
      region = None,
      at = None,
      start = None,
      end = None,
      periodName = None,
      confidence = None,
      significance = None
    ),
    finding(
      claim = WireFinding.Claim("Contested"),
      region = Some(WireFinding.Region("Hatti")),
      at = None,
      start = Some(Year(-1200L)),
      end = None,
      periodName = None,
      confidence = Some(WireFinding.Confidence.Contested),
      significance = None
    )
  )

  def body: String =
    "# 1177 BC\n\nThe text, citing [[drews1993_end]].\n\n![Map](figures/map.png)\n\n| a | b |\n|---|---|\n| 1 | 2 |"

  def withQuery: Option[SourcePage.Query] = Some(SourcePage.Query("sea & \"peoples\""))

  def withoutQuery: Option[SourcePage.Query] = None

  def page(text: SourcePage.Text, query: Option[SourcePage.Query]): SourcePage =
    SourcePage(
      source = WireSource.Detail(
        citekey = cline.citekey,
        uid = cline.uid,
        title = cline.title,
        authors = cline.authors,
        doi = cline.doi,
        year = cline.year,
        venue = Some(WireSource.Venue("Princeton UP & <Co>")),
        status = cline.status,
        topics = Vector(WireSource.Topic("bronze_age_collapse"), WireSource.Topic("trade & \"routes\"")),
        regions = Vector(WireSource.Region("Levant")),
        tags = Vector(WireSource.Tag("sea_peoples")),
        periodStart = Some(Year(-1250L)),
        periodEnd = Some(Year(-1100L)),
        summary = Some(
          WireSource.Summary(
            "A synthesis of [[drews1993_end]] and [[anon_tablets]], see [[bronze_age_collapse|the article]] and " +
              "[[nothing_here]]. A <b>bold</b> & \"quoted\" word.\n\n![Figure 1](figures/fig_1.png)"
          )
        ),
        notes = Some(
          WireSource.Notes(
            "Notes with a [link](https://example.org/?a=1&b=2) and an ![image](https://example.org/i.png)."
          )
        ),
        provenance = None,
        ocrMarkdown = None,
        creator = cline.creator,
        createdAt = cline.createdAt,
        updatedAt = cline.updatedAt,
        origin = cline.origin
      ),
      findings = findings,
      cites = Vector(
        Citation.ToSource(drews, WireEdge.Kind.Challenges),
        Citation.ToSource(anon, WireEdge.Kind.References),
        Citation.Unresolved(WireEdge.Name("ghost2019_x"), WireEdge.Kind.SupersededBy)
      ),
      citedBy = Vector(
        Citation.ToArticle(slug = topicSlug, title = topicTitle, kind = None),
        Citation.ToArticle(slug = topicSlug, title = topicTitle, kind = Some(WireEdge.Kind.Cites))
      ),
      text = text,
      query = query
    )
