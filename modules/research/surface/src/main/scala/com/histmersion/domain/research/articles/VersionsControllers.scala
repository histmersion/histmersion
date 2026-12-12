package com.histmersion
package domain.research.articles

import api.research.articles.{Article as WireArticle, Slug as WireSlug}
import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

final class VersionsControllers(articles: ArticleService, most: Article.Version.Most):
  import VersionsControllers.*

  def versions(asked: WireSlug): Either[Problems, Vector[WireArticle.Version]] =
    for
      found <- stored(asked)
      listed <- articles.versions(found, most)
    yield listed.map(listing)

  def version(asked: WireSlug, id: WireArticle.Version.Id): Either[Problems, WireArticle.Version.Full] =
    val wanted = Article.Version.Id.lift.carried(id)
    for
      found <- stored(asked)
      saved <- articles.version(found, wanted)
      kept <- saved.toRight[Problems](NonEmptyVector.one(Article.Problem.Unversioned(found, wanted)))
    yield whole(kept)

  private def stored(asked: WireSlug): Either[Problems, Slug] =
    for
      slug <- Slug.parsed(Slug.Asked.lift.carried(asked)).left.map(PutControllers.refused)
      current <- articles.canonical(slug)
      known <- articles.known(Set(current), Set.empty)
      found <- known.articles
        .find(_.slug == current)
        .map(_.slug)
        .toRight[Problems](NonEmptyVector.one(Article.Problem.Missing(slug)))
    yield found

object VersionsControllers:
  def listing(saved: Article.Version.Saved): WireArticle.Version =
    val version = saved.version
    WireArticle.Version(
      id = WireArticle.Version.Id.lift.carried(saved.id),
      slug = WireSlug.lift.carried(version.slug),
      summary = version.summary.map(summary => WireArticle.Summary.lift.carried(summary.preview)),
      updatedAt = WireArticle.At.lift.carried(version.updated),
      createdAt = WireArticle.At.lift.carried(version.replaced),
      wordCount = WireArticle.Version.WordCount.lift.carried(version.body.wordCount)
    )

  def whole(saved: Article.Version.Saved): WireArticle.Version.Full =
    val version = saved.version
    WireArticle.Version.Full(
      id = WireArticle.Version.Id.lift.carried(saved.id),
      slug = WireSlug.lift.carried(version.slug),
      body = WireArticle.Body.lift.carried(version.body),
      summary = version.summary.map(WireArticle.Summary.lift.carried(_)),
      updatedAt = WireArticle.At.lift.carried(version.updated),
      createdAt = WireArticle.At.lift.carried(version.replaced)
    )
