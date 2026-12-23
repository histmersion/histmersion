package com.histmersion
package domain.research.articles

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.checks.Check
import domain.library.search.Search
import domain.library.sources.Source
import util.identity.Record

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

abstract class AuditServiceContract extends FunSuite:
  import AuditServiceContract.*
  import CoverageWorld.{alpha, beta, gamma}

  protected def withArticles[A](research: ResearchState)(use: ArticleService => A): A

  private def fixed(audits: AuditService, rules: Audit.Rule*): Either[Problems, Vector[Audit.Fixed]] =
    given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
    audits.fix(rules.toVector)

  protected def site(articles: ArticleService): AuditService.Site =
    val library = CoverageWorld.coverageSite(articles, Search.Selection.Most(1000), Map.empty)
    AuditService.Site(
      articles = articles,
      sources = library.sources,
      citations = library.citations,
      parser = FormattingServiceContract.plain,
      least = Article.Summary.Chars(80),
      clock = FormattingServiceContract.later
    )

  protected def audits(articles: ArticleService): AuditService

  private def research(articles: Article*): ResearchState =
    ResearchState(
      articles = articles.map(article => article.slug -> article).toMap,
      aliases = Map.empty,
      links = Set.empty,
      critiques = Vector.empty,
      versions = Vector.empty,
      issued = None
    )

  private def reported(articles: ArticleService, rule: Audit.Rule): Vector[(Slug, Audit.Detail)] =
    audits(articles).report(Vector(rule)) match
      case Right(Vector(audit)) => audit.items.map(item => (item.slug, item.detail))
      case _                    => fail("the report is not one audit")

  test("every rule over master's crafted corpus, in the rules' order and the articles' slug order"):
    withArticles(research(unpaired, escaped, filler)) { articles =>
      val found = audits(articles).report(Audit.Rule.all).map(_.map(audit => (audit.rule, audit.items.map(_.slug))))
      assertEquals(
        found,
        Right(
          Vector(
            Audit.Rule.DanglingArticleLinks -> Vector(Slug("zr_escaped")),
            Audit.Rule.ArticleFiller -> Vector(Slug("zr_filler")),
            Audit.Rule.ArticleUncitedParagraph -> Vector(Slug("zr_filler")),
            Audit.Rule.ArticleThinSummary -> Vector(Slug("zr_filler")),
            Audit.Rule.ArticleCritiquePairing -> Vector(Slug("zr_unpaired")),
            Audit.Rule.ArticleMarkdown -> Vector(Slug("zr_escaped"))
          )
        )
      )
      assertEquals(
        reported(articles, Audit.Rule.ArticleCritiquePairing).collect { case (_, Audit.Detail.Unpaired(hit)) =>
          (hit.cited, hit.missing, hit.fix)
        },
        Vector((beta.citekey, gamma.citekey, Pairing.Fix.Judged))
      )
      assertEquals(audits(articles).report(Vector.empty), Right(Vector.empty))
    }

  test("items follow the slugs' code point order, where a linguistic collation would not"):
    val slugs = Vector(Slug("zra"), Slug("zr_a"), Slug("zr0"), Slug("zr.a"), Slug("zr-a"))
    val unsummarised = slugs.zipWithIndex.map((slug, index) => article(slug, 30L + index, filler.body, None))
    withArticles(research(unsummarised*)) { articles =>
      assertEquals(
        reported(articles, Audit.Rule.ArticleThinSummary).map(_._1),
        Vector(Slug("zr-a"), Slug("zr.a"), Slug("zr0"), Slug("zr_a"), Slug("zra"))
      )
      assertEquals(articles.every.map(_.map(_.slug)), Right(slugs.sorted))
    }

  test("the corpus retains case, accents, punctuation and non-BMP titles while ordering by its unique slug"):
    val expected = ResearchFixture.titles.sortBy(_.slug)
    withArticles(research(expected*)) { articles =>
      assertEquals(
        articles.every.map(_.map(article => (article.slug, article.title))),
        Right(expected.map(article => (article.slug, article.title)))
      )
    }

  test("fixing every safe rule, or a rule without a repair, writes nothing even where a mechanical repair waits"):
    withArticles(research(elsewhere, filler)) { articles =>
      assertEquals(fixed(audits(articles)), Right(Vector.empty))
      assertEquals(
        fixed(audits(articles), Audit.Rule.ArticleFiller, Audit.Rule.ArticleMarkdown),
        Right(Vector.empty)
      )
      assertEquals(articles.load(elsewhere.slug).map(_.map(_.body)), Right(Some(elsewhere.body)))
      assertEquals(WritingServiceContract.history(articles, elsewhere.slug), Right(Vector.empty))
    }

  test("the named pairing repair cites the partner once, versions the old text, links it, and is idempotent"):
    withArticles(research(elsewhere, unpaired)) { articles =>
      assertEquals(
        fixed(audits(articles), Audit.Rule.ArticleCritiquePairing),
        Right(Vector(Audit.Fixed.Paired(citations = Audit.Count(1), articles = Audit.Count(1))))
      )
      assertEquals(articles.load(elsewhere.slug).map(_.map(_.body)), Right(Some(repaired)))
      assertEquals(articles.load(unpaired.slug).map(_.map(_.body)), Right(Some(unpaired.body)))
      assertEquals(
        WritingServiceContract.history(articles, elsewhere.slug).map(_.map(version => (version.body, version.creator))),
        Right(Vector((elsewhere.body, Check.fixer)))
      )
      assertEquals(articles.cites(elsewhere.slug), Right(Vector(alpha, beta, gamma).map(cited)))
      assertEquals(
        reported(articles, Audit.Rule.ArticleCritiquePairing).map(_._1),
        Vector(unpaired.slug)
      )
      assertEquals(
        fixed(audits(articles), Audit.Rule.ArticleCritiquePairing),
        Right(Vector(Audit.Fixed.Paired(citations = Audit.Count(0), articles = Audit.Count(0))))
      )
      assertEquals(WritingServiceContract.history(articles, elsewhere.slug).map(_.size), Right(1))
    }

  test("a judged hit is never written when the work is cited nowhere else"):
    withArticles(research(unpaired)) { articles =>
      assertEquals(
        fixed(audits(articles), Audit.Rule.ArticleCritiquePairing),
        Right(Vector(Audit.Fixed.Paired(citations = Audit.Count(0), articles = Audit.Count(0))))
      )
      assertEquals(WritingServiceContract.history(articles, unpaired.slug), Right(Vector.empty))
    }

  test("a shared author name without the year stays judged even when the partner is cited elsewhere"):
    val shared = elsewhere
      .modify(_.body)
      .setTo(
        Article.Body(
          "## Overview\n\nThe walls rose [[zralpha1990_walls]].\n\nThe harbour traded tin [[zrbeta2001_harbour]], which Zrauthor disputes.\n\nKings [[zrgamma1975_kings]].\n"
        )
      )
    withArticles(research(shared)) { articles =>
      assert(reported(articles, Audit.Rule.ArticleCritiquePairing).nonEmpty)
      assertEquals(
        fixed(audits(articles), Audit.Rule.ArticleCritiquePairing),
        Right(Vector(Audit.Fixed.Paired(citations = Audit.Count(0), articles = Audit.Count(0))))
      )
      assertEquals(articles.load(shared.slug).map(_.map(_.body)), Right(Some(shared.body)))
      assertEquals(WritingServiceContract.history(articles, shared.slug), Right(Vector.empty))
    }

  test("an edit between the read and the repair wins: the stale repair is skipped and counted nowhere"):
    withArticles(research(elsewhere)) { articles =>
      val edited = Article.Body("Someone else's edit [[zralpha1990_walls]].")
      val rival = Article.Rewrite(
        slug = elsewhere.slug,
        body = edited,
        summary = elsewhere.summary,
        links = Set.empty,
        expected = elsewhere.updated,
        at = Article.Time.of(FormattingServiceContract.between)
      )
      assertEquals(
        fixed(audits(Racing(articles, rival)), Audit.Rule.ArticleCritiquePairing),
        Right(Vector(Audit.Fixed.Paired(citations = Audit.Count(0), articles = Audit.Count(0))))
      )
      assertEquals(articles.load(elsewhere.slug).map(_.map(_.body)), Right(Some(edited)))
      assertEquals(
        WritingServiceContract.history(articles, elsewhere.slug).map(_.map(_.body)),
        Right(Vector(elsewhere.body))
      )
    }

  test("a deletion between the read and repair wins and contributes no successful article or citation"):
    withArticles(research(elsewhere)) { articles =>
      assertEquals(
        fixed(audits(Vanishing(articles)), Audit.Rule.ArticleCritiquePairing),
        Right(Vector(Audit.Fixed.Paired(citations = Audit.Count(0), articles = Audit.Count(0))))
      )
      assertEquals(articles.load(elsewhere.slug), Right(None))
      assertEquals(WritingServiceContract.history(articles, elsewhere.slug), Right(Vector.empty))
    }

object AuditServiceContract:
  final class Vanishing(articles: ArticleService) extends WritingServiceContract.Delegating(articles):
    override def rewritten(rewrite: Article.Rewrite, creator: Creator)(using
        Granted.ResearchRepair
    ): Either[Problems, Article] =
      articles
        .deleted(rewrite.slug)(using Granted.ResearchWrite(Principal.Local))
        .flatMap(_ => articles.rewritten(rewrite, creator))

  final class Racing(articles: ArticleService, rival: Article.Rewrite)
      extends WritingServiceContract.Delegating(articles):
    private val raced = AtomicBoolean(false)
    override def rewritten(rewrite: Article.Rewrite, creator: Creator)(using
        Granted.ResearchRepair
    ): Either[Problems, Article] =
      if raced.compareAndSet(false, true) then
        val _ = articles.rewritten(rival, Creator.Manual(Creator.Part.Unrecorded))
      articles.rewritten(rewrite, creator)

  private def cited(source: Source): Article.Target =
    Article.Target.lift.carried(source.citekey)

  private def article(slug: Slug, low: Long, body: Article.Body, summary: Option[Article.Summary]): Article =
    CoverageWorld.walls
      .modify(_.slug)
      .setTo(slug)
      .modify(_.uid)
      .setTo(Id.v7[Record](Instant.parse("2026-12-06T10:00:00Z"), Id.Random(high = 8L, low = low)))
      .modify(_.filter)
      .setTo(None)
      .modify(_.reasons)
      .setTo(Map.empty)
      .modify(_.body)
      .setTo(body)
      .modify(_.summary)
      .setTo(summary)

  private def long: Option[Article.Summary] = Some(
    Article.Summary(
      "A summary long enough to pass the thin-summary rule of the article lint, about the walls [[zralpha1990_walls]]."
    )
  )

  def filler: Article = article(
    Slug("zr_filler"),
    21L,
    Article.Body(
      "## Overview\n\nIt is important to note that the walls rose [[zralpha1990_walls]]. Needless to say, they fell.\n\nA paragraph with no citation at all.\n"
    ),
    Some(Article.Summary("Short."))
  )

  def escaped: Article = article(
    Slug("zr_escaped"),
    22L,
    Article.Body(
      "## Overview\n\nThe walls \\[\\[zralpha1990_walls\\]\\] and [[zr_nowhere]] and [[zralpha1990_walls]].\n"
    ),
    long
  )

  def unpaired: Article = article(
    Slug("zr_unpaired"),
    23L,
    Article.Body(
      "## Overview\n\nThe walls rose around 1500 BC [[zralpha1990_walls]].\n\n## Elsewhere\n\nThe harbour traded tin [[zrbeta2001_harbour]], which Zrauthor (1975) disputes.\n"
    ),
    long
  )

  def elsewhere: Article = article(
    Slug("zr_elsewhere"),
    24L,
    Article.Body(
      "## Overview\n\nThe walls rose around 1500 BC [[zralpha1990_walls]].\n\n## Elsewhere\n\nThe harbour traded tin [[zrbeta2001_harbour]], which Zrauthor (1975) disputes.\n\nKings [[zrgamma1975_kings]].\n"
    ),
    long
  )

  def repaired: Article.Body = Article.Body(
    "## Overview\n\nThe walls rose around 1500 BC [[zralpha1990_walls]].\n\n## Elsewhere\n\nThe harbour traded tin [[zrbeta2001_harbour]] [[zrgamma1975_kings]], which Zrauthor (1975) disputes.\n\nKings [[zrgamma1975_kings]].\n"
  )
