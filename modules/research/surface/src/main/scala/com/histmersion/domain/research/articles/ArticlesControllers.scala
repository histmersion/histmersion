package com.histmersion
package domain.research.articles

import api.library.Citekey as WireCitekey
import api.research.articles.{Article as WireArticle, Backlink as WireBacklink, Slug as WireSlug}
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.library.Citekey
import domain.library.sources.SourceService
import kernel.{Newtype, Refusal}
import util.nonempty.NonEmptyVector

final class ArticlesControllers(articles: ArticleService, sources: SourceService):
  import ArticlesControllers.*

  def slugs: Either[Problems, Vector[WireSlug]] =
    articles.slugs.map(_.map(WireSlug.lift.carried(_)))

  def sourceArticles(citekey: WireCitekey): Either[Problems, Vector[WireBacklink]] =
    for
      asked <- Citekey.lift.parsed(citekey).left.map(refused)
      found <- sources.get(asked)
      linked <- articles.backlinks(Article.Target.lift.carried(found.citekey), Article.Link.Kind.Source)
    yield linked.map(wire)

  def cited(slug: Slug): Either[Problems, Vector[Article.Cited]] =
    for
      targets <- articles.cites(slug)
      known <- sources.known(targets.flatMap(_.citekey).toSet, Set.empty)
    yield Article.Cited.of(targets, known.sources)

object ArticlesControllers:
  enum Problem extends KernelProblem derives CanEqual:
    case Malformed(newtype: Newtype.Name)

    def outcome: Outcome = this match
      case Malformed(_) => Outcome.Usage

  private def refused[T](refusal: Refusal[T]): Problems = NonEmptyVector.one(Problem.Malformed(refusal.newtype))

  def wire(backlink: Article.Backlink): WireBacklink =
    WireBacklink(
      id = WireSlug.lift.carried(backlink.slug),
      kind = WireBacklink.Referrer.Article,
      title = WireArticle.Title.lift.carried(backlink.title)
    )
