package com.histmersion
package domain.research.workflows

import domain.automation.goals.GoalService
import domain.automation.managers.Manager
import domain.automation.managers.hints.HintEffect
import domain.automation.subjects.Goal
import domain.kernel.problem.Problems
import domain.research.articles.{ArticleService, Slug}

final class ArticleFacets(articles: ArticleService, goals: GoalService) extends HintEffect.Facets:
  def of(targets: Vector[Manager.Item.Target]): Either[Problems, Map[Manager.Item.Target, HintEffect.Facet]] =
    val asked = targets.flatMap(target => Slug.stated(Slug.Asked.lift.carried(target)).toOption.map(target -> _))
    if asked.isEmpty then Right(Map.empty)
    else
      for
        every <- articles.every
        state <- goals.snapshot
      yield
        val bySlug = every.map(article => article.slug -> article).toMap
        val linked = ArticleObjectives
          .articles(state.goals)
          .toVector
          .flatMap(entry =>
            entry._2.flatMap(subject => Slug.lift.parsed(subject).toOption).map(slug => slug -> entry._1)
          )
          .groupMap(_._1)(_._2)
        asked.flatMap { (target, slug) =>
          bySlug.get(slug).map { article =>
            target -> HintEffect.Facet(
              tags = article.tags.map(Manager.Hint.Effect.Tag.lift.carried(_)),
              topics = article.filter.toVector.flatMap(_.topics).map(Manager.Hint.Effect.Topic.lift.carried(_)),
              goals = linked.getOrElse(slug, Vector.empty).distinct.sorted(using Goal.Slug.listed)
            )
          }
        }.toMap
