package com.histmersion
package domain.research.articles

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.citations.{Cited, Edge}
import domain.library.formatting.Format
import util.identity.{Origin, Record}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class AuditSuite extends FunSuite:
  private def alpha: Citekey = Citekey("zralpha1990_walls")
  private def beta: Citekey = Citekey("zrbeta2001_harbour")
  private def gamma: Citekey = Citekey("zrgamma1975_kings")

  private def article(slug: Slug, body: Article.Body, summary: Option[Article.Summary]): Article = Article(
    slug = slug,
    uid = Id.v7[Record](Instant.parse("2026-12-01T10:00:00Z"), Id.Random(high = 3L, low = 1L)),
    title = Article.Title("An article"),
    kind = Article.Kind.Concept,
    body = body,
    summary = summary,
    tags = Vector.empty,
    regions = Vector.empty,
    period = None,
    filter = None,
    reasons = Map.empty,
    creator = Creator.Manual(Creator.Part.Unrecorded),
    origin = Id.v7[Origin](Instant.parse("2026-12-01T10:00:00Z"), Id.Random(high = 3L, low = 2L)),
    created = None,
    updated = Article.Time.of(Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneOffset.UTC))
  )

  private def long: Option[Article.Summary] = Some(
    Article.Summary(
      "A summary long enough to pass the thin-summary rule of the article lint, about the walls [[zralpha1990_walls]]."
    )
  )

  private def filler: Article = article(
    Slug("zr_filler"),
    Article.Body(
      "## Overview\n\nIt is important to note that the walls rose [[zralpha1990_walls]]. Needless to say, they fell.\n\nA paragraph with no citation at all.\n"
    ),
    Some(Article.Summary("Short."))
  )
  private def escaped: Article = article(
    Slug("zr_escaped"),
    Article.Body(
      "## Overview\n\nThe walls \\[\\[zralpha1990_walls\\]\\] and [[zr_nowhere]] and [[zralpha1990_walls]].\n"
    ),
    long
  )
  private def unpaired: Article = article(
    Slug("zr_unpaired"),
    Article.Body(
      "## Overview\n\nThe walls rose around 1500 BC [[zralpha1990_walls]].\n\n## Elsewhere\n\nThe harbour traded tin [[zrbeta2001_harbour]], which Zrauthor (1975) disputes.\n"
    ),
    long
  )

  private def edges: Vector[Cited.Graph.Link] = Vector(
    Cited.Graph.Link(from = beta, to = alpha, kind = Edge.Kind.Challenges),
    Cited.Graph.Link(from = gamma, to = alpha, kind = Edge.Kind.SupersededBy),
    Cited.Graph.Link(from = gamma, to = beta, kind = Edge.Kind.Refutes)
  )

  private def works: Map[Citekey, Pairing.Work] = Map(
    alpha -> Pairing.Work(alpha, Vector(Pairing.Name("Zrauthor")), Some(Year(1990L))),
    beta -> Pairing.Work(beta, Vector(Pairing.Name("Zrauthor")), Some(Year(2001L))),
    gamma -> Pairing.Work(gamma, Vector(Pairing.Name("Zrauthor")), Some(Year(1975L)))
  )

  private def plain: Format.Parser = new Format.Parser:
    def nodes(text: Format.Text): Vector[Format.Node] = Vector.empty

  private def corpus(articles: Article*): Audit.Corpus = Audit.Corpus(
    articles = articles.toVector,
    linked = Map(alpha -> alpha, beta -> beta, gamma -> gamma, Citekey("zrgamma1975") -> gamma),
    stored = Set(Format.Text("zralpha1990_walls"), Format.Text("zrbeta2001_harbour"), Format.Text("zrgamma1975_kings")),
    edges = edges,
    works = works,
    parser = plain,
    least = Article.Summary.Chars(80)
  )

  private def items(audit: Audit): Vector[(Slug, Audit.Detail)] = audit.items.map(item => (item.slug, item.detail))

  test("dangling links: neither an article's slug nor a source by citekey or short form, in target order"):
    val linking = article(
      Slug("zr_links"),
      Article.Body(
        "[[zr_zeta]], [[zr_filler]], [[zrgamma1975]], [[zr-beta]], [[zr.beta]], [[zr_beta]], ![[zr_embed]], [[zralpha1990_walls]] and [[zr_links]]."
      ),
      long
    )
    assertEquals(
      items(corpus(escaped, filler, linking).audited(Audit.Rule.DanglingArticleLinks)),
      Vector(
        Slug("zr_escaped") -> Audit.Detail.Dangling(Article.Target("zr_nowhere")),
        Slug("zr_links") -> Audit.Detail.Dangling(Article.Target("zr-beta")),
        Slug("zr_links") -> Audit.Detail.Dangling(Article.Target("zr.beta")),
        Slug("zr_links") -> Audit.Detail.Dangling(Article.Target("zr_beta")),
        Slug("zr_links") -> Audit.Detail.Dangling(Article.Target("zr_zeta"))
      )
    )

  test("filler lists each phrase once, lower-cased, in the order met; an article without any is not listed"):
    assertEquals(
      items(corpus(escaped, filler).audited(Audit.Rule.ArticleFiller)),
      Vector(
        Slug("zr_filler") -> Audit.Detail.Filler(
          Vector(Draft.Prose("it is important to note"), Draft.Prose("needless to say"))
        )
      )
    )

  test("uncited paragraphs: lists, headings and fences apart; a citekey-shaped link cites, the first one shown"):
    val prose = article(
      Slug("zr_prose"),
      Article.Body(
        "## Heading without a link\n\nFirst uncited.\n\n```\nfenced [[nothing]]\n```\n\n- an item [[zralpha1990_walls]]\n\nSecond [[zrarticle]] uncited.\n"
      ),
      long
    )
    assertEquals(
      items(corpus(filler, prose, unpaired).audited(Audit.Rule.ArticleUncitedParagraph)),
      Vector(
        Slug("zr_filler") -> Audit.Detail.Uncited(Audit.Count(1), Draft.Prose("A paragraph with no citation at all.")),
        Slug("zr_prose") -> Audit.Detail.Uncited(Audit.Count(2), Draft.Prose("First uncited."))
      )
    )

  test("thin summaries: missing or blank, a stand-in, or shorter than the setting, trimmed and counted"):
    val body = Article.Body("x")
    val missing = article(Slug("zr_a"), body, None)
    val blank = article(Slug("zr_b"), body, Some(Article.Summary("   ")))
    val standIn = article(Slug("zr_c"), body, Some(Article.Summary(" TODO ")))
    val short = article(Slug("zr_d"), body, Some(Article.Summary(" Short. ")))
    val enough = article(Slug("zr_e"), body, Some(Article.Summary("Long enough.")))
    val lacking = corpus(missing, blank, standIn, short, enough).modify(_.least).setTo(Article.Summary.Chars(12))
    assertEquals(
      items(lacking.audited(Audit.Rule.ArticleThinSummary)),
      Vector(
        Slug("zr_a") -> Audit.Detail.Summarised(Article.Summary.Lack.Missing),
        Slug("zr_b") -> Audit.Detail.Summarised(Article.Summary.Lack.Missing),
        Slug("zr_c") -> Audit.Detail.Summarised(Article.Summary.Lack.StandIn(Article.Summary("TODO"))),
        Slug("zr_d") -> Audit.Detail.Summarised(
          Article.Summary.Lack.Short(Article.Summary.Chars(6), Article.Summary("Short."))
        )
      )
    )

  test("critique pairing: the judged hit of master's corpus; the work cited elsewhere makes it mechanical"):
    val judged = corpus(filler, escaped, unpaired).audited(Audit.Rule.ArticleCritiquePairing)
    assertEquals(
      judged.items.map(item => item.slug) -> judged.items.collect { case Audit.Item(_, Audit.Detail.Unpaired(hit)) =>
        (hit.cited, hit.missing, hit.fix)
      },
      Vector(Slug("zr_unpaired")) -> Vector((beta, gamma, Pairing.Fix.Judged))
    )
    val elsewhere = unpaired
      .modify(_.body)
      .setTo(Article.Body.joined(Vector(unpaired.body, Article.Body("\nKings [[zrgamma1975_kings]].\n"))))
    val mechanical = corpus(elsewhere).pairing(elsewhere)
    assertEquals(mechanical.hits.map(hit => (hit.missing, hit.fix)), Vector((gamma, Pairing.Fix.Mechanical)))

  test("markdown: the body as an article and the summary as other text, bare citekeys judged against the stored"):
    val found = corpus(escaped, filler).audited(Audit.Rule.ArticleMarkdown)
    assertEquals(
      found.items.collect { case Audit.Item(slug, Audit.Detail.Formatted(issue)) => (slug, issue.field, issue.rule) },
      Vector((Slug("zr_escaped"), Format.Field.Body, Format.Rule.Wikilink))
    )

  test("only critique pairing has a safe repair: named, rank 80; fixing every safe rule chooses none of research's"):
    assertEquals(
      Audit.Rule.all.flatMap(rule => rule.fix.map(rule -> _)),
      Vector(
        Audit.Rule.ArticleCritiquePairing -> Audit.Fix(Audit.When.Named, Audit.Rank(80), Audit.Repair.CritiquePairing)
      )
    )
    assertEquals(Audit.Fix.chosen(Vector.empty), Vector.empty)
    assertEquals(Audit.Fix.chosen(Vector(Audit.Rule.ArticleFiller)), Vector.empty)
    assertEquals(
      Audit.Fix.chosen(Vector(Audit.Rule.ArticleCritiquePairing)).map(_.repair),
      Vector(Audit.Repair.CritiquePairing)
    )

  test("the rules in master's report order"):
    assertEquals(
      Audit.Rule.all,
      Vector(
        Audit.Rule.DanglingArticleLinks,
        Audit.Rule.ArticleFiller,
        Audit.Rule.ArticleUncitedParagraph,
        Audit.Rule.ArticleThinSummary,
        Audit.Rule.ArticleCritiquePairing,
        Audit.Rule.ArticleMarkdown
      )
    )
