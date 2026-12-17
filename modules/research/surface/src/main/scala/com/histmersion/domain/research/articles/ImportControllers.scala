package com.histmersion
package domain.research.articles

import api.kernel.creator.Creation
import api.research.articles.Article as WireArticle
import api.research.articles.Slug as WireSlug
import api.research.articles.Article.Import
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import operations.registry.{Caller, RequestedCreator}
import util.nonempty.NonEmptyVector

final class ImportControllers(articles: ArticleService, writing: WritingService, notes: Article.Note.Format):
  private def read(asked: Import): Either[Problems, Article.Note.Read] =
    notes
      .read(
        Article.Note.Text.lift.carried(asked.text),
        asked.slug.map(Slug.Asked.lift.carried(_)).getOrElse(Slug.Asked("")),
        asked.kind.map(Article.Kind.Word.lift.carried(_)).getOrElse(Article.Kind.Word("concept"))
      )
      .flatMap(_.toRight[Problems](NonEmptyVector.one(ImportControllers.Problem.Frontmatter)))

  def placement(asked: Import): Either[Problems, Import.Placement] =
    for
      parsed <- read(asked)
      slug <- Slug.parsed(parsed.slug).left.map(PutControllers.refused)
    yield Import.Placement(WireSlug.lift.carried(slug), WireArticle.Kind.lift.carried(parsed.put.kind))

  def imported(asked: Import, caller: Caller)(using Granted.ResearchWrite): Either[Problems, Import.Result] =
    for
      creator <- RequestedCreator.of(caller, Creation.Requested(createdBy = asked.createdBy, via = asked.via))
      parsed <- read(asked)
      slug <- Slug.parsed(parsed.slug).left.map(PutControllers.refused)
      current <- articles.canonical(slug)
      _ <- Either.cond(
        current == slug,
        (),
        NonEmptyVector.one(ImportControllers.Problem.OldSlug(slug = slug, current = current))
      )
      stored <- articles.load(slug)
      skipped = !asked.force.contains(Import.Force(literal = true)) && asked.mtime.exists(mtime =>
        stored.exists(article =>
          Article.Note.Mtime.lift.carried(mtime).compared(article.updated) == Article.Note.Freshness.Stale
        )
      )
      _ <-
        if skipped then Right(())
        else
          writing
            .put(
              slug,
              parsed.put,
              PutControllers.gate(asked.strict.getOrElse(WireArticle.Strict(literal = false))),
              creator
            )
            .map(_ => ())
    yield Import.Result(
      imported = if skipped then Import.Result.Count(0) else Import.Result.Count(1),
      failed = Vector.empty,
      edgesResolved = Import.Result.Count(0),
      skipped = if skipped then Vector(WireSlug.lift.carried(slug)) else Vector.empty
    )

object ImportControllers:
  enum Problem extends KernelProblem derives CanEqual:
    case Frontmatter
    case OldSlug(slug: Slug, current: Slug)

    def outcome: Outcome = this match
      case Frontmatter | OldSlug(_, _) => Outcome.Usage
