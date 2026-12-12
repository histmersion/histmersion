package com.histmersion
package domain.research.articles

import domain.kernel.problem.Problems
import domain.library.formatting.Format
import domain.library.search.Search
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

abstract class DraftServiceContract extends FunSuite:
  import CoverageWorld.walls

  private object Text extends Newtype[String, Pure]:
    def of(text: String): T = carry(text)

  protected def withServices[A](research: ResearchState)(use: (ArticleService, DraftService) => A): A

  protected def site(articles: ArticleService): DraftService.Site =
    val sources = CoverageWorld.coverageSite(articles, Search.Selection.Most(1000), Map.empty).sources
    DraftService.Site(
      articles = articles,
      sources = sources,
      formatting = FormattingService(
        FormattingService.Site(
          articles = articles,
          sources = sources,
          parser = FormattingServiceContract.plain,
          clock = FormattingServiceContract.later
        )
      )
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

  private def prose(text: String): Draft.Prose = Draft.Prose.lift.carried(Text.of(text))

  private def edits(edits: Draft.Edit*): Draft = Draft.Edits(edits.toVector)

  private def replace(anchor: Draft.Anchor, text: Draft.Passage): Draft.Edit =
    Draft.Edit(op = Draft.Op.Replace, anchor = anchor, text = Some(text))

  private def snapshot(articles: ArticleService): Either[Problems, (Vector[Slug], Option[Article], Int)] =
    for
      slugs <- articles.slugs
      stored <- articles.load(walls.slug)
      history <- WritingServiceContract.history(articles, walls.slug)
    yield (slugs, stored, history.size)

  test("edits apply to the stored body of the article an old slug names; its hand-written Not used is reported"):
    withServices(research(walls)) { (_, drafts) =>
      val checked = drafts.checked(
        Slug("zr_old"),
        edits(replace(Draft.Anchor("were challenged"), Draft.Passage("were disputed"))),
        None
      )
      assertEquals(
        checked.map(found => (found.slug, found.kind, found.results.map(_.issue), found.issues, found.fatal)),
        Right(
          (
            walls.slug,
            Article.Kind.Word("concept"),
            Vector(None),
            Vector(Draft.Issue.plain(Draft.Flaw.NotUsed)),
            Draft.Fatal.Recoverable
          )
        )
      )
      assertEquals(checked.map(_.before), Right(walls.body))
      assertEquals(
        checked.map(_.after),
        Right(
          Article.Body(
            "Walls [[zralpha1990_walls]] were disputed [[zrbeta2001_harbour]].\n\nKings [[zrgamma1975_kings]].\n\n" +
              "Outside [[zreps2020]].\n\n## Not used\n\n- [[zrdelta2010_survey]] — written by hand"
          )
        )
      )
    }

  test("edits to an article not stored are refused as missing; a whole draft is checked as a new article"):
    withServices(research(walls)) { (_, drafts) =>
      assertEquals(
        drafts
          .checked(Slug("zr_new"), edits(replace(Draft.Anchor("x"), Draft.Passage("y"))), None)
          .left
          .map(_.toVector),
        Left(Vector(Article.Problem.Missing(Slug("zr_new"))))
      )
      val fresh = drafts.checked(
        Slug("zr_new"),
        Draft.Whole(Article.Body("## Overview\n\nNew [[zralpha1990_walls]].\n\n## Not used\n\n- [[zr_gone]]\n")),
        Some(Article.Kind.Word("  "))
      )
      assertEquals(
        fresh.map(found => (found.slug, found.kind, found.before, found.issues, found.fatal)),
        Right(
          (
            Slug("zr_new"),
            Article.Kind.Word("concept"),
            Article.Body(""),
            Vector(
              Draft.Issue.at(Draft.Place.Text, Draft.Flaw.Dangling(prose("zr_gone"))),
              Draft.Issue.plain(Draft.Flaw.NotUsed)
            ),
            Draft.Fatal.Fatal
          )
        )
      )
    }

  test("links resolve as the page resolves them: citekeys, short forms, articles and old slugs"):
    withServices(research(walls)) { (_, drafts) =>
      val checked = drafts.checked(
        walls.slug,
        Draft.Whole(
          Article.Body(
            "Cited [[zralpha1990_walls]], short [[zreps2020]], the article [[zr_walls]], its old slug [[zr_old]], " +
              "and [[zrzeta2000_gone]], [[ZRALPHA1990_WALLS]]."
          )
        ),
        Some(Article.Kind.Word("index"))
      )
      assertEquals(
        checked.map(found => (found.kind, found.issues)),
        Right(
          (
            Article.Kind.Word("index"),
            Vector(
              Draft.Issue.at(Draft.Place.Text, Draft.Flaw.Dangling(prose("zrzeta2000_gone"))),
              Draft.Issue.at(Draft.Place.Text, Draft.Flaw.Dangling(prose("ZRALPHA1990_WALLS")))
            )
          )
        )
      )
    }

  test("a formatting error an edit brings is a problem; one the stored body already had is not"):
    val broken = walls
      .modify(_.body)
      .setTo(Article.Body("Broken [[zr_walls] link [[zralpha1990_walls]].\n\nKept [[zralpha1990_walls]].\n"))
    withServices(research(walls)) { (_, drafts) =>
      val brought = drafts.checked(
        walls.slug,
        edits(
          Draft.Edit(
            op = Draft.Op.InsertAfter,
            anchor = Draft.Anchor("Kings [[zrgamma1975_kings]]."),
            text = Some(Draft.Passage(" Broken [[zr_walls] link."))
          )
        ),
        None
      )
      assertEquals(
        brought.map(_.issues.collect { case Draft.Issue(places, Draft.Flaw.Formatted(issue)) =>
          (places, issue.severity)
        }),
        Right(Vector((Vector(Draft.Place.Formatting), Format.Severity.Error)))
      )
    }
    withServices(research(broken)) { (_, drafts) =>
      val kept = drafts.checked(
        walls.slug,
        edits(replace(Draft.Anchor("Kept"), Draft.Passage("Still kept"))),
        None
      )
      assertEquals(kept.map(_.issues), Right(Vector.empty))
    }

  test("nothing is written, even when one edit applies and another fails"):
    withServices(research(walls)) { (articles, drafts) =>
      val before = snapshot(articles)
      val checked = drafts.checked(
        walls.slug,
        edits(
          replace(Draft.Anchor("were challenged"), Draft.Passage("were disputed")),
          Draft.Edit(op = Draft.Op.Delete, anchor = Draft.Anchor("no such passage"), text = None)
        ),
        None
      )
      assertEquals(
        checked.map(_.results.map(_.issue)),
        Right(Vector(None, Some(Draft.Issue.at(Draft.Place.Anchor, Draft.Flaw.Unanchored))))
      )
      assertEquals(snapshot(articles), before)
      assertEquals(before.map(_._2), Right(Some(walls)))
    }
