package com.histmersion
package domain.research.articles

import api.kernel.creator.Creation
import api.research.articles.{Article as WireArticle, Slug as WireSlug}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import operations.registry.{Caller, RequestedCreator}

final class PatchControllers(articles: ArticlesControllers, writing: WritingService, puts: PutControllers):
  def patch(asked: WireSlug, patch: WireArticle.Patch, strict: WireArticle.Strict, caller: Caller)(using
      Granted.ResearchWrite
  ): Either[Problems, WireArticle.Shown] =
    for
      creator <- RequestedCreator.of(caller, Creation.Requested(createdBy = patch.createdBy, via = patch.via))
      slug <- Slug.parsed(Slug.Asked.lift.carried(asked)).left.map(PutControllers.refused)
      wanted <- PatchControllers.domain(patch)
      written <- writing.patch(slug, wanted, PutControllers.gate(strict), creator)
      view <- articles.view(Slug.Asked.lift.carried(written.slug))
      shown <- puts.shown(view)
    yield shown

object PatchControllers:
  def domain(asked: WireArticle.Patch): Either[Problems, Article.Patch.Asked] =
    for
      period <- asked.period.fold[Either[Problems, Option[Article.Patch.Span]]](Right(None))(span(_).map(Some(_)))
      filter <- asked.filter.fold[Either[Problems, Option[Article.Filter]]](Right(None))(
        PutControllers.domain(_).map(Some(_))
      )
    yield Article.Patch.Asked(
      title = asked.title.map(Article.Title.lift.carried(_)),
      summary = asked.summary.map(Article.Summary.lift.carried(_)),
      body = asked.body.map(Article.Body.lift.carried(_)),
      append = asked.append.map(Article.Body.lift.carried(_)),
      section = asked.section.map(Article.Patch.Section.lift.carried(_)),
      tags = asked.tags.map(tags =>
        Article.Patch.Tags(
          add = tags.add.getOrElse(Vector.empty).map(Article.Tag.lift.carried(_)),
          remove = tags.remove.getOrElse(Vector.empty).map(Article.Tag.lift.carried(_)),
          replace = tags.replace.map(_.map(Article.Tag.lift.carried(_)))
        )
      ),
      regions = asked.regions.map(_.map(Article.Region.lift.carried(_))),
      period = period,
      kind = asked.kind.map(Article.Kind.Word.lift.carried(_)),
      expected = asked.ifUpdatedAt.map(Article.Time.lift.carried(_)),
      filter = filter,
      reasons = asked.reasons
        .getOrElse(Vector.empty)
        .map(reason =>
          Article.Put.Reason(
            name = Article.Put.Reason.Name.lift.carried(reason.citekey),
            text = Article.Rationale.lift.carried(reason.reason)
          )
        ),
      critiques = asked.critiqueReasons
        .getOrElse(Vector.empty)
        .map(critique =>
          Critique.Asked(
            src = Critique.Name.lift.carried(critique.src),
            dst = Critique.Name.lift.carried(critique.dst),
            text = Article.Rationale.lift.carried(critique.reason),
            by = critique.by.map(Critique.Setter.lift.carried(_))
          )
        )
    )

  private def span(asked: WireArticle.Patch.Span): Either[Problems, Article.Patch.Span] =
    for
      start <- Year.lift.parsed(asked.start).left.map(PutControllers.refused)
      end <- Year.lift.parsed(asked.end).left.map(PutControllers.refused)
    yield Article.Patch.Span(start = start, end = end)
