package com.histmersion.domain.library.page

import com.histmersion.api.kernel.Html
import com.histmersion.api.kernel.creator.Creation
import com.histmersion.api.kernel.time.Year
import com.histmersion.api.library.Citekey as WireCitekey
import com.histmersion.api.library.citations.Edge as WireEdge
import com.histmersion.api.library.findings.Finding as WireFinding
import com.histmersion.api.library.sources.Source as WireSource
import com.histmersion.domain.library.sources.Source
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.markdown.MarkdownHtml
import com.histmersion.kernel.boundary.text.Show.shown
import io.github.iltotore.iron.constraint.any.Pure
import java.time.{Instant, LocalDate}
import java.util.UUID
import munit.FunSuite
import scala.io.Source as Resource

final class PagesOracleSuite extends FunSuite:
  import PagesOracleSuite.*

  private val sections: Map[String, String] =
    val text = resource("oracle/pages/pages.txt")
    text
      .split("(?m)^== ")
      .toVector
      .filter(_.nonEmpty)
      .map { section =>
        val name = section.takeWhile(_ != '\n')
        name -> section.drop(name.length + 1).stripSuffix("\n").stripSuffix("\n")
      }
      .toMap

  private def master(name: String): String =
    withoutHooks(sections.getOrElse(name, fail(s"master's oracle has no section $name")))

  private def withoutHooks(text: String): String =
    text
      .replaceAll("""class="chip chip-[a-z]+"""", "class=\"chip\"")
      .replace("<div class=\"claim\">", "<div>")
      .replace("<span class=\"conf-text\">", "<span>")
      .replace("class=\"toggle match-nav\"", "class=\"toggle\"")
      .replace(" class=\"next-match\"", "")
      .replace("class=\"src-summary reading\"", "class=\"reading\"")
      .replace("class=\"reading src-body\"", "class=\"reading\"")

  private def withoutFormatNotice(text: String): String =
    text.replaceAll("""<details class="format-notice[^"]*">.*?</details>""", "")

  private def withPrimaryTopic(text: String): String =
    text.replace(
      """<span class="significance">key evidence</span>""",
      """<span class="significance">primary topic</span>"""
    )

  private def inner(page: String): String =
    page.substring(page.indexOf("<main id=\"page-content\">") + 24, page.indexOf("</main>"))

  private def joined(parts: Vector[Html]): String = parts.map(_.markup).mkString("\n")

  test("chips: each value once, trimmed, the stored value in the link, underscores read as spaces"):
    assertEquals(
      SourcePage.Chip.Tag.all(Vector("sea_peoples", " trade & \"routes\" ", "", "sea_peoples")).markup,
      master("chips")
    )

  test("statuses: a source's standing, its mark and its word"):
    assertEquals(joined(WireSource.Status.values.toVector.map(SourcePage.status)), master("statuses"))

  test("confidences: a finding's confidence, its icon and its word"):
    assertEquals(joined(WireFinding.Confidence.values.toVector.map(SourcePage.confidence)), master("confidences"))

  test("identifiers: the DOI as a resolver link, else the citekey"):
    assertEquals(
      joined(Vector(SourcePage.identifier(cline, resolver), SourcePage.identifier(anon, resolver))),
      master("identifiers")
    )

  test("readable: the short citation, else the title"):
    assertEquals(
      Vector(SourcePage.readable(cline), SourcePage.readable(anon)).map(_.shown).mkString("\n"),
      master("readable")
    )

  test("dangling: a link nothing answers to is marked text"):
    assertEquals(SourcePage.dangling(SourcePage.Label.of("<ghost> & \"x\"")).markup, master("dangling"))

  test("findings: the claim, then confidence, place, period and significance (a word of the model's)"):
    assertEquals(joined(findings.map(SourcePage.finding)), withPrimaryTopic(master("findings")))

  test("match nav: nothing without a match, the count and a link to the first otherwise"):
    assertEquals(
      joined(Vector(0, 1, 7).map(count => SourcePage.matches(SourcePage.Matches.of(count)))),
      master("match nav")
    )

  test("toggles: show the whole text, or hide it keeping the search"):
    assertEquals(
      joined(
        Vector(
          SourcePage.toggle(WireCitekey("abc_d"), SourcePage.Full.SummaryOnly, None),
          SourcePage.toggle(WireCitekey("abc_d"), SourcePage.Full.Full, Some(SourcePage.Query("q&a \"x\"")))
        )
      ),
      master("toggles")
    )

  test("the source page: master's page inside its shell, without the formatting notice (checks: M4)"):
    assertEquals(
      SourcePage.drawn(page(SourcePage.Text.Shown(SourcePage.Prose.of(body)), withQuery), rendering).markup,
      withPrimaryTopic(withoutFormatNotice(inner(master("source page"))))
    )

  test("the source page with its text hidden"):
    assertEquals(
      SourcePage.drawn(page(SourcePage.Text.Hidden, withoutQuery), rendering).markup,
      withPrimaryTopic(withoutFormatNotice(master("source page, its text hidden")))
    )

  test("the source page when no text is stored"):
    assertEquals(
      SourcePage.drawn(page(SourcePage.Text.Missing, withQuery), rendering).markup,
      withPrimaryTopic(master("source page, its text missing"))
    )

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

object PagesOracleSuite:
  def resource(name: String): String =
    val source = Resource.fromResource(name)
    try source.mkString
    finally source.close()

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
