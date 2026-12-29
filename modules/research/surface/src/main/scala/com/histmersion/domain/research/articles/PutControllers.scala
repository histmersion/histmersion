package com.histmersion
package domain.research.articles

import api.kernel.creator.Creation
import api.kernel.time.Year as WireYear
import api.library.Citekey as WireCitekey
import api.library.formatting.FormatIssue
import api.library.sources.Source as WireSource
import api.research.articles.{Article as WireArticle, Coverage as WireCoverage, Slug as WireSlug}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.Refusal
import operations.registry.{Caller, RequestedCreator}
import util.nonempty.NonEmptyVector

final class PutControllers(
    articles: ArticlesControllers,
    writing: WritingService,
    formatting: FormattingControllers,
    coverage: CoverageService,
    nearby: Coverage.Nearby
):
  import PutControllers.*

  def put(asked: WireSlug, put: WireArticle.Put, strict: WireArticle.Strict, caller: Caller)(using
      Granted.ResearchWrite
  ): Either[Problems, WireArticle.Shown] =
    for
      creator <- RequestedCreator.of(caller, Creation.Requested(createdBy = put.createdBy, via = put.via))
      slug <- Slug.parsed(Slug.Asked.lift.carried(asked)).left.map(refused)
      wanted <- domain(put)
      written <- writing.put(slug, wanted, gate(strict), creator)
      view <- articles.view(Slug.Asked.lift.carried(written.slug))
      shown <- shown(view)
    yield shown

  def shown(view: Article.View): Either[Problems, WireArticle.Shown] =
    for
      issues <- formatting.shown(view.article)
      covered <- coverage.of(view.article)
      led <- covered match
        case Some(found) => CoverageControllers.led(found, view.article.body, nearby).map(Some(_))
        case None        => Right(None)
    yield wire(view, issues, led)

object PutControllers:
  private[research] def refused[T](refusal: Refusal[T]): Problems =
    NonEmptyVector.one(ArticlesControllers.Problem.Malformed(refusal.newtype))

  private[articles] def gate(strict: WireArticle.Strict): WritingService.Gate =
    if strict == WireArticle.Strict(literal = true) then WritingService.Gate.Strict else WritingService.Gate.Lenient

  private[articles] def year(asked: Option[WireYear]): Either[Problems, Option[Year]] =
    asked.fold[Either[Problems, Option[Year]]](Right(None))(written =>
      Year.lift.parsed(written).map(Some(_)).left.map(refused)
    )

  def domain(asked: WireArticle.Put): Either[Problems, Article.Put.Asked] =
    for
      start <- year(asked.periodStart)
      end <- year(asked.periodEnd)
      filter <- asked.filter.fold[Either[Problems, Option[Article.Filter]]](Right(None))(domain(_).map(Some(_)))
    yield Article.Put.Asked(
      title = Article.Title.lift.carried(asked.title),
      kind = Article.Kind.Word.lift.carried(asked.kind),
      body = Article.Body.lift.carried(asked.body),
      summary = asked.summary.map(Article.Summary.lift.carried(_)),
      tags = asked.tags.getOrElse(Vector.empty).map(Article.Tag.lift.carried(_)),
      regions = asked.regions.getOrElse(Vector.empty).map(Article.Region.lift.carried(_)),
      start = start,
      end = end,
      filter = filter,
      reasons = asked.reasons
        .getOrElse(Vector.empty)
        .map(reason =>
          Article.Put.Reason(
            name = Article.Put.Reason.Name.lift.carried(reason.citekey),
            text = Article.Rationale.lift.carried(reason.reason)
          )
        )
    )

  private[articles] def domain(asked: WireArticle.Put.Filter): Either[Problems, Article.Filter] =
    for
      from <- year(asked.from)
      to <- year(asked.to)
    yield Article.Filter(
      query = asked.query.map(Article.Filter.Query.lift.carried(_)),
      topics = asked.topics.getOrElse(Vector.empty).map(Article.Filter.Topic.lift.carried(_)),
      tags = asked.tags.getOrElse(Vector.empty).map(Article.Tag.lift.carried(_)),
      status = asked.status.getOrElse(Vector.empty).map(Article.Filter.Status.lift.carried(_)),
      places = asked.places.getOrElse(Vector.empty).map(Article.Filter.Place.lift.carried(_)),
      authors = asked.authors.getOrElse(Vector.empty).map(Article.Filter.Author.lift.carried(_)),
      from = from,
      to = to,
      extraQueries = asked.extraQueries.getOrElse(Vector.empty).map(Article.Filter.Query.lift.carried(_))
    )

  def wire(view: Article.View, issues: Vector[FormatIssue], covered: Option[WireCoverage]): WireArticle.Shown =
    WireArticle.Shown(
      article = row(view.article),
      backlinks = view.backlinks.map(ArticlesControllers.wire) ++ view.noted.map(ArticlesControllers.wire),
      sourcesCited = view.cited.map(cited),
      formatting = issues,
      coverage = covered
    )

  private def row(article: Article): WireArticle.Row =
    WireArticle.Row(
      slug = WireSlug.lift.carried(article.slug),
      title = WireArticle.Title.lift.carried(article.title),
      kind = WireArticle.Kind.lift.carried(Article.Kind.word(article.kind)),
      body = WireArticle.Body.lift.carried(article.body),
      summary = article.summary.map(WireArticle.Summary.lift.carried(_)),
      tags = article.tags.map(WireArticle.Tag.lift.carried(_)),
      regions = article.regions.map(WireArticle.Region.lift.carried(_)),
      periodStart = article.period.map(period => WireYear.lift.carried(period.start)),
      periodEnd = article.period.map(period => WireYear.lift.carried(period.end)),
      updatedAt = WireArticle.At.lift.carried(article.updated),
      uid = WireArticle.Uid.lift.carried(article.uid),
      creator = RequestedCreator.creation(article.creator),
      createdAt = article.created.map(WireArticle.At.lift.carried(_))
    )

  private def cited(found: Article.Cited): WireArticle.Cited =
    WireArticle.Cited(
      citekey = WireCitekey.lift.carried(found.target),
      title = found.source.map(source => WireSource.Title.lift.carried(source.title)),
      year = found.source.flatMap(_.year).map(WireYear.lift.carried(_)),
      status = found.source.map(source => CoverageControllers.wire(source.status)),
      authors = found.source.toVector.flatMap(_.authors).map(WireSource.Author.lift.carried(_)),
      doi = found.source.flatMap(_.doi).map(WireSource.Doi.lift.carried(_))
    )
