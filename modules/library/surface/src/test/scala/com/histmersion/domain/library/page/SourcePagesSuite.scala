package com.histmersion
package domain.library.page

import api.library.Citekey as WireCitekey
import api.library.sources.Source as WireSource
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.problem.{Outcome, Problems}
import domain.kernel.time.Year
import domain.library.{Citekey, LibraryHandlersSuite, LibraryState}
import domain.library.citations.{Articles, CitationService, Cited, Edge}
import domain.library.findings.FindingService
import domain.library.sources.{ArticleMentions, Body, Source, SourceService}
import kernel.boundary.markdown.MarkdownHtml
import util.database.SharedState
import util.identity.{Ids, Record}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.Instant
import java.util.Random

final class SourcePagesSuite extends FunSuite:
  import SourcePagesSuite.*

  private def pages: SourcePages = pagesFor(tell)

  private def pagesFor(tell: Source): SourcePages =
    val state = SharedState(
      LibraryState(
        sources = Map(tell.citekey -> tell, cove.citekey -> cove),
        renamed = Map(Citekey("zqalpha1989_tell") -> tell.citekey),
        bodies = Map.empty,
        scans = Map(
          tell.citekey -> Body.Text("# The walls of Zqtell\n\nThe walls fell.\n\n![](/home/zq/md/figures/a%20b.png)")
        ),
        edges = Vector(
          Edge(from = cove.citekey, to = tell.citekey, kind = Edge.Kind.Refutes, creator = by, created = None)
        ),
        unresolved = Vector(
          Edge.Unresolved(from = tell.citekey, to = Edge.Name("zq_article"), kind = Edge.Kind.References, creator = by),
          Edge.Unresolved(from = tell.citekey, to = Edge.Name("zqgamma1975"), kind = Edge.Kind.Challenges, creator = by)
        ),
        findings = Vector.empty
      )
    )
    val sources = SourceService.InMemory(
      state,
      SourceService.Site(
        clock = LibraryHandlersSuite.clock,
        passages = LibraryHandlersSuite.limits,
        fullText = Body.Length(60000),
        chunk = Body.Length(4000),
        mentions = ArticleMentions.Known(
          Map(tell.citekey -> Vector(ArticleMentions.Mention(ArticleMentions.Slug("zq_essay"), None)))
        ),
        ids = Ids(LibraryHandlersSuite.clock, Random(7)),
        origin = LibraryHandlersSuite.origin
      )
    )
    SourcePages(
      sources = sources,
      findings = FindingService.InMemory(state, sources),
      citations = CitationService.InMemory(
        state,
        CitationService.Site(
          sources = sources,
          articles = Articles.Known(Map(Edge.Name("zq_article") -> Articles.Title("Zq walls"))),
          depth = Cited.Graph.Depth(2),
          deepest = Cited.Graph.Depth(4)
        )
      ),
      prose = MarkdownHtml.tables,
      resolver = Source.Doi.Resolver("https://doi.org/")
    )

  private def shown(answer: Either[Problems, SourcePages.Answer]): String = answer match
    case Right(SourcePages.Answer.Shown(_, body)) => body.markup
    case other                                    => fail(s"no page: ${other.toString}")

  test("the notice judges summary and notes, excludes the scan, and escapes its excerpts"):
    val clean = tell.modify(_.summary).setTo(Some(Source.Summary("Clean notes.")))
    val cleanBody = shown(pagesFor(clean).page(WireCitekey("zqalpha1990_tell"), SourcePage.Full.Full, None))
    assert(!cleanBody.contains("format-notice"), cleanBody)
    val untidy =
      clean
        .modify(_.notes)
        .setTo(Some(Source.Notes("An escaped \\[\\[zq_article\\]\\] and <script>bad</script>.\n\nA ** bad** phrase.")))
    val body = shown(pagesFor(untidy).page(WireCitekey("zqalpha1990_tell"), SourcePage.Full.SummaryOnly, None))
    assert(body.contains("These notes may not display correctly:"), body)
    assert(body.contains("notes, line 1"), body)
    assert(body.contains("histmersion lint --source zqalpha1990_tell --fix"), body)
    assert(body.contains("has-errors"), body)
    assert(!body.contains("<script>"), body)

  test("a former citekey moves to the current one; an unknown one is not found, a malformed one refused"):
    assertEquals(
      pages.page(WireCitekey("zqalpha1989_tell"), SourcePage.Full.SummaryOnly, None),
      Right(SourcePages.Answer.Moved(WireCitekey("zqalpha1990_tell")))
    )
    assertEquals(
      pages.page(WireCitekey("zqnone1999_x"), SourcePage.Full.SummaryOnly, None).left.map(_.head.outcome),
      Left(Outcome.NotFound)
    )
    assertEquals(
      pages.page(WireCitekey("Not a citekey"), SourcePage.Full.SummaryOnly, None).left.map(_.head.outcome),
      Left(Outcome.Usage)
    )

  test("the page links what the notes name: a source, a former citekey, an article, and marks the rest"):
    val answer = pages.page(WireCitekey("zqalpha1990_tell"), SourcePage.Full.SummaryOnly, None)
    answer match
      case Right(SourcePages.Answer.Shown(title, _)) => assertEquals(title, WireSource.Title("The walls of Zqtell"))
      case other                                     => fail(other.toString)
    val body = shown(answer)
    assert(
      body.contains(
        """<a class="src-ref" data-ck="zqbeta2001_cove" href="/source/zqbeta2001_cove">The Harbour at Zqcove</a>"""
      ),
      body
    )
    assert(
      body.contains("""<a class="src-ref" data-ck="zqalpha1990_tell" href="/source/zqalpha1990_tell">old</a>"""),
      body
    )
    assert(body.contains("""<a class="art-ref" data-slug="zq_article" href="/article/zq_article">Zq walls</a>"""), body)
    assert(body.contains("""<span class="dangling" title="unresolved link">nobody here</span>"""), body)
    assertEquals(
      """data-ck="zqbeta2001_cove" href="/source/zqbeta2001_cove">The Harbour at Zqcove</a>""".r
        .findAllMatchIn(body.takeWhile(_ != '\n'))
        .size,
      2
    )
    assert(
      body.endsWith(
        """<p class="toggle"><a href="/source/zqalpha1990_tell?full=true">▼ show full text (whole paper)</a></p>"""
      ),
      body
    )

  test("cites and cited by: the edges in master's order, an article by its title, a mention by its slug"):
    val body = shown(pages.page(WireCitekey("zqalpha1990_tell"), SourcePage.Full.SummaryOnly, None))
    assert(
      body.contains(
        """<h2 id="cites">Cites (2)</h2><ul class="citations"><li><span class="edge-kind">challenges</span> """ +
          """<span class="dangling" title="unresolved link">zqgamma1975</span> <span class="muted">not in the corpus """ +
          """yet</span></li><li><span class="edge-kind">references</span> <a class="art-ref" data-slug="zq_article" """ +
          """href="/article/zq_article">Zq walls</a></li></ul>"""
      ),
      body
    )
    assert(
      body.contains(
        """<h2 id="cited-by">Cited by (2)</h2><ul class="citations"><li><span class="edge-kind">refutes</span> """ +
          """<a class="src-ref" data-ck="zqbeta2001_cove" href="/source/zqbeta2001_cove">The Harbour at Zqcove</a> """ +
          """<i>The Harbour at Zqcove</i>"""
      ),
      body
    )
    assert(
      body.contains(
        """<li><span class="edge-kind">article</span> <a class="art-ref" data-slug="zq_essay" """ +
          """href="/article/zq_essay">zq essay</a></li></ul>"""
      ),
      body
    )

  test("the whole text: the scan as shown, its figures numbered under the page's address; none stored, said so"):
    val body = shown(pages.page(WireCitekey("zqalpha1990_tell"), SourcePage.Full.Full, None))
    assert(
      body.endsWith(
        """<hr><div class="reading"><p>The walls fell.</p>""" + "\n" +
          """<p><img loading="lazy" src="/source/zqalpha1990_tell/assets/a-b.png" alt="Figure 1" /></p>""" + "\n</div>"
      ),
      body
    )
    assert(body.contains("""<a href="/source/zqalpha1990_tell">▲ hide full text</a>"""), body)
    assert(
      shown(pages.page(WireCitekey("zqbeta2001_cove"), SourcePage.Full.Full, None))
        .endsWith("""<hr><p class="muted">No full text is stored for this source.</p>"""),
      "cove has no scan"
    )

  test("a search marks the page and keeps the trimmed query in the toggle"):
    val body =
      shown(pages.page(WireCitekey("zqalpha1990_tell"), SourcePage.Full.SummaryOnly, Some(SourcePage.Query(" walls "))))
    assert(body.startsWith("""<p class="toggle" data-matches="3">3 matches"""), body)
    assert(body.contains("""<h1>The <mark id="hl1">walls</mark> of Zqtell</h1>"""), body)
    assert(body.contains("""href="/source/zqalpha1990_tell?full=true&amp;q=walls">"""), body)

object SourcePagesSuite:
  def by: Creator = Creator.Unattributed(Creator.Surface.Rest)

  def tell: Source = Source(
    citekey = Citekey("zqalpha1990_tell"),
    uid = Id.v7[Record](Instant.parse("2026-12-05T09:00:01Z"), Id.Random(high = 3L, low = 4L)),
    title = Source.Title("The walls of Zqtell"),
    authors = Vector(Source.Author("Ann Zqalpha")),
    doi = None,
    year = Some(Year(1990L)),
    venue = None,
    status = Source.Status.Contested,
    topics = Vector.empty,
    regions = Vector.empty,
    tags = Vector.empty,
    period = None,
    citedBy = None,
    influential = None,
    summary = Some(
      Source.Summary(
        "After [[zqbeta2001_cove]] and [[zqalpha1989_tell|old]], see [[zq_article]] and [[nobody_here]]. Also [[zqbeta2001]]."
      )
    ),
    notes = None,
    provenance = None,
    calibre = None,
    sha256 = None,
    licence = None,
    added = LibraryHandlersSuite.tell.added,
    updated = LibraryHandlersSuite.tell.updated,
    creator = by,
    origin = LibraryHandlersSuite.origin
  )

  def cove: Source = LibraryHandlersSuite.cove
