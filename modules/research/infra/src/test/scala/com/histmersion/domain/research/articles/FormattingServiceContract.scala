package com.histmersion
package domain.research.articles

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.formatting.Format
import domain.library.search.Search
import util.identity.Record

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

abstract class FormattingServiceContract extends FunSuite:
  import CoverageWorld.walls
  import FormattingServiceContract.*

  protected def withServices[A](research: ResearchState)(use: (ArticleService, FormattingService) => A): A

  protected def site(articles: ArticleService): FormattingService.Site =
    FormattingService.Site(
      articles = articles,
      sources = CoverageWorld.coverageSite(articles, Search.Selection.Most(1000), Map.empty).sources,
      parser = plain,
      clock = later
    )

  private def research(articles: Article*): ResearchState =
    ResearchState(
      articles = articles.map(article => article.slug -> article).toMap,
      aliases = Map(Slug("zr_old") -> walls.slug),
      links = Set.empty,
      critiques = Vector.empty,
      versions = Vector.empty,
      issued = None
    )

  private def rules(
      found: Either[Problems, Vector[Format.Issue]]
  ): Either[Problems, Vector[(Format.Field, Format.Detail)]] =
    found.map(_.map(issue => (issue.field, issue.detail)))

  private def escaped: Format.Detail =
    Format.Detail.Wiki(
      raw = Format.Text("\\[\\[zralpha1990_walls\\]\\]"),
      target = Format.Text("zralpha1990_walls"),
      fault = Format.WikiFault.Escaped
    )

  test("links resolve as the page resolves them: sources, short forms, articles and old slugs; the rest is unresolved"):
    withServices(research(walls, messy)) { (_, formatting) =>
      assertEquals(
        rules(formatting.issues(messy.body, messy.summary)),
        Right(
          Vector(
            (Format.Field.Body, escaped),
            (Format.Field.Body, Format.Detail.Unresolved(Format.Text("zr_gone"))),
            (Format.Field.Summary, Format.Detail.Unresolved(Format.Text("zr_nowhere")))
          )
        )
      )
      assertEquals(
        formatting.issues(messy.body, messy.summary).map(_.map(_.severity)),
        Right(Vector(Format.Severity.Warning, Format.Severity.Warning, Format.Severity.Warning))
      )
    }

  test("the strict gate refuses an error in the body or the summary and lets warnings through"):
    withServices(research(walls, messy)) { (_, formatting) =>
      assertEquals(formatting.strict(messy.body, messy.summary), Right(()))
      val refused = formatting.strict(messy.body, Some(Article.Summary("Broken [[zr_walls] link.")))
      assertEquals(
        refused.left.map(_.toVector.collect { case Format.Refused(errors) => errors.toVector.map(_.field) }),
        Left(Vector(Vector(Format.Field.Summary)))
      )
    }

  test("a repair writes the unescaped body once, keeps the old text as a version and re-derives the links"):
    given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
    withServices(research(walls, messy)) { (articles, formatting) =>
      val repaired = formatting.repaired(messy, Creator.Manual(Creator.Part.Unrecorded))
      assertEquals(
        repaired.map(_.done.map(done => (done.field, done.applied.rule, done.applied.repair))),
        Right(Vector((Format.Field.Body, Format.Rule.Wikilink, Format.Repair.Unescape)))
      )
      assertEquals(repaired.map(_.article.body), Right(unescaped))
      assertEquals(
        rules(repaired.map(_.issues)),
        Right(
          Vector(
            (Format.Field.Body, Format.Detail.Unresolved(Format.Text("zr_gone"))),
            (Format.Field.Summary, Format.Detail.Unresolved(Format.Text("zr_nowhere")))
          )
        )
      )
      val stored = articles.load(messy.slug).map(_.map(article => (article.body, article.summary, article.updated)))
      assertEquals(stored, Right(Some((unescaped, messy.summary, Article.Time.of(later)))))
      assertEquals(
        WritingServiceContract.history(articles, messy.slug),
        Right(
          Vector(
            Article.Version(
              slug = messy.slug,
              body = messy.body,
              summary = messy.summary,
              updated = messy.updated,
              creator = Creator.Manual(Creator.Part.Unrecorded),
              replaced = Article.Time.of(later)
            )
          )
        )
      )
      assertEquals(articles.cites(messy.slug), Right(Vector(Article.Target("zralpha1990_walls"))))
      assertEquals(
        articles.backlinks(Article.Target("zr_walls"), Article.Link.Kind.Article).map(_.map(_.slug)),
        Right(Vector(messy.slug))
      )
    }

  test("repairing again writes nothing: the second run finds no safe repair"):
    given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
    withServices(research(walls, messy)) { (articles, formatting) =>
      val once = formatting.repaired(messy, Creator.Manual(Creator.Part.Unrecorded))
      val twice = once.flatMap(first => formatting.repaired(first.article, Creator.Manual(Creator.Part.Unrecorded)))
      assertEquals(twice.map(_.done), Right(Vector.empty))
      assertEquals(twice.map(_.article), once.map(_.article))
      assertEquals(WritingServiceContract.history(articles, messy.slug).map(_.size), Right(1))
    }

  test("an article with no safe repair is not written"):
    given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
    val clean =
      messy.modify(_.body).setTo(Article.Body("## Overview\n\nThe walls [[zralpha1990_walls]] and [[zr_gone]].\n"))
    withServices(research(walls, clean)) { (articles, formatting) =>
      val repaired = formatting.repaired(clean, Creator.Manual(Creator.Part.Unrecorded))
      assertEquals(repaired.map(_.done), Right(Vector.empty))
      assertEquals(repaired.map(_.article.updated), Right(clean.updated))
      assertEquals(WritingServiceContract.history(articles, clean.slug), Right(Vector.empty))
      assertEquals(articles.load(clean.slug).map(_.map(_.updated)), Right(Some(clean.updated)))
    }

  test("an edit after the read wins: the repair is refused as stale and writes nothing"):
    given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
    withServices(research(walls, messy)) { (articles, formatting) =>
      val edited = Article.Body("Someone else's edit [[zralpha1990_walls]].")
      val concurrent = articles.rewritten(
        Article.Rewrite(
          slug = messy.slug,
          body = edited,
          summary = None,
          links = Set(Article.Link(messy.slug, Article.Link.Kind.Source, Article.Target("zralpha1990_walls"))),
          expected = messy.updated,
          at = Article.Time.of(between)
        ),
        Creator.Manual(Creator.Part.Unrecorded)
      )
      assertEquals(concurrent.map(_.body), Right(edited))
      val lost = formatting.repaired(messy, Creator.Manual(Creator.Part.Unrecorded))
      assertEquals(lost.left.map(_.toVector), Left(Vector(Article.Problem.Stale(messy.slug, messy.updated))))
      assertEquals(articles.load(messy.slug).map(_.map(_.body)), Right(Some(edited)))
      assertEquals(WritingServiceContract.history(articles, messy.slug).map(_.map(_.body)), Right(Vector(messy.body)))
      assertEquals(articles.cites(messy.slug), Right(Vector(Article.Target("zralpha1990_walls"))))
    }

  test("a rewrite of an article that is not stored is refused as missing"):
    given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
    withServices(research(walls)) { (articles, _) =>
      val missing = articles.rewritten(
        Article.Rewrite(
          slug = messy.slug,
          body = unescaped,
          summary = None,
          links = Set.empty,
          expected = messy.updated,
          at = Article.Time.of(later)
        ),
        Creator.Manual(Creator.Part.Unrecorded)
      )
      assertEquals(missing.left.map(_.toVector), Left(Vector(Article.Problem.Missing(messy.slug))))
      assertEquals(WritingServiceContract.history(articles, messy.slug), Right(Vector.empty))
    }

  test("unsaved text is checked as the field it is about to be, resolving links as a stored one; nothing is written"):
    withServices(research(walls, messy)) { (articles, formatting) =>
      val body = Format.Text.lift.carried(messy.body)
      val reported = formatting.unsaved(body, Format.Field.Body, FormattingService.Repair.Report)
      assertEquals(reported.map(_.text), Right(body))
      assertEquals(reported.map(_.done), Right(Vector.empty))
      assertEquals(
        rules(reported.map(_.issues)),
        rules(formatting.issues(messy.body, None))
      )
      val summary = Format.Text("About [[zr_walls]] and [[zr_nowhere]].")
      Vector(Format.Field.Summary, Format.Field.Notes).foreach { field =>
        assertEquals(
          rules(formatting.unsaved(summary, field, FormattingService.Repair.Report).map(_.issues)),
          Right(Vector((field, Format.Detail.Unresolved(Format.Text("zr_nowhere")))))
        )
      }
      assertEquals(articles.load(messy.slug).map(_.map(_.body)), Right(Some(messy.body)))
    }

  test("fixing unsaved text answers the repaired text and what was done, and is idempotent"):
    withServices(research(walls, messy)) { (articles, formatting) =>
      val fixed = formatting.unsaved(
        Format.Text.lift.carried(messy.body),
        Format.Field.Body,
        FormattingService.Repair.Fix
      )
      assertEquals(fixed.map(_.text), Right(Format.Text.lift.carried(unescaped)))
      assertEquals(
        fixed.map(_.done.map(done => (done.field, done.applied.rule, done.applied.repair))),
        Right(Vector((Format.Field.Body, Format.Rule.Wikilink, Format.Repair.Unescape)))
      )
      assertEquals(
        rules(fixed.map(_.issues)),
        Right(Vector((Format.Field.Body, Format.Detail.Unresolved(Format.Text("zr_gone")))))
      )
      val again =
        fixed.flatMap(found => formatting.unsaved(found.text, Format.Field.Body, FormattingService.Repair.Fix))
      assertEquals(again.map(_.text), fixed.map(_.text))
      assertEquals(again.map(_.done), Right(Vector.empty))
      assertEquals(articles.load(messy.slug).map(_.map(_.body)), Right(Some(messy.body)))
    }

object FormattingServiceContract:
  def plain: Format.Parser = new Format.Parser:
    def nodes(text: Format.Text): Vector[Format.Node] = Vector.empty

  def between: Clock = Clock.fixed(Instant.parse("2026-12-07T09:00:00.123456Z"), ZoneOffset.UTC)
  def later: Clock = Clock.fixed(Instant.parse("2026-12-08T09:00:00.654321Z"), ZoneOffset.UTC)

  def unescaped: Article.Body = Article.Body(
    "## Overview\n\nEnd [[zralpha1990_walls]] and [[ZRALPHA1990]], [[zr_walls]], [[zr_old]] and [[zr_gone]].\n"
  )

  def messy: Article = CoverageWorld.walls
    .modify(_.slug)
    .setTo(Slug("zr_messy"))
    .modify(_.uid)
    .setTo(Id.v7[Record](Instant.parse("2026-12-06T10:00:00Z"), Id.Random(high = 8L, low = 2L)))
    .modify(_.filter)
    .setTo(None)
    .modify(_.reasons)
    .setTo(Map.empty)
    .modify(_.body)
    .setTo(
      Article.Body(
        "## Overview\n\nEnd \\[\\[zralpha1990_walls\\]\\] and [[ZRALPHA1990]], [[zr_walls]], [[zr_old]] and [[zr_gone]].\n"
      )
    )
    .modify(_.summary)
    .setTo(Some(Article.Summary("About [[zr_walls]] and [[zr_nowhere]].")))
