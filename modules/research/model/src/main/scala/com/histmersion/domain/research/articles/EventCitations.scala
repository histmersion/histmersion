package com.histmersion
package domain.research.articles

import domain.catalogue.events.Event
import domain.kernel.problem.Problems

import scala.annotation.tailrec

final class EventCitations(articles: ArticleService) extends Event.ArticleRef.Citing:
  def citing(citekeys: Vector[Event.Citekey]): Either[Problems, Vector[Event.ArticleRef]] =
    @tailrec def loop(
        rest: List[Event.Citekey],
        found: Vector[Event.ArticleRef]
    ): Either[Problems, Vector[Event.ArticleRef]] =
      rest match
        case Nil             => Right(EventCitations.firstPerArticle(found))
        case citekey :: more =>
          articles.backlinks(Article.Target.lift.carried(citekey), Article.Link.Kind.Source) match
            case Left(problems)   => Left(problems)
            case Right(backlinks) =>
              loop(
                more,
                found ++ backlinks.map(backlink =>
                  Event.ArticleRef(
                    slug = Event.ArticleRef.Slug.lift.carried(backlink.slug),
                    title = Event.ArticleRef.Title.lift.carried(backlink.title),
                    citekey = citekey
                  )
                )
              )
    loop(citekeys.distinct.sorted.toList, Vector.empty)

object EventCitations:
  def firstPerArticle(refs: Vector[Event.ArticleRef]): Vector[Event.ArticleRef] =
    refs
      .groupBy(_.slug)
      .values
      .map(_.minBy(_.citekey))
      .toVector
      .sortBy(_.slug)
