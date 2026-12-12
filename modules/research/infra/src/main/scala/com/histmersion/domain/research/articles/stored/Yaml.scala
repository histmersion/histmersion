package com.histmersion
package domain.research.articles.stored

import domain.research.articles.Article
import kernel.boundary.yaml.Yaml.{Field, Key, Mapping}

import io.github.iltotore.iron.constraint.any.Pure

final class Yaml extends Article.Note.Format:
  import Yaml.*

  def written(note: Article.Note): Article.Note.Text =
    val article = note.article
    val fields = Vector(
      Field.of(Key("type"), Article.Kind.word(article.kind)),
      Field.of(Key("slug"), article.slug),
      Field.of(Key("title"), article.title),
      Field.of(Key("summary"), article.summary),
      Field.of(Key("regions"), article.regions),
      Field.of(Key("tags"), article.tags),
      Field.of(Key("period_start"), article.period.map(_.start)),
      Field.of(Key("period_end"), article.period.map(_.end))
    ) ++ article.filter.map(filter => Field.of(Key("filter"), mapping(filter))) ++
      Option.when(article.reasons.nonEmpty)(
        Field.of(
          Key("reasons"),
          Mapping(
            article.reasons.toVector.sortBy(_._1).map((target, reason) => Field.of(Key.lift.carried(target), reason))
          )
        )
      )
    Mapping(fields).note[Article.Note.Text, Article.Body, Pure](note.body)

object Yaml:
  private def mapping(filter: Article.Filter): Mapping =
    Mapping(
      filter.query.map(query => Field.of(Key("query"), query)).toVector ++
        Option.when(filter.topics.nonEmpty)(Field.of(Key("topics"), filter.topics)) ++
        Option.when(filter.tags.nonEmpty)(Field.of(Key("tags"), filter.tags)) ++
        Option.when(filter.status.nonEmpty)(Field.of(Key("status"), filter.status)) ++
        Option.when(filter.places.nonEmpty)(Field.of(Key("places"), filter.places)) ++
        Option.when(filter.authors.nonEmpty)(Field.of(Key("authors"), filter.authors)) ++
        filter.from.map(from => Field.of(Key("from"), from)) ++
        filter.to.map(to => Field.of(Key("to"), to)) ++
        Option.when(filter.extraQueries.nonEmpty)(Field.of(Key("extra_queries"), filter.extraQueries))
    )
