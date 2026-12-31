package com.histmersion
package server.views

import domain.automation.goals.GoalsFile
import domain.automation.subjects.{Goal, Subject}
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.sources.SourceService
import domain.research.articles.{ArticleService, Slug}

final class GoalLinkTitles(sources: SourceService, articles: ArticleService) extends GoalsFile.Titles:
  def titles(kind: Goal.Link.Kind, refs: Set[Subject]): Either[Problems, Map[Subject, GoalsFile.Title]] = kind match
    case Goal.Link.Kind.Source =>
      val keys = refs.flatMap(ref => Citekey.lift.parsed(ref).toOption.map(_ -> ref)).toMap
      sources
        .known(keys.keySet, Set.empty)
        .map(
          _.sources
            .flatMap(source => keys.get(source.citekey).map(_ -> GoalsFile.Title.lift.carried(source.title)))
            .toMap
        )
    case Goal.Link.Kind.Article =>
      val slugs = refs.flatMap(ref => Slug.lift.parsed(ref).toOption.map(_ -> ref)).toMap
      articles
        .refs(slugs.keySet)
        .map(_.flatMap(ref => slugs.get(ref.slug).map(_ -> GoalsFile.Title.lift.carried(ref.title))).toMap)
    case Goal.Link.Kind.Query | Goal.Link.Kind.QueueItem => Right(Map.empty)
